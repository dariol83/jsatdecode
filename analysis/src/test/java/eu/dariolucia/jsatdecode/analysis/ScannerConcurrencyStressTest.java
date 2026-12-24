package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises control operations while independent sessions receive synthetic samples. */
class ScannerConcurrencyStressTest {
    @Test void simultaneousFeedsAndRapidChannelManagementRemainIsolated() {
        assertTimeoutPreemptively(Duration.ofSeconds(120), () -> {
            int sessions = 3, size = 512, rate = 8192, cycles = 1000;
            var settings = new SignalScannerFactory.ScannerSettings(4096, 4096, 25, 1, 1, 1, 16);
            var executor = Executors.newFixedThreadPool(sessions * 2);
            var start = new CountDownLatch(1);
            var scanners = new ArrayList<SignalScannerFactory.Session>();
            var offerCounts = new ArrayList<AtomicLong>();
            var futures = new ArrayList<java.util.concurrent.Future<?>>();
            long baseline = workers();
            try {
                for (int s = 0; s < sessions; s++) {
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
                            float[] samples = new float[size * 2];
                            for (int n = 0; n < size; n++) {
                                double phase = 2 * Math.PI * 1000 * (block * size + n) / rate;
                                samples[2*n] = (float) Math.cos(phase);
                                samples[2*n+1] = (float) Math.sin(phase);
                            }
                            scanner.offer(new ComplexSampleBlock(samples, size, block * size,
                                    Math.round(block * size * 1e9 / rate), rate));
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
                for (var future : futures) future.get(100, TimeUnit.SECONDS);
                for (int i = 0; i < scanners.size(); i++) {
                    var scanner = scanners.get(i);
                    assertEquals(offerCounts.get(i).get(), scanner.load().acceptedBlocks() + scanner.droppedBlocks());
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    while (scanner.load().bufferedBytes() != 0 && scanner.failure() == null && System.nanoTime() < deadline)
                        LockSupport.parkNanos(1_000_000);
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
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (workers() > baseline && System.nanoTime() < deadline) Thread.sleep(5);
            assertTrue(workers() <= baseline, "scanner worker leak");
        });
    }

    @Test void closeRacingChannelCommandsCompletesWithoutLeakingWorkers() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            long baseline = workers();
            var executor = Executors.newSingleThreadExecutor();
            try {
                for (int cycle = 0; cycle < 100; cycle++) {
                    var scanner = new StandardScannerFactory().open(8192,
                            new SignalScannerFactory.ScannerSettings(4096, 4096, 25, 1, 1, 1, 16));
                    long id = scanner.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 256));
                    var started = new CountDownLatch(1);
                    try {
                        var task = executor.submit(() -> {
                            started.countDown();
                            for (int n = 0; n < 100; n++) {
                                try { scanner.retuneChannel(id, (n & 1) == 0 ? -1000 : 1000); }
                                catch (IllegalStateException stopped) {
                                    assertTrue(stopped.getMessage().contains("Scanner stopped"));
                                    return;
                                }
                            }
                        });
                        assertTrue(started.await(5, TimeUnit.SECONDS));
                        scanner.close();
                        task.get(5, TimeUnit.SECONDS);
                        assertNull(scanner.failure());
                    } finally { scanner.close(); }
                }
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (workers() > baseline && System.nanoTime() < deadline) Thread.sleep(5);
            assertTrue(workers() <= baseline, "scanner worker leak after close race");
        });
    }

    private static long workers() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && t.getName().equals("signal-scanner")).count();
    }
}
