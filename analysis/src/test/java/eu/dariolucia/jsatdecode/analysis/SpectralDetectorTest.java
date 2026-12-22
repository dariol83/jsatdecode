package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import org.junit.jupiter.api.Test;
import java.util.Random;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

/** Fixed-seed easy-case tests for local spectral thresholding and invalid references. */
class SpectralDetectorTest {
    private static PowerSpectrum.Result spectrum(int... tones) {
        int size = 1024;
        float[] iq = new float[size * 2];
        Random random = new Random(4302);
        for (int n = 0; n < size; n++) {
            double i = 0.02 * random.nextGaussian(), q = 0.02 * random.nextGaussian();
            for (int tone : tones) {
                double phase = 2 * Math.PI * tone * n / size;
                i += Math.cos(phase); q += Math.sin(phase);
            }
            iq[n * 2] = (float) i; iq[n * 2 + 1] = (float) q;
        }
        return new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
    }

    @Test void findsTwoDistinctTonesAndNoNoiseOnlyRegions() {
        var detector = new SpectralDetector(32, 3, 25, 1, 16);
        assertEquals(0, detector.detect(spectrum()).totalRegions());
        var result = detector.detect(spectrum(-130, 120));
        assertEquals(2, result.totalRegions());
        assertTrue(result.regions().stream().anyMatch(r -> Math.abs(r.centerOffsetHz() + 130) < 1));
        assertTrue(result.regions().stream().anyMatch(r -> Math.abs(r.centerOffsetHz() - 120) < 1));
        var adjacentGroups = detector.detect(spectrum(128, 144));
        assertEquals(2, adjacentGroups.totalRegions());
        assertTrue(adjacentGroups.regions().stream().noneMatch(r -> r.method() == SpectralDetector.Method.GLOBAL_COARSE));
    }

    @Test void reportsTruncationAndUnreliableZeroNoiseReference() {
        var detector = new SpectralDetector(16, 2, 25, 1, 1);
        var result = detector.detect(spectrum(-130, 120));
        assertEquals(2, result.totalRegions());
        assertEquals(1, result.regions().size());
        var zeros = new PowerSpectrum(1024, WindowFunction.HANN).analyse(
                new ComplexSampleBlock(new float[2048], 1024, 0, 0, 1024));
        var invalid = detector.detect(zeros);
        assertEquals(1024, invalid.unreliableBins());
        assertTrue(invalid.regions().isEmpty());
    }

    @Test void medianMatchesSortedReferenceForBoundedNeighbourhoods() {
        Random random = new Random(932);
        for (int count = 4; count <= 256; count++) {
            for (int trial = 0; trial < 20; trial++) {
                double[] values = new double[count];
                for (int n = 0; n < count; n++) values[n] = random.nextInt(20);
                if (trial == 0) values[0] = Double.POSITIVE_INFINITY;
                if (trial == 1) values[0] = Double.NaN;
                double[] sorted = values.clone();
                Arrays.sort(sorted);
                double expected = count % 2 == 0 ? (sorted[count / 2 - 1] + sorted[count / 2]) / 2 : sorted[count / 2];
                assertEquals(expected, SpectralDetector.median(values, count));
            }
        }
    }

    @Test void detectsWellSeparatedBandlimitedNoiseWithoutFragmentingIt() {
        int size = 1024;
        double[] i = new double[size], q = new double[size];
        Random random = new Random(7109);
        for (int bin = 0; bin < size; bin++) {
            double amplitude = bin >= 128 && bin < 192 ? 4 : 1;
            i[bin] = random.nextGaussian() * amplitude;
            q[bin] = random.nextGaussian() * amplitude;
        }
        new ComplexFft(size).inverse(i, q);
        float[] iq = new float[size * 2];
        for (int n = 0; n < size; n++) { iq[2 * n] = (float) i[n]; iq[2 * n + 1] = (float) q[n]; }
        var spectrum = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
        var result = new SpectralDetector(32, 3, 25, 1, 16).detect(spectrum);
        var band = result.regions().stream().filter(r -> r.method() == SpectralDetector.Method.GLOBAL_COARSE
                && r.centerOffsetHz() > 140 && r.centerOffsetHz() < 180).findFirst().orElseThrow();
        assertEquals(64, band.thresholdWidthHz(), 6.4, result.toString());
        assertEquals(0, new SpectralDetector(32, 3, 25, 80, 16).detect(spectrum).totalRegions(),
                "A coarse region below the configured minimum width must not be published");
    }

    @Test void noiseControlsEdgeToneAndSlowDrift() {
        var detector = new SpectralDetector(32, 3, 25, 1, 16);
        for (int seed = 0; seed < 20; seed++) {
            int size = 1024;
            float[] noise = new float[size * 2];
            Random random = new Random(seed);
            for (int n = 0; n < noise.length; n++) noise[n] = (float) random.nextGaussian();
            var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                    .analyse(new ComplexSampleBlock(noise, size, 0, 0, size));
            assertEquals(0, detector.detect(psd).totalRegions(), "Noise seed " + seed);
        }
        assertTrue(detector.detect(spectrum(-512)).regions().stream().anyMatch(SpectralDetector.Region::touchesEdge));
        var tracker = new CandidateTracker(4, 2, 1, 8);
        long id = -1;
        for (int frame = 0; frame < 5; frame++) {
            var tracks = tracker.update(frame * 1024L, detector.detect(spectrum(-120 + frame))).tracks();
            if (frame == 0) { assertTrue(tracks.isEmpty()); continue; }
            assertEquals(1, tracks.size());
            if (id < 0) id = tracks.getFirst().id();
            assertEquals(id, tracks.getFirst().id());
            assertEquals(-120 + frame, tracks.getFirst().region().peakOffsetHz(), 1);
        }
    }

    @Test void masksExcludeContaminationFromReferenceWithoutHidingTargets() {
        int size = 1024;
        double[] i = new double[size], q = new double[size];
        Arrays.fill(i, 1);
        i[0] = 32;
        for (int bin = 4; bin <= 35; bin++) i[bin] = 4;
        new ComplexFft(size).inverse(i, q);
        float[] iq = new float[size * 2];
        for (int n = 0; n < size; n++) { iq[2 * n] = (float) i[n]; iq[2 * n + 1] = (float) q[n]; }
        var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
        var contaminated = new SpectralDetector(32, 3, 25, 1, 16).detect(psd);
        assertTrue(contaminated.regions().stream().noneMatch(r -> r.method() == SpectralDetector.Method.LOCAL_MEDIAN
                && Math.abs(r.peakOffsetHz()) < 0.5));
        var mask = new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask(3.5, 35.5, "interference");
        var cleaned = new SpectralDetector(32, 3, 25, 1, 16, java.util.List.of(mask)).detect(psd);
        assertTrue(cleaned.regions().stream().anyMatch(r -> r.method() == SpectralDetector.Method.LOCAL_MEDIAN
                && Math.abs(r.peakOffsetHz()) < 0.5));
        var all = new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask(-512, 512, "all bins");
        var noReference = new SpectralDetector(32, 3, 25, 1, 16, java.util.List.of(all)).detect(psd);
        assertEquals(1024, noReference.unreliableBins());
        assertTrue(noReference.coarseReferenceUnreliable());
        assertTrue(noReference.regions().isEmpty());
    }
}
