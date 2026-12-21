package eu.dariolucia.jsatdecode.source.hackrf;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.lifecycle.LifecycleException;
import eu.dariolucia.jsatdecode.api.monitoring.MonitoringDescriptor;
import eu.dariolucia.jsatdecode.api.monitoring.MonitoringSnapshot;
import eu.dariolucia.jsatdecode.api.monitoring.MonitoringType;
import eu.dariolucia.jsatdecode.api.source.*;

import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static java.lang.foreign.ValueLayout.*;

/**
 * Native USB RX source for HackRF One/Pro, using signed interleaved CS8.
 * The native event thread only copies bytes into a bounded preallocated queue.
 * A Java worker converts and synchronously delivers full complex float blocks.
 * Neither native memory nor a mutable backing array escapes the owning scope.
 */
public final class HackrfSampleSource implements ManagedSampleSource, RuntimeConfigurableSampleSource, LeasedSampleSource {
    static final SourceDescriptor DESCRIPTOR = new SourceDescriptor("hackrf", "HackRF One / Pro", "1",
            "Native USB RX via libhackrf and Java FFM (signed 8-bit IQ)");
    private static final long POINTER = ADDRESS.byteSize();
    // hackrf_transfer: device*, buffer*, int buffer_length, int valid_length, rx_ctx*, tx_ctx*.
    private static final long TRANSFER_BYTES = 4 * POINTER + 2 * JAVA_INT.byteSize();
    private static final long VALID_LENGTH = 2 * POINTER + JAVA_INT.byteSize();
    private static final long CHECK_INTERVAL = TimeUnit.MILLISECONDS.toNanos(100);
    private final Object management = new Object();
    private final AtomicReference<Throwable> failure = new AtomicReference<>();
    private final HackrfSettings initial;
    private Configuration configuration;
    private volatile HackrfSettings current;
    private volatile ComponentState state = ComponentState.CONFIGURED;
    private volatile boolean stopping;
    private volatile long samples, blocks, leasedBlocks, callbacks, rawBytes, queueOverruns, lastTimestamp;
    private volatile long lastCallbackNanos, anchorUtc, startNanos, endNanos;
    private volatile IqBufferPool pool;
    private SampleSink sink;
    private LeasedSampleSink leasedSink;
    private volatile Thread worker;
    private HackrfNative nativeDevice; // management lock guards native operations
    private ArrayBlockingQueue<RawBlock> free;
    private volatile ArrayBlockingQueue<RawBlock> ready;
    private RawBlock filling; // native callback thread only
    private int filled;

    private record RawBlock(byte[] bytes, MemorySegment segment) {
        RawBlock(int size) { this(new byte[size]); }
        private RawBlock(byte[] bytes) { this(bytes, MemorySegment.ofArray(bytes)); }
    }

    /** Validates configuration only; does not load native code or access USB. */
    public HackrfSampleSource(Configuration configuration) {
        this.configuration = Objects.requireNonNull(configuration);
        this.initial = HackrfSettings.read(configuration);
        this.current = initial;
    }

    @Override public SourceDescriptor descriptor() { return DESCRIPTOR; }
    @Override public SampleFormat sampleFormat() { return SampleFormat.COMPLEX_FLOAT32_INTERLEAVED; }
    @Override public ComponentState state() { return state; }
    @Override public Optional<Throwable> failure() { return Optional.ofNullable(failure.get()); }

    @Override public void setSampleSink(SampleSink sampleSink) {
        synchronized (management) {
            requireConfigured();
            sink = Objects.requireNonNull(sampleSink);
            leasedSink = null;
        }
    }
    @Override public void setLeasedSampleSink(LeasedSampleSink sampleSink) {
        synchronized (management) {
            requireConfigured();
            leasedSink = Objects.requireNonNull(sampleSink);
            sink = null;
        }
    }
    private void requireConfigured() {
        if (state != ComponentState.CONFIGURED) throw new LifecycleException("Operation requires CONFIGURED");
    }

    @Override public Optional<Statistics> leasedStatistics() {
        IqBufferPool p = pool;
        return p == null ? Optional.empty() : Optional.of(new Statistics(leasedBlocks, p.statistics()));
    }

