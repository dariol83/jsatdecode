package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Explicitly started, bounded asynchronous scanner handoff. The source thread
 * copies accepted input into an analysis-owned ring; one worker owns the
 * supplied scanner. No accepted input retains a source-pool buffer.
 */
public final class ScannerIngress implements AutoCloseable {
    private final StreamingScanner scanner;
    private final ChannelBank channelBank;
    private final ConcurrentLinkedQueue<Entry> queue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger queuedBlocks = new AtomicInteger();
    private final int maxBlocks;
    private final ArrayBlockingQueue<Command<?>> commands = new ArrayBlockingQueue<>(16);
    private final long maxBytes;
    private final float[] sampleRing;
    private final int ringSamples;
    private int ringWrite;
    private final ReentrantLock lock = new ReentrantLock();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong lockDrops = new AtomicLong(), queueDrops = new AtomicLong(), budgetDrops = new AtomicLong();
    private final AtomicLong acceptedBlocks = new AtomicLong(), processedBlocks = new AtomicLong();
    private final AtomicLong observedWindows = new AtomicLong(), candidateEvents = new AtomicLong();
    private final AtomicReference<StampedBatch> latest = new AtomicReference<>();
    private final AtomicReference<ScanMode> scanMode = new AtomicReference<>(new ScanMode(true, 0));
    private final AtomicReference<List<ChannelBank.Status>> channelStatuses = new AtomicReference<>(List.of());
    private final AtomicLong monitoredChannel = new AtomicLong(-1);
    private final AtomicReference<Subscription> subscription = new AtomicReference<>();
    private final AtomicReference<RateConfiguration> rateConfiguration = new AtomicReference<>(
            new RateConfiguration(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch.automatic(), eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget.defaults(), 0));
    private final AtomicReference<SignalScannerFactory.ChannelSpectrum> channelSpectrum = new AtomicReference<>();
    private long workerChannel = -1, workerGeneration = -1, lastSpectrumEnd = -1, lastFeatureEnd = -1;
    private volatile FeatureAnalysis featureAnalysis;
    private long workerRevision, workerRateRevision = -1;
    private volatile Throwable failure;
    private volatile boolean closed;
    private volatile long retainedBytes;
    private final Thread worker;

    /**
     * Starts a worker and takes exclusive ownership of the scanner.
     * @param scanner scanner not used elsewhere after construction
     * @param maxBlocks maximum queued blocks in [1,256]
     * @param maxBytes maximum queued and processing IQ payload bytes, in [8,67108864]
     */
    public ScannerIngress(StreamingScanner scanner, int maxBlocks, long maxBytes) {
        this(scanner, maxBlocks, maxBytes, null);
    }

