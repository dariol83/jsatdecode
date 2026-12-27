package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqBufferPool;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks ingress lease release, bounded rejection and worker failure cleanup. */
class ScannerIngressTest {
    private static StreamingScanner scanner() {
        return new StreamingScanner(1024, 1024, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 1, 1, 16));
    }

    @Test void acceptedLeaseIsReleasedAfterProcessingAndClose() {
        try (var pool = new IqBufferPool(8192); var ingress = new ScannerIngress(scanner(), 2, 8192)) {
            try (var writer = pool.tryAcquire(1024).orElseThrow()) {
                writer.putInterleaved(new float[2048], 0, 0, 1024);
                writer.publish(0, 1024);
                try (var block = LeasedSampleBlock.from(writer, 0, 0, 1024)) {
                    assertTrue(ingress.offer(block));
                }
            }
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while ((ingress.latest() == null || ingress.processedBlocks() == 0) && ingress.failure() == null) Thread.sleep(5);
            });
            assertNull(ingress.failure());
            assertEquals(1, ingress.acceptedBlocks());
            assertEquals(1, ingress.processedBlocks());
            assertEquals(8192, ingress.capacityBytes());
            var previous = ingress.latest();
            var next = new ComplexSampleBlock(new float[16], 8, 1024, 1_000_000_000L, 1024);
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (!ingress.offer(next) && ingress.failure() == null) Thread.sleep(1);
            });
            assertNull(ingress.failure());
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (ingress.retainedBytes() != 0) Thread.sleep(5);
            });
            assertSame(previous, ingress.latest());
            ingress.close();
            assertEquals(0, ingress.retainedBytes());
            assertEquals(0, pool.statistics().outstandingLeases());
        }
    }

    @Test void rejectsAboveBudgetWithoutRetainingAndReportsWorkerFailure() {
        try (var pool = new IqBufferPool(8192); var ingress = new ScannerIngress(scanner(), 2, 4096)) {
            try (var writer = pool.tryAcquire(1024).orElseThrow()) {
                writer.publish(0, 8);
                try (var block = LeasedSampleBlock.from(writer, 0, 0, 1024)) {
                    assertTrue(ingress.offer(block), "Only the copied valid samples consume the analysis budget");
                }
            }
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (ingress.retainedBytes() != 0) Thread.sleep(5);
            });
            try (var writer = pool.tryAcquire(1024).orElseThrow()) {
                writer.publish(0, 513);
                try (var block = LeasedSampleBlock.from(writer, 8, 0, 1024)) { assertFalse(ingress.offer(block)); }
            }
            assertEquals(1, ingress.droppedBlocks());
            assertEquals(1, ingress.budgetDrops());
            assertEquals(0, pool.statistics().outstandingLeases());
            assertTrue(ingress.offer(new ComplexSampleBlock(new float[16], 8, 0, 0, 2048)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (ingress.failure() == null) Thread.sleep(5);
            });
            ingress.close();
            assertEquals(0, ingress.retainedBytes());
            assertFalse(ingress.offer(new ComplexSampleBlock(new float[16], 8, 0, 0, 1024)));
        }
    }

    @Test void acceptedAnalysisCannotExhaustAOneBufferSourcePool() {
        int samples = 131072;
        long bytes = samples * 8L;
        var scanner = new StreamingScanner(1_000_000, samples, WindowFunction.RECTANGULAR,
                new SpectralDetector(128, 0, 25, 1, 16), new CandidateTracker(4, 1, 1, 16));
        try (var pool = new IqBufferPool(bytes); var ingress = new ScannerIngress(scanner, 1, bytes)) {
            try (var writer = pool.tryAcquire(samples).orElseThrow()) {
                writer.publish(0, samples);
                try (var block = LeasedSampleBlock.from(writer, 0, 0, 1_000_000)) {
                    assertTrue(ingress.offer(block));
                }
            }
            try (var next = pool.tryAcquire(samples).orElseThrow(
                    () -> new AssertionError("Analysis retained the only source buffer"))) {
                assertEquals(samples, next.capacity());
            }
        }
    }

    @Test void reusedSourceBufferCannotChangeAnAcceptedAnalysisBlock() {
        int samples = 1024;
        float[] input = new float[samples * 2];
        var random = new Random(4302);
        for (int n = 0; n < samples; n++) {
            double phase = 2 * Math.PI * 120 * n / samples;
            input[2 * n] = (float) (Math.cos(phase) + 0.02 * random.nextGaussian());
            input[2 * n + 1] = (float) (Math.sin(phase) + 0.02 * random.nextGaussian());
        }
        try (var pool = new IqBufferPool(samples * 8L); var ingress = new ScannerIngress(scanner(), 2, 16384)) {
            try (var writer = pool.tryAcquire(samples).orElseThrow()) {
                writer.putInterleaved(input, 0, 0, samples);
                writer.publish(0, samples);
                try (var block = LeasedSampleBlock.from(writer, 0, 0, samples)) { assertTrue(ingress.offer(block)); }
            }
            try (var reused = pool.tryAcquire(samples).orElseThrow()) {
                reused.putInterleaved(new float[samples * 2], 0, 0, samples);
            }
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (ingress.latest() == null && ingress.failure() == null) Thread.sleep(5);
            });
            assertNull(ingress.failure());
            assertTrue(ingress.latest().observations().getFirst().detection().regions().stream()
                    .anyMatch(region -> Math.abs(region.peakOffsetHz() - 120) < 1));
        }
    }

    @Test void copiedRingWrapPreservesStreamingObservations() {
        var expectedScanner = scanner();
        var expected = new ArrayList<StreamingScanner.Observation>();
        try (var ingress = new ScannerIngress(scanner(), 4, 16384)) {
            for (int block = 0; block < 10; block++) {
                int start = block * 600;
                float[] iq = new float[1200];
                for (int n = 0; n < 600; n++) {
                    double phase = 2 * Math.PI * 120 * (start + n) / 1024;
                    iq[2 * n] = (float) Math.cos(phase); iq[2 * n + 1] = (float) Math.sin(phase);
                }
                var input = new ComplexSampleBlock(iq, 600, start, Math.round(start * 1e9 / 1024), 1024);
                expected.addAll(expectedScanner.accept(input).observations());
                assertTrue(ingress.offer(input));
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                    while (ingress.retainedBytes() != 0 && ingress.failure() == null) Thread.sleep(5);
                });
                assertNull(ingress.failure());
            }
            assertEquals(expected.getLast(), ingress.latest().observations().getLast());
            assertEquals(0, ingress.droppedBlocks());
        }
    }

    @Test void oversizedSourceBlockIsReportedAsAnAnalysisDrop() {
        try (var ingress = new ScannerIngress(scanner(), 2, 8192)) {
            int oversized = 131073;
            assertFalse(ingress.offer(new ComplexSampleBlock(new float[oversized * 2], oversized, 0, 0, 1024)));
            assertEquals(1, ingress.droppedBlocks());
            assertEquals(1, ingress.budgetDrops());
            assertNull(ingress.failure());
            assertTrue(ingress.offer(new ComplexSampleBlock(new float[2048], 1024, 0, 0, 1024)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (ingress.latest() == null && ingress.failure() == null) Thread.sleep(5);
            });
            assertNull(ingress.failure());
        }
    }

    @Test void analysisOnlyDropStartsANewEpochWithoutReusingOldTrack() {
        try (var ingress = new ScannerIngress(scanner(), 2, 8192)) {
            assertTrue(ingress.offer(noisyToneAt(0, 1024)));
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                while ((ingress.latest() == null || ingress.retainedBytes() != 0) && ingress.failure() == null) Thread.sleep(5);
            });
            assertNull(ingress.failure());
            var before = ingress.latest();
            long oldId = before.observations().getFirst().tracks().tracks().getFirst().id();
            assertFalse(ingress.offer(noisyToneAt(1024, 1025)), "one block exceeds the analysis-owned byte budget");
            assertEquals(1, ingress.droppedBlocks());
            assertTrue(ingress.offer(noisyToneAt(2049, 1024)));
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                while ((ingress.latest() == before || ingress.retainedBytes() != 0) && ingress.failure() == null) Thread.sleep(5);
            });
            assertNull(ingress.failure());
            var after = ingress.latest();
            assertTrue(after.gap());
            assertTrue(after.generation() > before.generation());
            assertEquals(2049, after.observations().getFirst().firstSample());
            assertNotEquals(oldId, after.observations().getFirst().tracks().tracks().getFirst().id());
        }
    }

    private static ComplexSampleBlock noisyToneAt(int first, int count) {
        float[] iq = new float[count * 2];
        var noise = new Random(37000L + first);
        for (int n = 0; n < count; n++) {
            double phase = 2 * Math.PI * 120 * (first + n) / 1024;
            iq[2*n] = (float) (Math.cos(phase) + 0.02 * noise.nextGaussian());
            iq[2*n+1] = (float) (Math.sin(phase) + 0.02 * noise.nextGaussian());
        }
        return new ComplexSampleBlock(iq, count, first, Math.round(first * 1e9 / 1024), 1024);
    }
}
