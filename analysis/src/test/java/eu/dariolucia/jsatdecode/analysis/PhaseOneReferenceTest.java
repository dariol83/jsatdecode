package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Predeclared easy-case broadband, timed burst and unresolved-adjacent-tone fixtures. */
class PhaseOneReferenceTest {
    private static PowerSpectrum.Result bandlimited(int seed) {
        int size = 1024;
        double[] i = new double[size], q = new double[size];
        Random random = new Random(seed);
        for (int bin = 0; bin < size; bin++) {
            double amplitude = bin >= 128 && bin < 192 ? 4 : 1;
            i[bin] = amplitude * random.nextGaussian();
            q[bin] = amplitude * random.nextGaussian();
        }
        new ComplexFft(size).inverse(i, q);
        float[] iq = new float[size * 2];
        for (int n = 0; n < size; n++) { iq[2 * n] = (float) i[n]; iq[2 * n + 1] = (float) q[n]; }
        return new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
    }

    @Test void tenIndependentBroadbandPairsMeetDeclaredWidthAndTrackingBounds() {
        double maximumWidthError = 0, maximumCenterError = 0;
        for (int seed = 7100; seed < 7110; seed++) {
            var detector = new SpectralDetector(32, 3, 25, 1, 16);
            var tracker = new CandidateTracker(16, 2, 1, 16);
            for (int frame = 0; frame < 2; frame++) {
                var detection = detector.detect(bandlimited(seed + frame * 100));
                var coarse = detection.regions().stream().filter(r -> r.method() == SpectralDetector.Method.GLOBAL_COARSE
                        && r.centerOffsetHz() > 140 && r.centerOffsetHz() < 180).findFirst().orElseThrow();
                assertEquals(64, coarse.thresholdWidthHz(), 6.4, "seed " + seed + ", frame " + frame);
                assertEquals(159.5, coarse.centerOffsetHz(), 8, "seed " + seed + ", frame " + frame);
                maximumWidthError = Math.max(maximumWidthError, Math.abs(64 - coarse.thresholdWidthHz()));
                maximumCenterError = Math.max(maximumCenterError, Math.abs(159.5 - coarse.centerOffsetHz()));
                var tracks = tracker.update(frame * 1024L, detection).tracks();
                if (frame == 1) assertEquals(1, tracks.size(), "seed " + seed + ": " + tracks);
            }
        }
        System.out.printf(java.util.Locale.ROOT, "Broadband reference: 20 observations, 10 tracks; max width error=%.6f Hz, max centroid error=%.6f Hz%n",
                maximumWidthError, maximumCenterError);
    }

    @Test void broadbandWidthAndCentroidCoverMultipleWidthsAndFrequencySigns() {
        int size = 1024, cases = 0;
        double maximumWidthError = 0, maximumCenterFraction = 0;
        // Predetermined high-SNR controls: group-aligned widths, both signs,
        // five independent random spectra. Error bounds are fixed before running.
        for (int firstBin : new int[]{128, 704}) for (int width : new int[]{32, 64, 96})
            for (int seed = 0; seed < 5; seed++) {
                double[] i = new double[size], q = new double[size];
                Random random = new Random(93200L + seed);
                for (int bin = 0; bin < size; bin++) {
                    double amplitude = bin >= firstBin && bin < firstBin + width ? 8 : 1;
                    i[bin] = amplitude * random.nextGaussian(); q[bin] = amplitude * random.nextGaussian();
                }
                new ComplexFft(size).inverse(i, q);
                float[] iq = new float[size * 2];
                for (int n = 0; n < size; n++) { iq[2*n] = (float) i[n]; iq[2*n+1] = (float) q[n]; }
                var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                        .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
                var regions = new SpectralDetector(32, 3, 25, 1, 16).detect(psd).regions();
                double expectedCenter = (firstBin >= size / 2 ? firstBin - size : firstBin) + (width - 1) / 2.0;
                var coarse = regions.stream().filter(r -> r.method() == SpectralDetector.Method.GLOBAL_COARSE
                        && Math.abs(r.centerOffsetHz() - expectedCenter) < width / 2.0).findFirst().orElseThrow();
                double widthError = Math.abs(coarse.thresholdWidthHz() - width);
                double centerFraction = Math.abs(coarse.centerOffsetHz() - expectedCenter) / width;
                assertTrue(widthError <= Math.max(2, 0.1 * width), "width " + width + " seed " + seed);
                assertTrue(centerFraction <= 0.2, "centroid width " + width + " seed " + seed);
                maximumWidthError = Math.max(maximumWidthError, widthError);
                maximumCenterFraction = Math.max(maximumCenterFraction, centerFraction);
                cases++;
            }
        System.out.printf(java.util.Locale.ROOT, "Broadband matrix %d cases: max width error=%.4f bins; max centroid error=%.4f of width%n",
                cases, maximumWidthError, maximumCenterFraction);
    }