    /** Starts a worker with an optional, exclusively owned channel bank. */
    public ScannerIngress(StreamingScanner scanner, int maxBlocks, long maxBytes, ChannelBank channelBank) {
        this.scanner = Objects.requireNonNull(scanner);
        if (maxBlocks < 1 || maxBlocks > 256 || maxBytes < 8 || maxBytes > 64L * 1024 * 1024)
            throw new IllegalArgumentException("Invalid ingress budget");
        this.maxBytes = maxBytes;
        this.maxBlocks = maxBlocks;
        ringSamples = (int) (maxBytes / 8);
        sampleRing = new float[ringSamples * 2];
        this.channelBank = channelBank;
        worker = new Thread(this::run, "signal-scanner");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Copies an independently owned immutable block into the bounded ring.
     * False means an analysis-only drop.
     * @param block immutable independently owned samples
     * @return true if accepted
     */
    public boolean offer(ComplexSampleBlock block) {
        Objects.requireNonNull(block);
        return offerBorrowed(block);
    }

    /**
     * Copies a borrowed block synchronously; the source lease is not retained.
     * Caller remains responsible for its original claim.
     * @param block live leased block
     * @return true if accepted
     */
    public boolean offer(LeasedSampleBlock block) {
        Objects.requireNonNull(block);
        boolean[] accepted = {false};
        block.withView(view -> accepted[0] = offerBorrowed(view));
        return accepted[0];
    }

    /** Copies a scoped IQ view before returning; the view is never retained. */
    public boolean offerBorrowed(IqSampleView view) {
        Objects.requireNonNull(view);
        int count = view.complexSamples();
        long index = view.sampleIndex(), timestamp = view.timestampNanos();
        double rate = view.sampleRate();
        if (count < 0 || index < 0 || !Double.isFinite(rate) || rate <= 0)
            throw new IllegalArgumentException("Invalid analysis input");
        Math.addExact(index, count);
        if (count > 131072) { budgetDrops.incrementAndGet(); dropped.incrementAndGet(); return false; }
        long bytes = count * 8L;
        if (!lock.tryLock()) { lockDrops.incrementAndGet(); dropped.incrementAndGet(); return false; }
        try {
            if (closed) {
                dropped.incrementAndGet(); return false;
            }
            if (queuedBlocks.get() >= maxBlocks) { queueDrops.incrementAndGet(); dropped.incrementAndGet(); return false; }
            if (bytes > maxBytes - retainedBytes) { budgetDrops.incrementAndGet(); dropped.incrementAndGet(); return false; }
            int position = ringWrite;
            for (int n = 0; n < count; n++) {
                sampleRing[2 * position] = view.i(n); sampleRing[2 * position + 1] = view.q(n);
                if (++position == ringSamples) position = 0;
            }
            Entry entry = new Entry(new RingView(sampleRing, ringWrite, count, index, timestamp, rate), bytes);
            queuedBlocks.incrementAndGet();
            try { queue.add(entry); }
            catch (RuntimeException | Error e) { queuedBlocks.decrementAndGet(); throw e; }
            ringWrite = position;
            retainedBytes += bytes;
            acceptedBlocks.incrementAndGet();
            LockSupport.unpark(worker);
            return true;
        } finally { lock.unlock(); }
    }

    /** Latest batch with observations or a gap, or null until one has completed. */
    public StreamingScanner.Batch latest() {
        ScanMode mode = scanMode.get();
        StampedBatch value = latest.get();
        return mode.enabled && value != null && value.revision == mode.revision ? value.batch : null;
    }
    /** Changes scanning independently of channel processing; previous snapshots become stale. */
    public void setScanning(boolean enabled) {
        scanMode.updateAndGet(mode -> new ScanMode(enabled, Math.incrementExact(mode.revision)));
    }
    /** Opens a channel on the worker; called by a management thread. */
    public long openChannel(ChannelBank.Config config) {
        return command(bank -> bank.add(config), bank -> bank::remove);
    }
    /** Opens a candidate-bound channel with a hold measured in valid scanner windows. */
    public long openCandidateChannel(ChannelBank.Config config, long candidateId, int holdWindows) {
        if (candidateId < 1) throw new IllegalArgumentException("Invalid candidate ID");
        return command(bank -> bank.add(config, candidateId, holdWindows), bank -> bank::remove);
    }
    /** Removes a channel on the worker; called by a management thread. */
    public boolean closeChannel(long id) {
        boolean removed=command(bank -> bank.remove(id), ignored -> value -> { });
        var current=subscription.get();if(removed && current!=null && current.channelId==id)current.close();
        return removed;
    }
    /** Resets one channel on the worker; called by a management thread. */
    public boolean resetChannel(long id) { return command(bank -> bank.resetChannel(id), ignored -> value -> { }); }
    /** Retunes one channel on the worker; called by a management thread. */
    public boolean retuneChannel(long id, double offsetHz) { return command(bank -> bank.retuneChannel(id, offsetHz), ignored -> value -> { }); }
    public boolean reconfigureChannel(long id, ChannelBank.Config config) { return command(bank -> bank.reconfigureChannel(id, config), ignored -> value -> { }); }
    /** Returns the latest immutable status list. */
    public List<ChannelBank.Status> channels() { return channelStatuses.get(); }
    /** Copies retained IQ on the worker; called by a management thread. */
    public ChannelBank.Window channelHistory(long id) { return command(bank -> bank.history(id), ignored -> value -> { }); }
    /** Opens the single bounded extracted-block subscription for this scanner. */
    public SignalScannerFactory.ChannelStream subscribeChannel(long id) {
        if(closed)throw new IllegalStateException("Scanner stopped");
        if(channelStatuses.get().stream().noneMatch(s->s.id()==id))throw new IllegalArgumentException("Channel no longer exists");
        var next=new Subscription(id);
        if(!subscription.compareAndSet(null,next))throw new IllegalStateException("Channel stream already subscribed");
        if(closed || channelStatuses.get().stream().noneMatch(s->s.id()==id)){next.close();throw new IllegalStateException("Scanner stopped or channel no longer exists");}
        return next;
    }
    private final class Subscription implements SignalScannerFactory.ChannelStream,ChannelBank.OutputSink {
        final long channelId;final ArrayBlockingQueue<SignalScannerFactory.ChannelData> blocks=new ArrayBlockingQueue<>(16);
        final AtomicLong drops=new AtomicLong();final java.util.concurrent.atomic.AtomicBoolean stopped=new java.util.concurrent.atomic.AtomicBoolean();volatile Throwable failure;
        Subscription(long channelId){this.channelId=channelId;}
        @Override public boolean accepts(long id){return id==channelId && !stopped.get();}
        @Override public void accept(long id,ChannelExtractor.Block block,long generation,long timestamp) {
            if(id!=channelId || stopped.get())return;
            for(int start=0;start<block.size();start+=65536){
                int size=Math.min(65536,block.size()-start);
                if(stopped.get())return;
                if(blocks.remainingCapacity()==0){drops.incrementAndGet();continue;}
                float[] iq=new float[size*2];for(int i=0;i<size;i++){iq[2*i]=block.i(start+i);iq[2*i+1]=block.q(start+i);}
                long first=Math.addExact(block.firstInputIndex(),Math.multiplyExact((long)start,block.decimation()));
                long time=Math.addExact(timestamp,Math.round(start*1e9/block.sampleRate()));
                var data=new SignalScannerFactory.ChannelData(iq,first,time,generation,block.sampleRate(),block.decimation(),block.groupDelayInputSamples(),Math.min(size,Math.max(0,block.transientSamples()-start)));
                if(!blocks.offer(data))drops.incrementAndGet();
                if(stopped.get())blocks.clear();
            }
        }
        @Override public SignalScannerFactory.ChannelData poll(){return stopped.get()?null:blocks.poll();}
        @Override public long droppedBlocks(){return drops.get();}
        @Override public Throwable failure(){return failure;}
        @Override public void failure(RuntimeException cause){failure=cause;close();}
        @Override public boolean isClosed(){return stopped.get();}
        @Override public void close(){if(stopped.compareAndSet(false,true)){subscription.compareAndSet(this,null);blocks.clear();}}
    }
    /** Selects a single channel for worker-owned spectrum preview without waiting. */
    public void monitorChannel(long id) {
        if (id == 0 || id < -1) throw new IllegalArgumentException("Invalid channel ID");
        if (monitoredChannel.getAndSet(id) != id) channelSpectrum.set(null);
    }
    /** Returns only a preview for the current channel and continuity generation. */
    public SignalScannerFactory.ChannelSpectrum latestChannelSpectrum() {
        var value = channelSpectrum.get();
        long id = monitoredChannel.get();
        if (value == null || value.channelId() != id) return null;
        return channelStatuses.get().stream().anyMatch(status -> status.id() == id && status.generation() == value.generation())
                ? value : null;
    }
    /** Atomically changes rate-search settings and invalidates earlier feature results. */
    public void configureRateSearch(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch settings) {
        Objects.requireNonNull(settings);
        lock.lock();
        try {
            if (closed) throw new IllegalStateException("Scanner stopped");
            rateConfiguration.updateAndGet(current -> current.settings.equals(settings) ? current
                    : new RateConfiguration(settings, current.budget, Math.incrementExact(current.revision)));
        } finally { lock.unlock(); }
    }
    /** Changes the per-provider deadline for future windows. */
    public void configureProviderBudget(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) {
        Objects.requireNonNull(budget);
        lock.lock();
        try {
            if (closed) throw new IllegalStateException("Scanner stopped");
            rateConfiguration.updateAndGet(current -> current.budget.equals(budget) ? current
                    : new RateConfiguration(current.settings, budget, Math.incrementExact(current.revision)));
        } finally { lock.unlock(); }
    }
    /** Atomically changes search bounds and provider deadline for future windows. */
    public void configureFeatureSettings(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search,
                                         eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) {
        Objects.requireNonNull(search);Objects.requireNonNull(budget);
        lock.lock();
        try {
            if(closed)throw new IllegalStateException("Scanner stopped");
            rateConfiguration.updateAndGet(current -> current.settings.equals(search) && current.budget.equals(budget) ? current
                    : new RateConfiguration(search,budget,Math.incrementExact(current.revision)));
        } finally {lock.unlock();}
    }
    /** Latest features only for the currently monitored channel generation. */
    public eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot latestFeatures() {
        var engine = featureAnalysis;
        if (engine == null) return null;
        var value = engine.latest();
        long id = monitoredChannel.get();
        if (value == null || value.channelId() != id || value.configurationRevision() != rateConfiguration.get().revision) return null;
        return channelStatuses.get().stream().anyMatch(status -> status.id() == id && status.generation() == value.generation())
                ? value : null;
    }
    /** Number of offers rejected by this ingress. */
    public long droppedBlocks() { return dropped.get(); }
    /** Offers rejected because the producer could not acquire the bookkeeping lock immediately. */
    public long lockDrops() { return lockDrops.get(); }
    /** Offers rejected because the block-count queue was full. */
    public long queueDrops() { return queueDrops.get(); }
    /** Offers rejected by the backing-buffer byte budget. */
    public long budgetDrops() { return budgetDrops.get(); }
    /** Blocks accepted by the queue. */ public long acceptedBlocks() { return acceptedBlocks.get(); }
    /** Blocks processed successfully by the worker. */ public long processedBlocks() { return processedBlocks.get(); }
    /** Current queued block count, excluding any block being processed. */ public int queuedBlocks() { return queuedBlocks.get(); }
    /** Complete FFT windows processed by the worker. */ public long observedWindows() { return observedWindows.get(); }
    /** Published track occurrences across windows; this is not a distinct-signal count. */
    public long candidateEvents() { return candidateEvents.get(); }
    /** Worker failure, or null while none has occurred. */
    public Throwable failure() { return failure; }
    /** Queued and in-processing analysis-owned IQ payload bytes. */
    public long retainedBytes() { return retainedBytes; }
    /** Allocated IQ-ring capacity in bytes. */ public long capacityBytes() { return ringSamples * 8L; }

    private void run() {
        try {
            while (!closed) {
                Command<?> command;
                while ((command = commands.poll()) != null) execute(command);
                Entry entry = queue.poll();
                if (entry == null) {
                    LockSupport.parkNanos(100_000_000L);
                    if (Thread.interrupted() && !closed) throw new IllegalStateException("Scanner worker interrupted");
                    continue;
                }
                queuedBlocks.decrementAndGet();
                try {
                    process(entry.view);
                    processedBlocks.incrementAndGet();
                } finally { release(entry); }
            }
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            lock.lock();
            try {
                closed = true;
                Entry entry;
                while ((entry = queue.poll()) != null) { queuedBlocks.decrementAndGet(); releaseLocked(entry); }
                Command<?> command;
                while ((command = commands.poll()) != null)
                    command.result.completeExceptionally(new IllegalStateException("Scanner stopped"));
            } finally { lock.unlock(); }
            var stream=subscription.get();if(stream!=null)stream.close();
            var engine = featureAnalysis;
            if (engine != null) engine.close();
        }
    }

    private void process(IqSampleView view) {
        ScanMode mode = scanMode.get();
        if (mode.revision != workerRevision) { scanner.reset(); workerRevision = mode.revision; }
        StreamingScanner.Batch batch = mode.enabled ? scanner.accept(view) : null;
        if (channelBank != null && !channelStatuses.get().isEmpty()) {
            var stream=subscription.get();
            channelBank.process(view,stream);
            if (batch != null) for (var observation : batch.observations()) channelBank.observe(observation, scanner.fftSize());
            var statuses = channelBank.statuses();
            channelStatuses.set(statuses);
            if(stream!=null && statuses.stream().noneMatch(value->value.id()==stream.channelId))stream.close();
            long id = monitoredChannel.get();
            var status = statuses.stream().filter(value -> value.id() == id).findFirst().orElse(null);
            if (status == null) { workerChannel = -1; channelSpectrum.set(null); }
            else {
                if (workerChannel != id || workerGeneration != status.generation()) {
                    workerChannel = id; workerGeneration = status.generation(); lastSpectrumEnd = -1; lastFeatureEnd = -1; channelSpectrum.set(null);
                }
                long end = Math.addExact(view.sampleIndex(), view.complexSamples());
                long hop = Math.max(1, Math.round(view.sampleRate() / 4));
                if (lastSpectrumEnd < 0 || end - lastSpectrumEnd >= hop) {
                    var value = channelBank.spectrum(id);
                    if (value != null && monitoredChannel.get() == id) { channelSpectrum.set(value); lastSpectrumEnd = end; }
                }
                var rateConfig = rateConfiguration.get();
                if (rateConfig.revision != workerRateRevision) { workerRateRevision = rateConfig.revision; lastFeatureEnd = -1; }
                long featureHop = Math.max(1, Math.round(view.sampleRate() / 2));
                if (status.validSamples() >= 128 && (lastFeatureEnd < 0 || end - lastFeatureEnd >= featureHop)) {
                    var window = channelBank.recent(id, 8192);
                    float[] iq = new float[window.size() * 2];
                    for (int i = 0; i < window.size(); i++) { iq[2*i] = window.i(i); iq[2*i+1] = window.q(i); }
                    var data = new SignalScannerFactory.ChannelData(iq, window.firstInputIndex(), window.timestampNanos(),
                            window.generation(), window.sampleRate(), window.decimation(), window.delayInputSamples(), window.transientSamples());
                    var c = status.config();
                    var request = new SignalScannerFactory.ChannelRequest(c.offsetHz(), c.bandwidthHz(), c.decimation(), c.taps(), c.historySamples());
                    if (featureAnalysis == null) featureAnalysis = new FeatureAnalysis();
                    featureAnalysis.offer(new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Input(id, request, data,
                            rateConfig.settings, rateConfig.revision, rateConfig.budget));
                    lastFeatureEnd = end;
                }
            }
        }
        if (batch != null) publish(batch, mode.revision);
    }

    private void publish(StreamingScanner.Batch batch, long revision) {
        observedWindows.addAndGet(batch.observations().size());
        for (var observation : batch.observations()) candidateEvents.addAndGet(observation.tracks().tracks().size());
        if (batch.gap() || !batch.observations().isEmpty()) latest.set(new StampedBatch(revision, batch));
    }

    private <T> T command(Function<ChannelBank, T> action, Function<ChannelBank, Consumer<T>> rollbackFactory) {
        if (channelBank == null) throw new UnsupportedOperationException("Channel bank unavailable");
        if (Thread.currentThread() == worker) throw new IllegalStateException("Channel commands require a management thread");
        var future = new CompletableFuture<T>();
        var command = new Command<>(action, rollbackFactory.apply(channelBank), future);
        lock.lock();
        try {
            if (closed) throw new IllegalStateException("Scanner stopped");
            if (!commands.offer(command)) throw new IllegalStateException("Channel command queue full");
            LockSupport.unpark(worker);
        } finally { lock.unlock(); }
        try { return future.get(); }
        catch (InterruptedException e) {
            future.cancel(false);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for channel command", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) throw runtime;
            if (e.getCause() instanceof Error error) throw error;
            throw new IllegalStateException("Channel command failed", e.getCause());
        }
    }

    private <T> void execute(Command<T> command) {
        if (command.result.isCancelled()) return;
        try {
            T value = command.action.apply(channelBank);
            channelStatuses.set(channelBank.statuses());
            if (!command.result.complete(value)) {
                command.rollback.accept(value);
                channelStatuses.set(channelBank.statuses());
            }
        } catch (RuntimeException e) { command.result.completeExceptionally(e); }
        catch (Error e) { command.result.completeExceptionally(e); throw e; }
    }

    private void release(Entry entry) {
        lock.lock();
        try { releaseLocked(entry); } finally { lock.unlock(); }
    }

    private void releaseLocked(Entry entry) {
        retainedBytes -= entry.bytes;
    }

    /** Stops acceptance, discards queued copies and waits for the worker. */
    @Override public void close() {
        lock.lock();
        try { closed = true; } finally { lock.unlock(); }
        worker.interrupt();
        if (Thread.currentThread() == worker) throw new IllegalStateException("Worker cannot join itself");
        try { worker.join(); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException("Interrupted waiting for scanner worker", e); }
    }

    private record RateConfiguration(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch settings, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget, long revision) { }
    private record Entry(IqSampleView view, long bytes) { }
    private record RingView(float[] storage, int first, int complexSamples, long sampleIndex,
                            long timestampNanos, double sampleRate) implements IqSampleView {
        private int position(int index) {
            int value = first + Objects.checkIndex(index, complexSamples);
            int capacity = storage.length / 2;
            return value >= capacity ? value - capacity : value;
        }
        @Override public float i(int index) { return storage[2 * position(index)]; }
        @Override public float q(int index) { return storage[2 * position(index) + 1]; }
    }
    private record Command<T>(Function<ChannelBank, T> action, Consumer<T> rollback, CompletableFuture<T> result) { }
    private record ScanMode(boolean enabled, long revision) { }
    private record StampedBatch(long revision, StreamingScanner.Batch batch) { }
}
