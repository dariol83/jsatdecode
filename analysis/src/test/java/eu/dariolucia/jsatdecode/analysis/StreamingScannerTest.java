package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Verifies streaming window assembly, continuity resets and bounded calls. */
class StreamingScannerTest {
    private static StreamingScanner scanner() {
        return new StreamingScanner(1024, 1024, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 2, 1, 16));
    }

    private static float[] fixture(int size) {
        float[] iq = new float[size * 2];
        Random random = new Random(4302);
        for (int n = 0; n < size; n++) {
            double phase = 2 * Math.PI * 120 * n / 1024;
            iq[2 * n] = (float) (Math.cos(phase) + 0.02 * random.nextGaussian());
            iq[2 * n + 1] = (float) (Math.sin(phase) + 0.02 * random.nextGaussian());
        }
        return iq;
    }

    private static ComplexSampleBlock block(float[] iq, int start, int count) {
        return new ComplexSampleBlock(Arrays.copyOfRange(iq, start * 2, (start + count) * 2),
                count, start, 1_000_000_000L + Math.round(start * 1e9 / 1024), 1024);
    }

    @Test void splitInputHasSameObservationsAndTracking() {
        float[] iq = fixture(4096);
        var whole = scanner().accept(block(iq, 0, 4096)).observations();
        var split = scanner();
        var observed = new ArrayList<StreamingScanner.Observation>();
        for (int start = 0; start < 4096;) {
            int count = Math.min(137, 4096 - start);
            observed.addAll(split.accept(block(iq, start, count)).observations());
            start += count;
        }
        assertEquals(whole, observed);
        assertEquals(4, whole.size());
        assertEquals(CandidateTracker.Status.NEW, whole.get(1).tracks().tracks().getFirst().status());
        assertEquals(120, whole.get(1).tracks().tracks().getFirst().region().peakOffsetHz());
    }

    @Test void gapDiscardsPartialWindowAndResetsIdentity() {
        float[] iq = fixture(4096);
        var scanner = scanner();
        scanner.accept(block(iq, 0, 1500));
        var batch = scanner.accept(block(iq, 1600, 1024));
        assertTrue(batch.gap());
        assertEquals(1, batch.generation());
        assertEquals(1600, batch.observations().getFirst().firstSample());
        assertTrue(batch.observations().getFirst().tracks().tracks().isEmpty());
        assertEquals(1, batch.observations().getFirst().generation());
    }

    @Test void rejectsExcessWorkBeforeConsumingSamples() {
        var scanner = scanner();
        float[] iq = fixture(33792);
        assertThrows(IllegalArgumentException.class, () -> scanner.accept(block(iq, 0, 33792)));
        var result = scanner.accept(block(iq, 0, 1024));
        assertFalse(result.gap());
        assertEquals(0, result.observations().getFirst().firstSample());
    }

    @Test void fixedHopSkipsBetweenWindowsWithoutCreatingGaps() {
        float[] iq = fixture(4096);
        var scanner = new StreamingScanner(1024, 1024, 2048, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 1, 1, 16));
        var all = new ArrayList<StreamingScanner.Observation>();
        for (int start = 0; start < 4096;) {
            int count = Math.min(137, 4096 - start);
            var result = scanner.accept(block(iq, start, count));
            assertFalse(result.gap());
            all.addAll(result.observations());
            start += count;
        }
        assertEquals(2, all.size());
        assertEquals(0, all.get(0).firstSample());
        assertEquals(2048, all.get(1).firstSample());
        assertEquals(CandidateTracker.Status.TRACKED, all.get(1).tracks().tracks().getFirst().status());
    }

    @Test void overlappingWindowsMatchAcrossArbitraryPartitions() {
        float[] iq = fixture(4096);
        var detector = new SpectralDetector(32, 3, 25, 1, 16);
        var wholeScanner = new StreamingScanner(1024, 1024, 256, WindowFunction.RECTANGULAR,
                detector, new CandidateTracker(4, 2, 1, 16));
        var expected = wholeScanner.accept(block(iq, 0, 4096)).observations();
        var splitScanner = new StreamingScanner(1024, 1024, 256, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 2, 1, 16));
        var actual = new ArrayList<StreamingScanner.Observation>();
        for (int start = 0; start < 4096;) {
            int count = Math.min(137, 4096 - start);
            actual.addAll(splitScanner.accept(block(iq, start, count)).observations());
            start += count;
        }
        assertEquals(13, expected.size());
        assertEquals(expected, actual);
        for (int index = 0; index < expected.size(); index++)
            assertEquals(index * 256L, expected.get(index).firstSample());
    }

    @Test void overlappingScannerRejectsExcessWorkBeforeConsumingSamples() {
        var scanner = new StreamingScanner(1024, 1024, 256, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 1, 1, 16));
        float[] iq = fixture(9216);
        assertThrows(IllegalArgumentException.class, () -> scanner.accept(block(iq, 0, 9216)));
        var result = scanner.accept(block(iq, 0, 1024));
        assertEquals(0, result.observations().getFirst().firstSample());
    }
}
