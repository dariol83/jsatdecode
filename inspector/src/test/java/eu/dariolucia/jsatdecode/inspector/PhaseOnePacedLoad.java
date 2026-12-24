package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.IqBufferPool;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/** Opt-in paced synthetic recorder/scanner load experiment; not a hardware test. */
public final class PhaseOnePacedLoad {
    private static final int RATE = 2_000_000, BLOCK = 16_384;
    private static final int BLOCKS = Integer.getInteger("phase1.blocks", 250);
    private static final int TAPS = Integer.getInteger("phase1.taps", 1025);
    private static final int CHANNELS = Integer.getInteger("phase1.channels", 4);
    private static final int WARM_BLOCKS = Integer.getInteger("phase1.warmBlocks", 0);
    private static final boolean UI = Boolean.getBoolean("phase1.ui");
    private static final eu.dariolucia.jsatdecode.dsp.fft.SpectrumAveragingDomain DOMAIN =
            eu.dariolucia.jsatdecode.dsp.fft.SpectrumAveragingDomain.valueOf(System.getProperty("phase1.averaging", "LINEAR_POWER"));
    private PhaseOnePacedLoad() { }

    public static void main(String[] args) throws Exception {
        if (BLOCKS < 1 || BLOCKS > 10000 || CHANNELS < 0 || CHANNELS > 4 || WARM_BLOCKS < 0 || WARM_BLOCKS > 1000)
            throw new IllegalArgumentException("Invalid block, warm-up or channel count");
        Path directory = Files.createTempDirectory("phase1-paced-");
        UiProbe ui = UI ? UiProbe.open() : null;
        try {
            Result off = run(directory.resolve("off"), false, ui);
            Result on = run(directory.resolve("on"), true, ui);
            if (Files.mismatch(off.file, on.file) != -1) throw new AssertionError("OFF/ON recorder bytes differ");
            if (Files.size(off.file) != (long) BLOCK * BLOCKS * 8) throw new AssertionError("Incorrect recorder byte count");
            System.out.printf("Recordings identical: %d bytes; rate=%d, blocks=%d, warmBlocks=%d, samples/block=%d, duration=%.3f s, channels=%d, taps=%d, ui=%s, averaging=%s%n",
                    Files.size(off.file), RATE, BLOCKS, WARM_BLOCKS, BLOCK, (double) BLOCK * BLOCKS / RATE, CHANNELS, TAPS, UI, DOMAIN);
            System.out.println("OFF " + off);
            System.out.println("ON  " + on);
        } finally {
            if (ui != null) ui.close();
            try (var files = Files.walk(directory)) {
                for (Path path : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static Result run(Path directory, boolean scanning, UiProbe ui) throws Exception {
        float[] iq = new float[BLOCK * 2];
        for (int n = 0; n < BLOCK; n++) {
            // Exactly 1600 cycles per block: repeating the block is phase-continuous.
            double phase = 2 * Math.PI * 195_312.5 * n / RATE;
            iq[2*n] = (float) (0.25 * Math.cos(phase));
            iq[2*n+1] = (float) (0.25 * Math.sin(phase));
        }
        var factory = DiscoveryProviders.discover().providers().stream()
                .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
        long maxBuffered = 0, maxLag = 0, maxOffer = 0, sampledHeap = 0;
        int[] dropsBySecond = new int[(int) (((long) BLOCKS * BLOCK + RATE - 1) / RATE)];
        int maxQueued = 0;
        if (ui != null) ui.reset();
        try (var pool = new IqBufferPool(32L * 1024 * 1024);
             var recorder = new IqRecorder(directory, 1_000_000, RATE, 0, Instant.parse("2026-01-01T00:00:00Z"),
                     RecordingFormat.CF32, 256, 32L * 1024 * 1024, 65536,
                     path -> FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
             SignalScannerFactory.Session scanner = scanning ? factory.open(RATE) : null) {
            if (scanner != null) {
                int[] offsets = {-600_000, -200_000, 200_000, 600_000};
                for (int index = 0; index < CHANNELS; index++)
                    scanner.openChannel(new SignalScannerFactory.ChannelRequest(offsets[index], 25_000, 32, TAPS, 8192));
            }
            // Explicit optional warm-up is excluded from recording and timed measurements.
            for (int warm = 0; warm < WARM_BLOCKS; warm++) {
                try (var lease = pool.tryAcquire(BLOCK).orElseThrow()) {
                    lease.putInterleaved(iq, 0, 0, BLOCK); lease.publish(0, BLOCK);
                    try (var block = LeasedSampleBlock.from(lease, (long) warm * BLOCK,
                            Math.round((double) warm * BLOCK * 1_000_000_000 / RATE), RATE)) {
                        if (ui != null) block.withView(ui::accept);
                        if (scanner != null) {
                            long deadline = System.nanoTime() + 30_000_000_000L;
                            while (!scanner.offer(block)) {
                                if (System.nanoTime() > deadline || scanner.failure() != null) throw new AssertionError("Scanner warm-up failed");
                                LockSupport.parkNanos(1_000_000);
                            }
                            long target = warm + 1L;
                            while ((scanner.load().processedBlocks() < target || scanner.load().bufferedBytes() != 0) && scanner.failure() == null) {
                                if (System.nanoTime() > deadline) throw new AssertionError("Scanner warm-up timed out");
                                LockSupport.parkNanos(1_000_000);
                            }
                            if (scanner.failure() != null) throw new AssertionError("Scanner warm-up failed", scanner.failure());
                        }
                    }
                }
            }
            var beforeDrops = scanner == null ? new SignalScannerFactory.DropCounts(0, 0, 0, 0) : scanner.dropCounts();
            AllocationProbe allocation = AllocationProbe.start();
            long processCpuStart = ProcessHandle.current().info().totalCpuDuration().orElseThrow().toNanos();
            long start = System.nanoTime();
            long nextUi = start;
            for (int blockIndex = 0; blockIndex < BLOCKS; blockIndex++) {
                long due = start + Math.round((double) blockIndex * BLOCK * 1_000_000_000 / RATE);
                long remaining;
                while ((remaining = due - System.nanoTime()) > 0) LockSupport.parkNanos(remaining);
                maxLag = Math.max(maxLag, System.nanoTime() - due);
                if (ui != null && System.nanoTime() >= nextUi) {
                    ui.submit(scanner);
                    nextUi += 250_000_000L;
                }
                sampledHeap = Math.max(sampledHeap, Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory());
                try (var lease = pool.tryAcquire(BLOCK).orElseThrow()) {
                    lease.putInterleaved(iq, 0, 0, BLOCK); lease.publish(0, BLOCK);
                    long sampleIndex = ((long) WARM_BLOCKS + blockIndex) * BLOCK;
                    try (var block = LeasedSampleBlock.from(lease, sampleIndex,
                            Math.round(sampleIndex * 1_000_000_000.0 / RATE), RATE)) {
                        recorder.offer(block);
                        if (scanner != null) {
                            long begin = System.nanoTime();
                            if (!scanner.offer(block)) dropsBySecond[(int) ((long) blockIndex * BLOCK / RATE)]++;
                            maxOffer = Math.max(maxOffer, System.nanoTime() - begin);
                            var load = scanner.load();
                            maxBuffered = Math.max(maxBuffered, load.bufferedBytes());
                            maxQueued = Math.max(maxQueued, load.queuedBlocks());
                        }
                        if (ui != null) block.withView(ui::accept);
                    }
                }
            }
            long allocatedBytes = allocation.delta();
            long producerElapsed = System.nanoTime() - start;
            long bufferedAtStop = scanner == null ? 0 : scanner.load().bufferedBytes();
            recorder.close();
            if (ui != null) { SwingUtilities.invokeAndWait(() -> { }); ui.check(); }
            if (recorder.failure() != null || !recorder.complete()) throw new AssertionError("Recording failed", recorder.failure());
            long drainStart = System.nanoTime();
            if (scanner != null) {
                long deadline = drainStart + 30_000_000_000L;
                while (scanner.load().bufferedBytes() != 0 && scanner.failure() == null) {
                    if (System.nanoTime() > deadline) throw new AssertionError("Scanner did not drain accepted input");
                    LockSupport.parkNanos(1_000_000);
                }
                var load = scanner.load();
                if (load.acceptedBlocks() != load.processedBlocks()) throw new AssertionError("Accepted scanner input was not processed");
            }
            double drainMillis = (System.nanoTime() - drainStart) / 1e6;
            var dropCounts = scanner == null ? new SignalScannerFactory.DropCounts(0, 0, 0, 0) : scanner.dropCounts();
            long drops = dropCounts.total() - beforeDrops.total();
            if (scanner != null && scanner.failure() != null) throw new AssertionError("Scanner failed", scanner.failure());
            if (scanner != null) scanner.close();
            if (pool.statistics().outstandingLeases() != 0) throw new AssertionError("Outstanding leases");
            long elapsed = System.nanoTime() - start;
            long cpu = ProcessHandle.current().info().totalCpuDuration().orElseThrow().toNanos() - processCpuStart;
            return new Result(recorder.file(), elapsed / 1e9, cpu / 1e9, sampledHeap,
                    drops, dropCounts.busy() - beforeDrops.busy(), dropCounts.queue() - beforeDrops.queue(),
                    dropCounts.budgetOrSize() - beforeDrops.budgetOrSize(), beforeDrops.total(),
                    maxQueued, maxBuffered, bufferedAtStop, drainMillis, producerElapsed / 1e9,
                    maxLag / 1e6, maxOffer / 1e6, java.util.Arrays.toString(dropsBySecond),
                    ui == null ? 0 : ui.callbacks.get(), ui == null ? 0 : ui.maximumLatency.get() / 1e6,
                    ui == null ? 0 : ui.maximumService.get() / 1e6, allocatedBytes, ui == null ? 0 : ui.readyFrames.get(),
                    ui == null ? 0 : ui.distinctFrames.get(), ui == null ? 0 : ui.maximumSpectrum.get() / 1e6,
                    ui == null ? 0 : ui.maximumDiscovery.get() / 1e6, ui == null ? 0 : ui.maximumChannels.get() / 1e6);
        }
    }
    private record Result(Path file, double wallSeconds, double processCpuSeconds, long maximumSampledHeapBytes,
                          long analysisDrops, long busyDrops, long queueDrops, long budgetDrops, long warmupDrops,
                          int peakQueuedBlocks, long peakBufferedBytes, long bufferedBytesAtStop,
                          double drainMillis, double producerSeconds,
                          double maximumProducerLagMs, double maximumScannerOfferMs, String dropsBySecond,
                          long uiCallbacks, double maximumEdtLatencyMs, double maximumEdtServiceMs, long observedJavaAllocatedBytes,
                          long readyFrames, long distinctFrames, double maximumSpectrumMs,
                          double maximumDiscoveryMs, double maximumChannelsMs) { }

    /** Best-effort allocation accounting for threads present at both snapshots. */
    private static final class AllocationProbe {
        private final Object bean;
        private final java.lang.reflect.Method ids, amounts;
        private final java.util.Map<Long, Long> baseline;
        private AllocationProbe(Object bean, java.lang.reflect.Method ids, java.lang.reflect.Method amounts) throws Exception {
            this.bean = bean; this.ids = ids; this.amounts = amounts; baseline = snapshot();
        }
        static AllocationProbe start() {
            try {
                Class<?> management = Class.forName("java.lang.management.ManagementFactory");
                Class<?> base = Class.forName("java.lang.management.ThreadMXBean");
                Class<?> extension = Class.forName("com.sun.management.ThreadMXBean");
                Object bean = management.getMethod("getThreadMXBean").invoke(null);
                if (!extension.isInstance(bean) || !(Boolean) extension.getMethod("isThreadAllocatedMemorySupported").invoke(bean)) return nullProbe();
                if (!(Boolean) extension.getMethod("isThreadAllocatedMemoryEnabled").invoke(bean))
                    extension.getMethod("setThreadAllocatedMemoryEnabled", boolean.class).invoke(bean, true);
                return new AllocationProbe(bean, base.getMethod("getAllThreadIds"), extension.getMethod("getThreadAllocatedBytes", long[].class));
            } catch (Exception e) { return nullProbe(); }
        }
        private static AllocationProbe nullProbe() { return new AllocationProbe(); }
        private AllocationProbe() { bean = null; ids = null; amounts = null; baseline = java.util.Map.of(); }
        private java.util.Map<Long, Long> snapshot() throws Exception {
            long[] threadIds = (long[]) ids.invoke(bean), values = (long[]) amounts.invoke(bean, (Object) threadIds);
            java.util.Map<Long, Long> result = new java.util.HashMap<>();
            for (int i = 0; i < threadIds.length; i++) if (values[i] >= 0) result.put(threadIds[i], values[i]);
            return result;
        }
        long delta() {
            if (bean == null) return -1;
            try {
                long total = 0;
                for (var entry : snapshot().entrySet()) {
                    Long initial = baseline.get(entry.getKey());
                    if (initial != null && entry.getValue() >= initial) total = Math.addExact(total, entry.getValue() - initial);
                }
                return total;
            } catch (Exception e) { return -1; }
        }
    }

    /** Measures queue-to-EDT latency with a visible Inspector and live table updates. */
    private static final class UiProbe implements AutoCloseable {
        private final AtomicBoolean pending = new AtomicBoolean();
        private final AtomicLong callbacks = new AtomicLong(), maximumLatency = new AtomicLong(),
                maximumService = new AtomicLong(), readyFrames = new AtomicLong(), distinctFrames = new AtomicLong(),
                maximumSpectrum = new AtomicLong(), maximumDiscovery = new AtomicLong(), maximumChannels = new AtomicLong();
        private final AtomicReference<Throwable> failure = new AtomicReference<>();
        private long previousFrameTime = Long.MIN_VALUE;
        private InspectorWindow window;
        private InspectorAnalysis spectrum;
        static UiProbe open() throws Exception {
            UiProbe probe = new UiProbe();
            var d = InspectorSettings.defaults();
            var settings = new InspectorSettings(d.ipAddress(), d.frequencyHz(), d.bandwidth(), RATE, 1, d.gain(),
                    d.rxBufferSamples(), d.minDb(), d.maxDb(), d.window(), 4, 131072, 2, 4,
                    d.storageFolder(), d.storageFormat(), false, d.windowWidth(), d.windowHeight(), null, DOMAIN);
            probe.spectrum = new InspectorAnalysis(settings);
            probe.spectrum.start();
            SwingUtilities.invokeAndWait(() -> {
                probe.window = new InspectorWindow(settings, new InspectorWindow.Actions() {
                    public void connect(InspectorSettings settings) { }
                    public void disconnect() { }
                    public void testMode(InspectorSettings settings) { }
                    public void startRecording(InspectorSettings settings) { }
                    public void stopRecording() { }
                    public void changeFft(InspectorSettings settings) { }
                    public void close(InspectorSettings settings) { }
                });
                probe.window.setVisible(true);
                probe.window.setConnection(true, false);
                probe.window.setDiscovery(true, false, "Synthetic load");
            });
            return probe;
        }
        void reset() { callbacks.set(0); maximumLatency.set(0); maximumService.set(0); readyFrames.set(0); distinctFrames.set(0); maximumSpectrum.set(0); maximumDiscovery.set(0); maximumChannels.set(0); failure.set(null); previousFrameTime = Long.MIN_VALUE; }
        void check() {
            if (failure.get() != null) throw new AssertionError("EDT probe failed", failure.get());
            if (callbacks.get() == 0 || distinctFrames.get() < 2) throw new AssertionError("No live maximum-FFT display updates");
        }
        void accept(eu.dariolucia.jsatdecode.api.source.IqSampleView view) { spectrum.accept(view); }
        void submit(SignalScannerFactory.Session scanner) {
            if (!pending.compareAndSet(false, true)) return;
            long submitted = System.nanoTime();
            SwingUtilities.invokeLater(() -> {
                long started = System.nanoTime();
                try {
                    maximumLatency.accumulateAndGet(started - submitted, Math::max);
                    callbacks.incrementAndGet();
                    var frame = spectrum.latest();
                    if (frame.state() == eu.dariolucia.jsatdecode.ui.swing.SpectrumFrame.State.READY) {
                        readyFrames.incrementAndGet();
                        if (frame.timestampNanos() != previousFrameTime) { previousFrameTime = frame.timestampNanos(); distinctFrames.incrementAndGet(); }
                    }
                    var rows = new java.util.ArrayList<eu.dariolucia.jsatdecode.ui.swing.SpectrumFrame>();
                    for (int n = 0; n < 64; n++) { var row = spectrum.pollWaterfall(); if (row == null) break; rows.add(row); }
                    long phase = System.nanoTime();
                    window.display(frame, rows);
                    maximumSpectrum.accumulateAndGet(System.nanoTime() - phase, Math::max);
                    if (scanner != null) {
                        phase = System.nanoTime();
                        var snapshot = scanner.latest();
                        if (snapshot != null) window.displayDiscovery(snapshot, scanner.droppedBlocks());
                        maximumDiscovery.accumulateAndGet(System.nanoTime() - phase, Math::max);
                        phase = System.nanoTime();
                        window.displayChannels(scanner.channels());
                        maximumChannels.accumulateAndGet(System.nanoTime() - phase, Math::max);
                    }
                } catch (Throwable e) { failure.compareAndSet(null, e); }
                finally { maximumService.accumulateAndGet(System.nanoTime() - started, Math::max); pending.set(false); }
            });
        }
        @Override public void close() throws Exception { spectrum.close(); SwingUtilities.invokeAndWait(window::dispose); }
    }
}
