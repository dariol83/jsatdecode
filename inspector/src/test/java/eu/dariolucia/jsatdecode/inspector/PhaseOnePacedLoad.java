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

/** Opt-in paced synthetic recorder/scanner load experiment; not a hardware test. */
public final class PhaseOnePacedLoad {
    private static final int RATE = 2_000_000, BLOCK = 16_384;
    private static final int BLOCKS = Integer.getInteger("phase1.blocks", 250);
    private static final int TAPS = Integer.getInteger("phase1.taps", 1025);
    private static final int CHANNELS = Integer.getInteger("phase1.channels", 4);
    private PhaseOnePacedLoad() { }

    public static void main(String[] args) throws Exception {
        if (BLOCKS < 1 || BLOCKS > 10000 || CHANNELS < 0 || CHANNELS > 4)
            throw new IllegalArgumentException("Invalid block or channel count");
        Path directory = Files.createTempDirectory("phase1-paced-");
        try {
            Result off = run(directory.resolve("off"), false);
            Result on = run(directory.resolve("on"), true);
            if (Files.mismatch(off.file, on.file) != -1) throw new AssertionError("OFF/ON recorder bytes differ");
            if (Files.size(off.file) != (long) BLOCK * BLOCKS * 8) throw new AssertionError("Incorrect recorder byte count");
            System.out.printf("Recordings identical: %d bytes; rate=%d, blocks=%d, samples/block=%d, duration=%.3f s, channels=%d, taps=%d%n",
                    Files.size(off.file), RATE, BLOCKS, BLOCK, (double) BLOCK * BLOCKS / RATE, CHANNELS, TAPS);
            System.out.println("OFF " + off);
            System.out.println("ON  " + on);
        } finally {
            try (var files = Files.walk(directory)) {
                for (Path path : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static Result run(Path directory, boolean scanning) throws Exception {
        float[] iq = new float[BLOCK * 2];
        for (int n = 0; n < BLOCK; n++) {
            double phase = 2 * Math.PI * 200_000 * n / RATE;
            iq[2*n] = (float) (0.25 * Math.cos(phase));
            iq[2*n+1] = (float) (0.25 * Math.sin(phase));
        }
        var factory = DiscoveryProviders.discover().providers().stream()
                .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
        long processCpuStart = ProcessHandle.current().info().totalCpuDuration().orElseThrow().toNanos();
        long maxBuffered = 0, maxLag = 0, maxOffer = 0, sampledHeap = 0;
        int[] dropsBySecond = new int[(int) (((long) BLOCKS * BLOCK + RATE - 1) / RATE)];
        int maxQueued = 0;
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
            long start = System.nanoTime();
            for (int blockIndex = 0; blockIndex < BLOCKS; blockIndex++) {
                long due = start + Math.round((double) blockIndex * BLOCK * 1_000_000_000 / RATE);
                long remaining;
                while ((remaining = due - System.nanoTime()) > 0) LockSupport.parkNanos(remaining);
                maxLag = Math.max(maxLag, System.nanoTime() - due);
                sampledHeap = Math.max(sampledHeap, Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory());
                try (var lease = pool.tryAcquire(BLOCK).orElseThrow()) {
                    lease.putInterleaved(iq, 0, 0, BLOCK); lease.publish(0, BLOCK);
                    try (var block = LeasedSampleBlock.from(lease, (long) blockIndex * BLOCK,
                            Math.round((double) blockIndex * BLOCK * 1_000_000_000 / RATE), RATE)) {
                        recorder.offer(block);
                        if (scanner != null) {
                            long begin = System.nanoTime();
                            if (!scanner.offer(block)) dropsBySecond[(int) ((long) blockIndex * BLOCK / RATE)]++;
                            maxOffer = Math.max(maxOffer, System.nanoTime() - begin);
                            var load = scanner.load();
                            maxBuffered = Math.max(maxBuffered, load.bufferedBytes());
                            maxQueued = Math.max(maxQueued, load.queuedBlocks());
                        }
                    }
                }
            }
            recorder.close();
            if (recorder.failure() != null || !recorder.complete()) throw new AssertionError("Recording failed", recorder.failure());
            long drops = scanner == null ? 0 : scanner.droppedBlocks();
            var dropCounts = scanner == null ? new SignalScannerFactory.DropCounts(0, 0, 0, 0) : scanner.dropCounts();
            if (scanner != null && scanner.failure() != null) throw new AssertionError("Scanner failed", scanner.failure());
            if (scanner != null) scanner.close();
            if (pool.statistics().outstandingLeases() != 0) throw new AssertionError("Outstanding leases");
            long elapsed = System.nanoTime() - start;
            long cpu = ProcessHandle.current().info().totalCpuDuration().orElseThrow().toNanos() - processCpuStart;
            return new Result(recorder.file(), elapsed / 1e9, cpu / 1e9, sampledHeap,
                    drops, dropCounts.busy(), dropCounts.queue(), dropCounts.budgetOrSize(),
                    maxQueued, maxBuffered, maxLag / 1e6, maxOffer / 1e6, java.util.Arrays.toString(dropsBySecond));
        }
    }
    private record Result(Path file, double wallSeconds, double processCpuSeconds, long maximumSampledHeapBytes,
                          long analysisDrops, long busyDrops, long queueDrops, long budgetDrops,
                          int peakQueuedBlocks, long peakBufferedBytes,
                          double maximumProducerLagMs, double maximumScannerOfferMs, String dropsBySecond) { }
}