    @Override public void start() {
        synchronized (management) {
            requireConfigured();
            if (sink == null && leasedSink == null) throw new LifecycleException("Start requires a sample sink");
            if (stopping) { state = ComponentState.STOPPED; return; }
            state = ComponentState.STARTING;
            startNanos = System.nanoTime();
            try {
                free = new ArrayBlockingQueue<>(initial.queueBlocks());
                ready = new ArrayBlockingQueue<>(initial.queueBlocks());
                for (int i = 0; i < initial.queueBlocks(); i++)
                    free.add(new RawBlock(initial.blockSamples() * 2));
                if (leasedSink != null) pool = new IqBufferPool(initial.poolBytes());
                nativeDevice = new HackrfNative();
                nativeDevice.open(initial);
                nativeDevice.configure(initial);
                if (stopping) { finish(); return; }
                lastCallbackNanos = System.nanoTime();
                nativeDevice.start(MethodHandles.lookup().findVirtual(HackrfSampleSource.class,
                        "onTransfer", MethodType.methodType(int.class, MemorySegment.class)).bindTo(this));
                // A native callback may have already failed before start_rx returns.
                if (failure.get() != null) throw new SourceException("HackRF callback failed during startup");
                if (stopping) { finish(); return; }
                worker = new Thread(this::receive, "jsatdecode-source-hackrf");
                state = ComponentState.RUNNING;
                worker.start();
            } catch (Throwable e) {
                recordFailure(e);
                finish();
                throw new SourceException("Cannot start HackRF: " + e.getMessage(), e);
            }
        }
    }

    /** Runs on libhackrf's event thread. No libhackrf calls or sink calls here. */
    private int onTransfer(MemorySegment address) {
        if (stopping) return -1;
        try {
            if (address.equals(MemorySegment.NULL)) throw new SourceException("Null HackRF transfer");
            MemorySegment transfer = address.reinterpret(TRANSFER_BYTES);
            int capacity = transfer.get(JAVA_INT, 2 * POINTER);
            int length = transfer.get(JAVA_INT, VALID_LENGTH);
            if (capacity < 0 || length < 0 || length > capacity || (length & 1) != 0)
                throw new SourceException("Invalid HackRF transfer length " + length + " / " + capacity);
            if (length == 0) return 0;
            MemorySegment buffer = transfer.get(ADDRESS, POINTER);
            if (buffer.equals(MemorySegment.NULL)) throw new SourceException("Null HackRF sample buffer");
            MemorySegment raw = buffer.reinterpret(length);
            long now = System.nanoTime();
            if (callbacks == 0) {
                anchorUtc = System.currentTimeMillis() * 1_000_000L -
                        Math.round((length / 2.0) * 1_000_000_000.0 / initial.sampleRate());
            }
            callbacks++;
            rawBytes += length;
            lastCallbackNanos = now;
            int offset = 0;
            while (offset < length && !stopping) {
                if (filling == null) {
                    filling = free.poll();
                    if (filling == null) {
                        queueOverruns++;
                        throw new SourceException("HackRF raw IQ queue exhausted: stream continuity lost");
                    }
                    filled = 0;
                }
                int count = Math.min(length - offset, filling.bytes().length - filled);
                MemorySegment.copy(raw, offset, filling.segment(), filled, count);
                filled += count;
                offset += count;
                if (filled == filling.bytes().length) {
                    if (!ready.offer(filling)) throw new SourceException("HackRF raw queue invariant violated");
                    filling = null;
                }
            }
            return stopping ? -1 : 0;
        } catch (Throwable e) {
            // No exception may unwind through an FFM upcall into C.
            failure.compareAndSet(null, e);
            stopping = true;
            return -1;
        }
    }

    private void receive() {
        try {
            long nextCheck = System.nanoTime();
            float[] floats = leasedSink == null ? new float[initial.blockSamples() * 2] : null;
            while (!stopping) {
                RawBlock raw = ready.poll(100, TimeUnit.MILLISECONDS);
                if (raw != null) {
                    try {
                        if (!stopping) deliver(raw.bytes(), floats);
                    } finally {
                        free.add(raw);
                    }
                }
                long now = System.nanoTime();
                if (!stopping && now - nextCheck >= 0) {
                    synchronized (management) {
                        if (!stopping) {
                            nativeDevice.requireStreaming();
                            if (now - lastCallbackNanos > TimeUnit.MILLISECONDS.toNanos(initial.timeoutMs()))
                                throw new SourceException("No HackRF USB data within " + initial.timeoutMs() + " ms");
                        }
                    }
                    nextCheck = now + CHECK_INTERVAL;
                }
            }
        } catch (Throwable e) {
            recordFailure(e);
        } finally {
            synchronized (management) { finish(); }
        }
    }

