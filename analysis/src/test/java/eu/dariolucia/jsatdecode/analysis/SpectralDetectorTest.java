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
    @Test void flagsSeparateMaximaInsideOneContiguousRegion() {
        int size = 1024;
        float[] iq = new float[size * 2];
        Random random = new Random(3221);
        for (int n = 0; n < size; n++) {
            double i = .01 * random.nextGaussian(), q = .01 * random.nextGaussian();
            for (int k = 0; k < 3; k++) {
                double phase = 2 * Math.PI * (120 + k) * n / size, amplitude = k == 1 ? .3 : 1;
                i += amplitude * Math.cos(phase); q += amplitude * Math.sin(phase);
            }
            iq[2*n] = (float) i; iq[2*n+1] = (float) q;
        }
        var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR).analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
        var regions = new SpectralDetector(32, 3, 25, 1, 16).detect(psd).regions();
        assertEquals(1, regions.size());
        assertTrue(regions.getFirst().possibleMultiplePeaks());
        assertFalse(new SpectralDetector(32, 3, 25, 1, 16).detect(spectrum(120)).regions().getFirst().possibleMultiplePeaks());
    }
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

    @Test void localReferenceRatiosMatchIndependentlySortedNoiseBins() {
        var psd = spectrum(120);
        var region = new SpectralDetector(32, 3, 25, 1, 16).detect(psd).regions().getFirst();
        assertEquals(region.firstBin(), region.lastBin());
        int bin = region.firstBin();
        double[] reference = new double[64];
        for (int d = 4; d <= 35; d++) {
            reference[2 * (d - 4)] = psd.density(bin - d);
            reference[2 * (d - 4) + 1] = psd.density(bin + d);
        }
        Arrays.sort(reference);
        double median = (reference[31] + reference[32]) / 2;
        assertEquals(10 * Math.log10(psd.density(bin) / median), region.peakToLocalMedianDb(), 1e-10);
        assertEquals(10 * Math.log10((psd.density(bin) - median) / median), region.excessToLocalMedianDb(), 1e-10);
    }

    @Test void gaussianAssumptionProducesReasonableMeanToneSnr() {
        int size = 1024, trials = 40;
        double sum = 0;
        for (int seed = 0; seed < trials; seed++) {
            Random random = new Random(3921 + seed);
            float[] iq = new float[size * 2];
            for (int n = 0; n < size; n++) {
                double phase = 2 * Math.PI * 120 * n / size;
                iq[2*n] = (float) (Math.cos(phase) + 0.1 * random.nextGaussian());
                iq[2*n+1] = (float) (Math.sin(phase) + 0.1 * random.nextGaussian());
            }
            var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                    .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
            var region = new SpectralDetector(32, 3, 25, 1, 16).detect(psd).regions().getFirst();
            assertEquals(region.firstBin(), region.lastBin());
            var candidate = new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Candidate(1, "NEW", 120, 120,
                    1, region.excessPower(), false, "LOCAL_MEDIAN", 0, 119.5, 120.5,
                    java.util.List.of(), null, region.peakToLocalMedianDb(), region.excessToLocalMedianDb());
            assertNotNull(candidate.estimatedSnrAssumingGaussianNoiseDb());
            sum += candidate.estimatedSnrAssumingGaussianNoiseDb();
        }
        double expected = 10 * Math.log10(size / 0.02);
        double observed = sum / trials;
        System.out.printf(java.util.Locale.ROOT, "Gaussian CW threshold-band SNR mean=%.3f dB theoretical=%.3f dB%n", observed, expected);
        assertEquals(expected, observed, 1.5);
    }

    @Test void elevatedLocalReferenceSuppressesSnrEvidenceButKeepsCandidateInspectable() {
        int size = 1024;
        double[] i = new double[size], q = new double[size];
        Random random = new Random(77201);
        for (int bin = 0; bin < size; bin++) {
            double scale = bin >= 128 && bin < 192 ? 8 : 1;
            i[bin] = scale * random.nextGaussian(); q[bin] = scale * random.nextGaussian();
        }
        i[160] += 2000;
        new ComplexFft(size).inverse(i, q);
        float[] iq = new float[size * 2];
        for (int n = 0; n < size; n++) { iq[2*n] = (float)i[n]; iq[2*n+1] = (float)q[n]; }
        var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
        var result = new SpectralDetector(32, 3, 25, 1, 16).detect(psd);
        var local = result.regions().stream().filter(r -> r.method() == SpectralDetector.Method.LOCAL_MEDIAN
                && Math.abs(r.centerOffsetHz() - 160) < 1).findFirst().orElseThrow();
        assertTrue(result.unreliableBins() > 0);
        assertNull(local.peakToLocalMedianDb());
        assertNull(local.excessToLocalMedianDb());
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
        assertNull(band.peakToLocalMedianDb());
        assertNull(band.excessToLocalMedianDb());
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