    @Test void unalignedBroadbandWidthMeetsReferenceTolerance() {
        int size = 1024, cases = 0;
        double maximumError = 0;
        for (int width : new int[]{32, 64, 96}) for (int base : new int[]{128, 704})
            for (int shift = 0; shift < 16; shift++) for (int seed = 0; seed < 3; seed++) {
            int first = base + shift;
            double[] i = new double[size], q = new double[size];
            Random random = new Random(3117 + seed);
            for (int bin = 0; bin < size; bin++) {
                double amplitude = bin >= first && bin < first + width ? 8 : 1;
                i[bin] = amplitude * random.nextGaussian(); q[bin] = amplitude * random.nextGaussian();
            }
            new ComplexFft(size).inverse(i, q);
            float[] iq = new float[size * 2];
            for (int n = 0; n < size; n++) { iq[2*n] = (float) i[n]; iq[2*n+1] = (float) q[n]; }
            var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                    .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
            var coarse = new SpectralDetector(32, 3, 25, 1, 16).detect(psd).regions().stream()
                    .filter(r -> r.method() == SpectralDetector.Method.GLOBAL_COARSE).findFirst().orElseThrow();
            double error = Math.abs(width - coarse.thresholdWidthHz());
            assertTrue(error <= Math.max(2, 0.1 * width), "unaligned broadband extent reference=" + width
                    + " base=" + base + " shift=" + shift + " seed=" + seed + " width=" + coarse.thresholdWidthHz());
            maximumError = Math.max(maximumError, error);
            cases++;
        }
        System.out.printf(java.util.Locale.ROOT, "Unaligned broadband %d cases: max width error=%.4f bins%n", cases, maximumError);
    }

    @Test void measuresBroadbandRecallAndFalseRegionsAcrossPowerRatios() {
        int size = 1024, first = 136, width = 64;
        for (double amplitude : new double[]{1.5, 2, 3, 4, 8}) {
            int detections = 0, falseRegions = 0;
            for (int seed = 0; seed < 20; seed++) {
                double[] i = new double[size], q = new double[size];
                Random random = new Random(75300L + seed);
                for (int bin = 0; bin < size; bin++) {
                    double scale = bin >= first && bin < first + width ? amplitude : 1;
                    i[bin] = scale * random.nextGaussian(); q[bin] = scale * random.nextGaussian();
                }
                new ComplexFft(size).inverse(i, q);
                float[] iq = new float[size * 2];
                for (int n = 0; n < size; n++) { iq[2*n] = (float) i[n]; iq[2*n+1] = (float) q[n]; }
                var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                        .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
                var coarse = new SpectralDetector(32, 3, 25, 1, 16).detect(psd).regions().stream()
                        .filter(r -> r.method() == SpectralDetector.Method.GLOBAL_COARSE).toList();
                if (coarse.stream().anyMatch(r -> Math.abs(r.centerOffsetHz() - (first + (width - 1) / 2.0)) < width / 2.0)) detections++;
                falseRegions += (int) coarse.stream().filter(r -> Math.abs(r.centerOffsetHz() - (first + (width - 1) / 2.0)) >= width / 2.0).count();
            }
            System.out.printf(java.util.Locale.ROOT, "Broadband in-band power ratio=%.2f dB recall=%d/20 falseCoarse=%d%n",
                    20 * Math.log10(amplitude), detections, falseRegions);
            if (amplitude == 8) { assertEquals(20, detections); assertEquals(0, falseRegions); }
        }
    }