    private void deliver(byte[] bytes, float[] floats) {
        int count = initial.blockSamples();
        long timestamp = anchorUtc + Math.round(samples * 1_000_000_000.0 / initial.sampleRate());
        if (leasedSink == null) {
            for (int i = 0; i < bytes.length; i++) floats[i] = bytes[i] / 128.0f;
            sink.accept(new ComplexSampleBlock(floats, count, samples, timestamp, initial.sampleRate()));
        } else {
            try (IqBufferLease lease = pool.tryAcquire(count).orElseThrow(() -> new SourceException("HackRF IQ pool exhausted"))) {
                lease.withWriteAccess(access -> {
                    for (int i = 0; i < count; i++)
                        access.put(i, bytes[2*i] / 128.0f, bytes[2*i+1] / 128.0f);
                });
                lease.publish(0, count);
                try (LeasedSampleBlock block = LeasedSampleBlock.from(lease, samples, timestamp, initial.sampleRate())) {
                    leasedSink.accept(block);
                    leasedBlocks++;
                }
            }
        }
        samples = Math.addExact(samples, count);
        blocks++;
        lastTimestamp = timestamp;
    }

    @Override public void updateConfiguration(Configuration changes) {
        Objects.requireNonNull(changes);
        if (Thread.currentThread() == worker) throw new IllegalStateException("Use management thread for configuration");
        synchronized (management) {
            if (state != ComponentState.RUNNING || stopping) throw new LifecycleException("Runtime update requires RUNNING");
            for (String key : changes.asMap().keySet()) if (!HackrfSettings.RUNTIME_KEYS.contains(key))
                throw new ConfigurationException("HackRF setting is not runtime-updatable: " + key);
            Map<String, Object> merged = new LinkedHashMap<>(configuration.asMap());
            merged.putAll(changes.asMap());
            Configuration updated = new Configuration(merged);
            HackrfSettings next = HackrfSettings.read(updated); // validate all before I/O
            HackrfSettings old = current;
            try {
                if (old.frequency() != next.frequency()) nativeDevice.frequency(next.frequency());
                if (old.lnaGain() != next.lnaGain()) nativeDevice.lna(next.lnaGain());
                if (old.vgaGain() != next.vgaGain()) nativeDevice.vga(next.vgaGain());
                if (old.amp() != next.amp()) nativeDevice.amp(next.amp());
                if (old.biasTee() != next.biasTee()) nativeDevice.bias(next.biasTee());
                current = next;
                configuration = updated;
            } catch (Throwable e) {
                recordFailure(e); // do not claim a partially applied configuration
                throw new SourceException("HackRF runtime configuration failed; restart source", e);
            }
        }
    }

    private void recordFailure(Throwable e) {
        Throwable first = failure.get();
        if (first == null) {
            if (!failure.compareAndSet(null, e)) first = failure.get();
        }
        if (first != null && first != e) first.addSuppressed(e);
        stopping = true;
    }

    /** Called under management lock after the worker stops delivering. */
    private void finish() {
        stopping = true;
        boolean quiesced = true;
        if (nativeDevice != null) {
            try { nativeDevice.close(); }
            catch (Throwable e) { recordFailure(e); quiesced = false; }
            nativeDevice = null;
        }
        if (pool != null) {
            try { pool.close(); }
            catch (Throwable e) { recordFailure(e); }
        }
        // Native callbacks are quiescent on successful close. Do not clear the
        // raw queue if native shutdown failed: the stopping flag makes late callbacks return.
        if (quiesced) {
            free = null;
            ready = null;
            filling = null;
        }
        endNanos = System.nanoTime();
        state = failure.get() == null ? ComponentState.STOPPED : ComponentState.FAILED;
    }

    @Override public void requestStop() { stopping = true; }

