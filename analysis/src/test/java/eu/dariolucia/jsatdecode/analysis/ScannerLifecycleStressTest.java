package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqBufferPool;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deeper Phase 1 lifecycle stress (P1-G05): longer multi-session control races,
 * rapid start/stop cycles, ingress saturation accounting with source-pool lease
 * checks, and cross-session epoch isolation under injected gaps. Finite stress,
 * not an exhaustive proof of all thread schedules.
 */
class ScannerLifecycleStressTest {

    @Test void fourSessionsSurviveInterleavedControlAndFeedingWithExactAccounting() {
        assertTimeoutPreemptively(Duration.ofSeconds(300), () -> {
            int sessions = 4, size = 512, rate = 8192, cycles = 1000;
            var settings = new SignalScannerFactory.ScannerSettings(4096, 4096, 25, 1, 1, 1, 16);
            var executor = Executors.newFixedThreadPool(sessions * 2);
            var start = new CountDownLatch(1);
            var scanners = new ArrayList<SignalScannerFactory.Session>();
            var offerCounts = new ArrayList<AtomicLong>();
            var futures = new ArrayList<java.util.concurrent.Future<?>>();
            long baseline = workers();
            try {
                for (int s = 0; s < sessions; s++) {
                    final int session = s;
                    var scanner = new StandardScannerFactory().open(rate, settings);
                    scanners.add(scanner);
                    long id = scanner.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 256));
                    var done = new AtomicBoolean();
                    var offered = new AtomicLong();
                    offerCounts.add(offered);
                    futures.add(executor.submit(() -> {
                        start.await();
                        long block = 0;
                        while ((!done.get() || block < 1000) && !Thread.currentThread().isInterrupted()) {
                            scanner.offer(toneBlock(block * size, size, 1000, rate, 9000 + session));
                            offered.incrementAndGet();
                            block++;
                            LockSupport.parkNanos(200_000);
                        }
                        return null;
                    }));
                    futures.add(executor.submit(() -> {
                        start.await();
                        try {
                            for (int n = 0; n < cycles; n++) {
                                assertTrue(scanner.retuneChannel(id, n % 2 == 0 ? -1000 : 1000));
                                scanner.setScanning((n & 1) == 0);
                                long extra = scanner.openChannel(new SignalScannerFactory.ChannelRequest(-1500, 600, 4, 127, 128));
                                scanner.monitorChannel(extra);
                                assertTrue(scanner.closeChannel(extra));
                                scanner.monitorChannel(-1);
                                assertNull(scanner.failure());
                            }
                        } finally { done.set(true); }
                        return null;
                    }));
                }
                start.countDown();
                for (var future : futures) future.get(240, TimeUnit.SECONDS);
                for (int i = 0; i < scanners.size(); i++) {
                    var scanner = scanners.get(i);
                    assertEquals(offerCounts.get(i).get(), scanner.load().acceptedBlocks() + scanner.droppedBlocks(),
                            "session " + i + " offer accounting");
                    await(() -> scanner.load().bufferedBytes() == 0 && scanner.failure() == null, 10,
                            "session " + i + " drain");
                    assertNull(scanner.failure());
                    assertEquals(0, scanner.load().bufferedBytes());
                    assertEquals(scanner.load().acceptedBlocks(), scanner.load().processedBlocks());
                    assertEquals(1, scanner.channels().size());
                    assertTrue(scanner.channels().getFirst().generation() >= cycles);
                    assertEquals(1000, scanner.channels().getFirst().request().offsetHz());
                }
            } finally {
                start.countDown();
                executor.shutdownNow();
                for (var scanner : scanners) scanner.close();
                assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
            }
            await(() -> workers() <= baseline, 5, "scanner worker leak");
            assertTrue(workers() <= baseline, "scanner worker leak");
        });
    }

    @Test void twoHundredRapidStartStopCyclesLeaveNoWorkersOrState() {
        assertTimeoutPreemptively(Duration.ofSeconds(180), () -> {
            long baseline = workers();
            var settings = new SignalScannerFactory.ScannerSettings(4096, 4096, 25, 1, 1, 1, 16);
            for (int cycle = 0; cycle < 200; cycle++) {
                var scanner = new StandardScannerFactory().open(8192, settings);
                long attempts = 0;
                for (int block = 0; block < 8; block++) {
                    attempts++;
                    scanner.offer(toneBlock(block * 512L, 512, 1000, 8192, 31_000 + cycle));
                }
                scanner.setScanning(false);
                scanner.setScanning(true);
                long id = scanner.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 256));
                scanner.close();
                assertNull(scanner.failure());
                assertEquals(attempts, scanner.load().acceptedBlocks() + scanner.droppedBlocks());
                assertTrue(scanner.channels().isEmpty() || scanner.channels().size() == 1);
                assertTrue(id > 0);
            }
            await(() -> workers() <= baseline, 5, "scanner worker leak after rapid start/stop");
            assertTrue(workers() <= baseline, "scanner worker leak after rapid start/stop");
        });
    }

    @Test void saturatedIngressAccountsEveryDropAndNeverRetainsSourceLeases() {
        assertTimeoutPreemptively(Duration.ofSeconds(120), () -> {
            int samples = 1024;
            // One window per block so the worker does real per-block FFT+detect work;
            // the producer only copies pre-generated data, so the single-slot queue
            // and one-block ring must saturate.
            var scanner = new StreamingScanner(1024, 1024, WindowFunction.RECTANGULAR,
                    new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 1, 1, 16));
            try (var pool = new IqBufferPool(2L * samples * 8); var ingress = new ScannerIngress(scanner, 1, samples * 8L)) {
                int offers = 300;
                float[][] prepared = new float[offers][];
                for (int block = 0; block < offers; block++)
                    prepared[block] = toneIq(block * samples, samples, 120, 1024, 53_000 + block);
                long accepted = 0, rejected = 0;
                for (int block = 0; block < offers; block++) {
                    try (var writer = pool.tryAcquire(samples).orElseThrow()) {
                        writer.putInterleaved(prepared[block], 0, 0, samples);
                        writer.publish(0, samples);
                        try (var leased = LeasedSampleBlock.from(writer, 0, block * (long) samples, samples)) {
                            if (ingress.offer(leased)) accepted++; else rejected++;
                        }
                    }
                    assertEquals(0, pool.statistics().outstandingLeases(), "lease released after offer " + block);
                }
                assertEquals(offers, accepted + rejected);
                assertEquals(rejected, ingress.droppedBlocks());
                assertEquals(ingress.droppedBlocks(),
                        ingress.lockDrops() + ingress.queueDrops() + ingress.budgetDrops(), "drop category accounting");
                assertTrue(rejected > 0, "expected saturation drops against the slow worker");
                final long acceptedFinal = accepted;
                await(() -> ingress.processedBlocks() == acceptedFinal && ingress.failure() == null, 60, "drain after saturation");
                assertNull(ingress.failure());
                assertEquals(acceptedFinal, ingress.acceptedBlocks());
                assertEquals(acceptedFinal, ingress.processedBlocks());
                ingress.close();
                assertEquals(0, ingress.retainedBytes());
                assertEquals(0, pool.statistics().outstandingLeases());
                assertFalse(ingress.offer(new ComplexSampleBlock(new float[16], 8, 0, 0, 1024)));
            }
        });
    }

    @Test void gapInOneSessionResetsOnlyThatSession() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            long baseline = workers();
            try (var ingressA = new ScannerIngress(new StreamingScanner(1024, 1024, WindowFunction.RECTANGULAR,
                            new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 1, 1, 16)), 8, 8L * 1024 * 8);
                 var ingressB = new ScannerIngress(new StreamingScanner(1024, 1024, WindowFunction.RECTANGULAR,
                            new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 1, 1, 16)), 8, 8L * 1024 * 8)) {
                // Session A: three contiguous blocks.
                for (int block = 0; block < 3; block++)
                    assertTrue(ingressA.offer(block(block * 1024L, 120)));
                await(() -> ingressA.processedBlocks() == 3 && ingressA.failure() == null, 10, "session A drain");
                var latestA = ingressA.latest();
                assertNotNull(latestA);
                assertFalse(latestA.gap());
                long generationA = latestA.generation();
                long idA = latestA.observations().getLast().tracks().tracks().getFirst().id();

                // Session B: one block, then a 1024-sample gap.
                assertTrue(ingressB.offer(block(0, 120)));
                await(() -> ingressB.processedBlocks() == 1 && ingressB.latest() != null && ingressB.failure() == null, 10, "session B first block");
                var before = ingressB.latest();
                long generationB = before.generation();
                long idB = before.observations().getFirst().tracks().tracks().getFirst().id();

                assertTrue(ingressB.offer(block(2048, 120)));
                await(() -> ingressB.latest() != before && ingressB.processedBlocks() == 2 && ingressB.failure() == null, 10, "session B after gap");
                var after = ingressB.latest();
                assertTrue(after.gap());
                assertTrue(after.generation() > generationB);
                long idAfter = after.observations().getFirst().tracks().tracks().getFirst().id();
                assertNotEquals(idB, idAfter, "gap must not reuse the old track identity");

                // Session A is unaffected by B's gap.
                assertSame(latestA, ingressA.latest());
                assertEquals(generationA, ingressA.latest().generation());
                assertEquals(idA, ingressA.latest().observations().getLast().tracks().tracks().getFirst().id());
                assertNull(ingressA.failure());
                assertNull(ingressB.failure());
            }
            await(() -> workers() <= baseline, 5, "scanner worker leak");
            assertTrue(workers() <= baseline, "scanner worker leak");
        });
    }

    private static ComplexSampleBlock block(long firstSample, double frequency) {
        return new ComplexSampleBlock(toneIq(firstSample, 1024, frequency, 1024, 61_000 + (int) firstSample),
                1024, firstSample, Math.round(firstSample * 1e9 / 1024), 1024);
    }

    private static ComplexSampleBlock toneBlock(long firstSample, int count, double frequency, double rate, long seed) {
        return new ComplexSampleBlock(toneIq(firstSample, count, frequency, rate, seed), count, firstSample,
                Math.round(firstSample * 1e9 / rate), rate);
    }

    private static float[] toneIq(long firstSample, int count, double frequency, double rate, long seed) {
        float[] iq = new float[count * 2];
        var noise = new Random(seed);
        for (int n = 0; n < count; n++) {
            double phase = 2 * Math.PI * frequency * (firstSample + n) / rate;
            iq[2 * n] = (float) (Math.cos(phase) + 0.02 * noise.nextGaussian());
            iq[2 * n + 1] = (float) (Math.sin(phase) + 0.02 * noise.nextGaussian());
        }
        return iq;
    }

    private static void await(BooleanSupplier condition, long seconds, String message) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) LockSupport.parkNanos(1_000_000);
        assertTrue(condition.getAsBoolean(), message);
    }

    private static long workers() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && t.getName().equals("signal-scanner")).count();
    }
}