    @Test void timedToneBurstTracksOnlyDuringAndAfterObservedWindows() {
        int size = 1024;
        float[] iq = new float[6 * size * 2];
        Random random = new Random(9327);
        for (int n = 0; n < 6 * size; n++) {
            int window = n / size;
            double phase = 2 * Math.PI * 120 * n / size;
            boolean present = window >= 1 && window <= 3;
            iq[2 * n] = (float) (0.02 * random.nextGaussian() + (present ? Math.cos(phase) : 0));
            iq[2 * n + 1] = (float) (0.02 * random.nextGaussian() + (present ? Math.sin(phase) : 0));
        }
        var scanner = new StreamingScanner(size, size, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 2, 1, 16));
        var observations = scanner.accept(new ComplexSampleBlock(iq, 6 * size, 0, 0, size)).observations();
        assertEquals(6, observations.size());
        assertTrue(observations.get(0).tracks().tracks().isEmpty());
        assertTrue(observations.get(1).tracks().tracks().isEmpty());
        List<CandidateTracker.Status> states = new ArrayList<>();
        for (int frame = 2; frame < 6; frame++) states.add(observations.get(frame).tracks().tracks().getFirst().status());
        assertEquals(List.of(CandidateTracker.Status.NEW, CandidateTracker.Status.TRACKED,
                CandidateTracker.Status.STALE, CandidateTracker.Status.LOST), states);
        var lost = observations.getLast().tracks().tracks().getFirst();
        assertEquals(3, lost.detectedWindows());
        assertEquals(5, lost.observedWindows());
    }

    @Test void adjacentTonesAreReportedAsOneAmbiguousContiguousRegion() {
        int size = 1024;
        float[] iq = new float[size * 2];
        Random random = new Random(284);
        for (int n = 0; n < size; n++) {
            double a = 2 * Math.PI * 120 * n / size, b = 2 * Math.PI * 121 * n / size;
            iq[2 * n] = (float) (Math.cos(a) + Math.cos(b) + 0.02 * random.nextGaussian());
            iq[2 * n + 1] = (float) (Math.sin(a) + Math.sin(b) + 0.02 * random.nextGaussian());
        }
        var psd = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, size));
        var detected = new SpectralDetector(32, 3, 25, 1, 16).detect(psd);
        assertEquals(1, detected.totalRegions());
        var region = detected.regions().getFirst();
        assertEquals(SpectralDetector.Method.LOCAL_MEDIAN, region.method());
        assertEquals(2, region.thresholdWidthHz());
        assertTrue(region.peakOffsetHz() == 120 || region.peakOffsetHz() == 121);
    }

    @Test void newSyntheticCarrierReplacesExpiredTrackAtCapacity() {
        int size = 1024;
        float[] iq = new float[size * 4];
        Random random = new Random(46381);
        for (int n = 0; n < size * 2; n++) {
            double frequency = n < size ? 100 : 200;
            double phase = 2 * Math.PI * frequency * n / size;
            iq[2 * n] = (float) (Math.cos(phase) + 0.02 * random.nextGaussian());
            iq[2 * n + 1] = (float) (Math.sin(phase) + 0.02 * random.nextGaussian());
        }
        var scanner = new StreamingScanner(size, size, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(4, 1, 0, 1));
        var windows = scanner.accept(new ComplexSampleBlock(iq, size * 2, 0, 0, size)).observations();
        var first = windows.get(0).tracks().tracks().getFirst();
        var second = windows.get(1).tracks();
        assertEquals(0, second.rejectedRegions());
        assertEquals(2, second.tracks().size());
        assertTrue(second.tracks().stream().anyMatch(t -> t.id() == first.id() && t.status() == CandidateTracker.Status.LOST));
        var replacement = second.tracks().stream().filter(t -> t.status() == CandidateTracker.Status.NEW).findFirst().orElseThrow();
        assertNotEquals(first.id(), replacement.id());
        assertEquals(200, replacement.region().centerOffsetHz(), 2);
    }

    @Test void closestTrackIsReservedBeforeStrongerMovingCarrier() {
        int size = 1024;
        float[] iq = new float[size * 4];
        Random random = new Random(74723);
        for (int n = 0; n < size * 2; n++) {
            double moving = n < size ? 100 : 108;
            double a = 2 * Math.PI * moving * n / size;
            double b = 2 * Math.PI * 110 * n / size;
            iq[2 * n] = (float) (Math.cos(a) + 0.5 * Math.cos(b) + 0.02 * random.nextGaussian());
            iq[2 * n + 1] = (float) (Math.sin(a) + 0.5 * Math.sin(b) + 0.02 * random.nextGaussian());
        }
        var scanner = new StreamingScanner(size, size, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(10, 1, 1, 16));
        var observations = scanner.accept(new ComplexSampleBlock(iq, size * 2, 0, 0, size)).observations();
        var initial = observations.getFirst().tracks().tracks();
        assertEquals(2, initial.size());
        long fixedId = initial.stream().filter(t -> Math.abs(t.region().centerOffsetHz() - 110) < 1).findFirst().orElseThrow().id();
        var next = observations.getLast().tracks().tracks();
        assertEquals(2, next.size());
        assertEquals(110, next.stream().filter(t -> t.id() == fixedId).findFirst().orElseThrow().region().centerOffsetHz(), 1);
    }
}