    @Override public void stop() {
        if (Thread.currentThread() == worker) throw new IllegalStateException("Use requestStop from sample callback");
        requestStop();
        Thread owned;
        synchronized (management) {
            if (state == ComponentState.CLOSED) return;
            if (state == ComponentState.CONFIGURED) { state = ComponentState.STOPPED; return; }
            if (state == ComponentState.RUNNING) state = ComponentState.STOPPING;
            owned = worker;
        }
        if (owned != null) {
            boolean interrupted = false;
            while (owned.isAlive()) {
                try { owned.join(); } catch (InterruptedException e) { interrupted = true; }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    @Override public void close() {
        stop();
        synchronized (management) { state = ComponentState.CLOSED; }
    }

    /** Waits for the acquisition worker without initiating cancellation. */
    public boolean awaitCompletion(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout);
        if (timeout.isNegative()) throw new IllegalArgumentException("Negative timeout");
        Thread t = worker;
        if (t != null && t.isAlive() && !timeout.isZero()) {
            long millis = timeout.toMillis();
            t.join(millis, timeout.minusMillis(millis).getNano());
        }
        return state == ComponentState.STOPPED || state == ComponentState.FAILED || state == ComponentState.CLOSED;
    }

    @Override public MonitoringSnapshot monitoringSnapshot() {
        HackrfSettings s = current;
        ArrayBlockingQueue<RawBlock> q = ready;
        long end = endNanos == 0 ? System.nanoTime() : endNanos;
        double elapsed = startNanos == 0 ? 0 : Math.max(0, (end - startNanos) * 1e-9);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source.active", isRunning() && !stopping);
        m.put("source.sample_rate", (double) s.sampleRate());
        m.put("source.center_frequency", (double) s.frequency());
        m.put("source.lna_gain", s.lnaGain());
        m.put("source.vga_gain", s.vgaGain());
        m.put("source.amp_enable", s.amp());
        m.put("source.bias_tee_request", s.biasTee());
        m.put("source.bandwidth_request", s.bandwidth());
        m.put("source.samples", samples);
        m.put("source.blocks", blocks);
        m.put("source.usb_callbacks", callbacks);
        m.put("source.usb_bytes", rawBytes);
        m.put("source.queue_depth", q == null ? 0 : q.size());
        m.put("source.queue_overruns", queueOverruns);
        m.put("source.elapsed_s", elapsed);
        m.put("source.realtime_factor", elapsed == 0 ? 0.0 : samples / (double) s.sampleRate() / elapsed);
        m.put("source.last_block_time_ns", lastTimestamp);
        m.put("source.timestamp_source", "host_anchored_sample_clock");
        m.put("source.errors", failure.get() == null ? 0L : 1L);
        m.put("source.failure", failure.get() == null ? "" : failure.get().toString());
        return new MonitoringSnapshot(System.currentTimeMillis() * 1_000_000L, m);
    }

    @Override public Collection<MonitoringDescriptor> monitoringDescriptors() { return DESCRIPTORS; }
    private static MonitoringDescriptor metric(String key, MonitoringType type, String unit, String description) {
        return new MonitoringDescriptor("source." + key, type, unit, description);
    }
    private static final List<MonitoringDescriptor> DESCRIPTORS = List.of(
            metric("active", MonitoringType.BOOLEAN, "", "Acquisition running"),
            metric("sample_rate", MonitoringType.DOUBLE, "Hz", "Accepted requested sample rate, not measured"),
            metric("center_frequency", MonitoringType.DOUBLE, "Hz", "Accepted requested frequency, not measured"),
            metric("lna_gain", MonitoringType.INTEGER, "dB", "Accepted IF gain request"),
            metric("vga_gain", MonitoringType.INTEGER, "dB", "Accepted VGA gain request"),
            metric("amp_enable", MonitoringType.BOOLEAN, "", "Accepted amplifier request"),
            metric("bias_tee_request", MonitoringType.BOOLEAN, "", "Requested bias power during RX"),
            metric("bandwidth_request", MonitoringType.INTEGER, "Hz", "Requested filter; zero means automatic"),
            metric("samples", MonitoringType.LONG, "samples", "Delivered complex samples"),
            metric("blocks", MonitoringType.LONG, "blocks", "Delivered blocks"),
            metric("usb_callbacks", MonitoringType.LONG, "", "Nonempty USB callbacks"),
            metric("usb_bytes", MonitoringType.LONG, "bytes", "Bytes received by native callback"),
            metric("queue_depth", MonitoringType.INTEGER, "blocks", "Queued complete raw blocks"),
            metric("queue_overruns", MonitoringType.LONG, "", "Detected fatal Java buffering exhaustion"),
            metric("elapsed_s", MonitoringType.DOUBLE, "s", "Elapsed acquisition time"),
            metric("realtime_factor", MonitoringType.DOUBLE, "", "Delivered signal seconds / wall seconds"),
            metric("last_block_time_ns", MonitoringType.LONG, "ns", "Estimated first sample time of last delivered block"),
            metric("timestamp_source", MonitoringType.STRING, "", "Host clock estimate, not hardware timestamps"),
            metric("errors", MonitoringType.LONG, "", "Retained terminal failure count"),
            metric("failure", MonitoringType.STRING, "", "First terminal failure"));
}
