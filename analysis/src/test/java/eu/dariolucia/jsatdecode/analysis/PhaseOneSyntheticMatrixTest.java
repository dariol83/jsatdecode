package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

/** Deterministic reference signals; frequencies and tolerances are in FFT bins. */
class PhaseOneSyntheticMatrixTest {
    private static final int N = 1024;
    private static StreamingScanner scanner() {
        return new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(4, 2, 1, 32));
    }
    private static ComplexSampleBlock tones(int windows, double[][] frequencies, long seed) {
        float[] iq = new float[2 * N * windows];
        Random noise = new Random(seed);
        for (int n = 0; n < windows * N; n++) {
            double i = 0.02 * noise.nextGaussian(), q = 0.02 * noise.nextGaussian();
            for (double f : frequencies[n / N]) {
                double phase = 2 * Math.PI * f * n / N;
                i += Math.cos(phase); q += Math.sin(phase);
            }
            iq[2*n] = (float)i; iq[2*n+1] = (float)q;
        }
        return new ComplexSampleBlock(iq, windows * N, 0, 0, N);
    }
    @Test void noiseOnlyDoesNotPublishPersistentTracks() {
        for (int seed = 0; seed < 20; seed++) {
            var batch = scanner().accept(tones(4, new double[][]{{},{},{},{}}, seed));
            assertTrue(batch.observations().stream().allMatch(o -> o.tracks().tracks().isEmpty()), "seed " + seed);
        }
    }

    @Test void noiseOnlyControlsAtLargerFftSizesHaveNoPersistentTracks() {
        for (int size : new int[]{4096, 16384}) for (int seed = 0; seed < 4; seed++) {
            var random = new Random(71500L + seed);
            float[] iq = new float[4 * size * 2];
            for (int n = 0; n < iq.length; n++) iq[n] = (float) (0.1 * random.nextGaussian());
            var scanner = new StreamingScanner(size, size, WindowFunction.HANN,
                    new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(4, 2, 1, 32));
            var observations = scanner.accept(new ComplexSampleBlock(iq, 4 * size, 0, 0, size)).observations();
            assertTrue(observations.stream().allMatch(o -> o.tracks().tracks().isEmpty()),
                    "FFT=" + size + " seed=" + seed);
        }
    }

    @Test void noiseOnlyControlsAtMaximumFftHaveNoPersistentTracks() {
        int size = 131072;
        for (int seed = 0; seed < 2; seed++) {
            var random = new Random(79500L + seed);
            var scanner = new StreamingScanner(size, size, WindowFunction.HANN,
                    new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(4, 2, 1, 32));
            for (int frame = 0; frame < 2; frame++) {
                float[] iq = new float[size * 2];
                for (int n = 0; n < iq.length; n++) iq[n] = (float) (0.1 * random.nextGaussian());
                var observation = scanner.accept(new ComplexSampleBlock(iq, size, (long) frame * size,
                        frame * 1_000_000_000L, size)).observations().getFirst();
                assertTrue(observation.tracks().tracks().isEmpty(), "maximum FFT seed=" + seed + " frame=" + frame);
            }
        }
    }
    @Test void twoSeparatedCarriersIncludingDcHaveCorrectCentres() {
        for (int seed = 0; seed < 10; seed++) {
            var batch = scanner().accept(tones(3, new double[][]{{0,150},{0,150},{0,150}}, seed));
            var tracks = batch.observations().getLast().tracks().tracks();
            assertEquals(2, tracks.size(), "seed " + seed);
            assertTrue(tracks.stream().anyMatch(t -> Math.abs(t.region().centerOffsetHz()) < 2));
            assertTrue(tracks.stream().anyMatch(t -> Math.abs(t.region().centerOffsetHz()-150) < 2));
        }
    }
    @Test void slowDriftRetainsIdentityAndReportsObservedFrequency() {
        var batch = scanner().accept(tones(5, new double[][]{{100},{101},{102},{103},{104}}, 719));
        var tracked = batch.observations().get(1).tracks().tracks().getFirst();
        for (int j = 1; j < 5; j++) {
            var tracks = batch.observations().get(j).tracks().tracks();
            assertEquals(1, tracks.size());
            assertEquals(tracked.id(), tracks.getFirst().id());
            assertEquals(100+j, tracks.getFirst().region().centerOffsetHz(), 2);
        }
    }

    @Test void reportsCandidatesAtBothFftEdgesAsSuspectEdges() {
        var observations = scanner().accept(tones(3,
                new double[][]{{-512,511},{-512,511},{-512,511}}, 2712)).observations();
        var tracks = observations.getLast().tracks().tracks();
        assertEquals(2, tracks.size());
        assertTrue(tracks.stream().allMatch(t -> t.region().touchesEdge()));
        assertTrue(tracks.stream().anyMatch(t -> t.region().peakOffsetHz() == -512));
        assertTrue(tracks.stream().anyMatch(t -> t.region().peakOffsetHz() == 511));
    }

    @Test void missingNoiseReferenceDoesNotCountAsSignalLoss() {
        var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(4, 1, 0, 32));
        var initial = scanner.accept(tones(1, new double[][]{{100}}, 871)).observations().getFirst();
        long id = initial.tracks().tracks().getFirst().id();
        var invalid = scanner.accept(new ComplexSampleBlock(new float[N * 2], N, N, 1_000_000_000L, N)).observations().getFirst();
        assertEquals(N, invalid.detection().unreliableBins());
        var stale = invalid.tracks().tracks().getFirst();
        assertEquals(id, stale.id());
        assertEquals(CandidateTracker.Status.STALE, stale.status());
        assertEquals(1, stale.observedWindows());
        assertEquals(0, stale.consecutiveHits());
        var original = tones(1, new double[][]{{100}}, 872);
        float[] iq = new float[N * 2];
        for (int i = 0; i < N; i++) { iq[2*i] = original.i(i); iq[2*i+1] = original.q(i); }
        var recovered = scanner.accept(new ComplexSampleBlock(iq, N, 2L * N, 2_000_000_000L, N)).observations().getFirst();
        assertEquals(id, recovered.tracks().tracks().getFirst().id());
        assertEquals(2, recovered.tracks().tracks().getFirst().observedWindows());
        assertEquals(1, recovered.tracks().tracks().getFirst().consecutiveHits());
    }

    @Test void detectsDigitalWaveformWithoutAssertingItsModulation() {
        int frames = 4, samplesPerSymbol = 16;
        float[] iq = new float[frames * N * 2];
        Random bits = new Random(1281), noise = new Random(1282);
        int symbol = 1;
        for (int n = 0; n < frames * N; n++) {
            if (n % samplesPerSymbol == 0) symbol = bits.nextBoolean() ? 1 : -1;
            double phase = 2 * Math.PI * 200 * n / N;
            iq[2*n] = (float) (symbol * Math.cos(phase) + 0.02 * noise.nextGaussian());
            iq[2*n+1] = (float) (symbol * Math.sin(phase) + 0.02 * noise.nextGaussian());
        }
        var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(32, 2, 1, 32));
        var batch = scanner.accept(new ComplexSampleBlock(iq, frames * N, 0, 0, N));
        assertTrue(batch.observations().getLast().tracks().tracks().stream().anyMatch(t ->
                t.region().method() == SpectralDetector.Method.GLOBAL_COARSE
                        && Math.abs(t.region().centerOffsetHz() - 200) < 32));
    }

    @Test void detectsQuadratureModulatedSyntheticSignalsAtBothFrequencySigns() {
        for (int center : new int[]{-200, 200}) for (int seed = 0; seed < 5; seed++) {
            var symbols = new Random(63000L + seed);
            var noise = new Random(65000L + seed);
            float[] iq = new float[4 * N * 2];
            double si = 1, sq = 1;
            for (int n = 0; n < 4 * N; n++) {
                if (n % 16 == 0) { si = symbols.nextBoolean() ? 1 : -1; sq = symbols.nextBoolean() ? 1 : -1; }
                double phase = 2 * Math.PI * center * n / N, c = Math.cos(phase), s = Math.sin(phase);
                iq[2*n] = (float) (0.5 * (si * c - sq * s) + 0.02 * noise.nextGaussian());
                iq[2*n+1] = (float) (0.5 * (si * s + sq * c) + 0.02 * noise.nextGaussian());
            }
            var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                    new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(32, 2, 1, 32));
            var tracks = scanner.accept(new ComplexSampleBlock(iq, 4 * N, 0, 0, N)).observations().getLast().tracks().tracks();
            assertTrue(tracks.stream().anyMatch(t -> t.region().method() == SpectralDetector.Method.GLOBAL_COARSE
                    && Math.abs(t.region().centerOffsetHz() - center) < 32), "center " + center + " seed " + seed);
        }
    }

    @Test void measuresCarrierRecallAndFalseTracksAcrossInputSnr() {
        double[] amplitudes = {0.05, 0.1, 0.2, 0.4};
        for (double amplitude : amplitudes) {
            int detected = 0, falseTracks = 0;
            for (int seed = 0; seed < 20; seed++) {
                Random random = new Random(9000 + seed);
                float[] iq = new float[4 * N * 2];
                for (int n = 0; n < 4 * N; n++) {
                    double phase = 2 * Math.PI * 140 * n / N;
                    iq[2*n] = (float) (amplitude * Math.cos(phase) + 0.1 * random.nextGaussian());
                    iq[2*n+1] = (float) (amplitude * Math.sin(phase) + 0.1 * random.nextGaussian());
                }
                var observations = scanner().accept(new ComplexSampleBlock(iq, 4 * N, 0, 0, N)).observations();
                var tracks = observations.getLast().tracks().tracks();
                if (tracks.stream().anyMatch(t -> t.status() != CandidateTracker.Status.LOST
                        && Math.abs(t.region().centerOffsetHz() - 140) <= 2)) detected++;
                falseTracks += (int) tracks.stream().filter(t -> t.status() != CandidateTracker.Status.LOST
                        && Math.abs(t.region().centerOffsetHz() - 140) > 2).count();
            }
            System.out.printf(java.util.Locale.ROOT, "CW amplitude=%.2f complex-input SNR=%.2f dB recall=%d/20 falseTracks=%d%n",
                    amplitude, 10 * Math.log10(amplitude * amplitude / 0.02), detected, falseTracks);
            if (amplitude == 0.4) { assertEquals(20, detected); assertEquals(0, falseTracks); }
        }
    }

    @Test void easyFractionalCarriersAcrossTheBandMeetFrequencyAndFalseTrackBounds() {
        double[] frequencies = {-470.25, -255.25, -0.25, 131.25, 460.25};
        double maxError = 0;
        for (double frequency : frequencies) for (int seed = 0; seed < 10; seed++) {
            var random = new Random(36001L + seed);
            float[] iq = new float[3 * N * 2];
            for (int n = 0; n < 3 * N; n++) {
                double phase = 2 * Math.PI * frequency * n / N;
                iq[2*n] = (float) (0.2 * Math.cos(phase) + 0.02 * random.nextGaussian());
                iq[2*n+1] = (float) (0.2 * Math.sin(phase) + 0.02 * random.nextGaussian());
            }
            var scanner = new StreamingScanner(N, N, WindowFunction.HANN,
                    new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(4, 2, 1, 32));
            var tracks = scanner.accept(new ComplexSampleBlock(iq, 3 * N, 0, 0, N))
                    .observations().getLast().tracks().tracks();
            assertEquals(1, tracks.size(), "frequency " + frequency + " seed " + seed + " tracks " + tracks);
            double error = Math.abs(tracks.getFirst().region().centerOffsetHz() - frequency);
            assertTrue(error <= 2, "frequency " + frequency + " seed " + seed + " error " + error);
            maxError = Math.max(maxError, error);
        }
        System.out.printf(java.util.Locale.ROOT, "Fractional CW: 50/50 detected; false tracks=0; max centre error=%.6f bins%n", maxError);
    }

    @Test void measuresRecallAndFalseTracksForFractionalTonesAcrossSnrAndFrequency() {
        double[] amplitudes = {0.05, 0.1, 0.2, 0.4};
        double[] frequencies = {-430.25, 0.25, 420.25};
        for (double amplitude : amplitudes) {
            int detections = 0, falseTracks = 0;
            for (double frequency : frequencies) for (int seed = 0; seed < 10; seed++) {
                var noise = new Random(84000L + seed);
                float[] iq = new float[4 * N * 2];
                for (int n = 0; n < 4 * N; n++) {
                    double phase = 2 * Math.PI * frequency * n / N;
                    iq[2*n] = (float) (amplitude * Math.cos(phase) + 0.1 * noise.nextGaussian());
                    iq[2*n+1] = (float) (amplitude * Math.sin(phase) + 0.1 * noise.nextGaussian());
                }
                var scanner = new StreamingScanner(N, N, WindowFunction.HANN,
                        new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(4, 2, 1, 32));
                var tracks = scanner.accept(new ComplexSampleBlock(iq, 4 * N, 0, 0, N)).observations().getLast().tracks().tracks();
                if (tracks.stream().anyMatch(t -> t.status() != CandidateTracker.Status.LOST
                        && Math.abs(t.region().centerOffsetHz() - frequency) <= 2)) detections++;
                falseTracks += (int) tracks.stream().filter(t -> t.status() != CandidateTracker.Status.LOST
                        && Math.abs(t.region().centerOffsetHz() - frequency) > 2).count();
            }
            System.out.printf(java.util.Locale.ROOT, "Fractional CW SNR=%.2f dB recall=%d/30 falseTracks=%d%n",
                    10 * Math.log10(amplitude * amplitude / 0.02), detections, falseTracks);
            if (amplitude == 0.4) { assertEquals(30, detections); assertEquals(0, falseTracks); }
        }
    }

    @Test void associationKeepsBothCompatibleTracksInAmbiguousTwoToneUpdate() {
        var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(12, 1, 0, 2));
        var observations = scanner.accept(tones(2, new double[][]{{0,20},{8,-10}}, 319)).observations();
        var first = observations.getFirst().tracks().tracks();
        assertEquals(2, first.size());
        var second = observations.getLast().tracks();
        assertEquals(0, second.rejectedRegions());
        assertEquals(2, second.tracks().size());
        assertTrue(second.tracks().stream().allMatch(t -> t.status() == CandidateTracker.Status.TRACKED));
        assertEquals(first.stream().map(CandidateTracker.Track::id).sorted().toList(),
                second.tracks().stream().map(CandidateTracker.Track::id).sorted().toList());
    }

    @Test void temporaryTwoToneMergeRetainsHeldCandidateOnSeparation() {
        var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(6, 1, 2, 4));
        var windows = scanner.accept(tones(3, new double[][]{{100,110},{105,105},{100,110}}, 7291)).observations();
        var ids = windows.getFirst().tracks().tracks().stream().map(CandidateTracker.Track::id).sorted().toList();
        assertEquals(2, ids.size());
        assertEquals(1, windows.get(1).tracks().tracks().stream().filter(t -> t.status() == CandidateTracker.Status.STALE).count());
        assertTrue(windows.get(1).tracks().tracks().stream().allMatch(t -> t.qualityFlags().contains("POSSIBLE_MERGE")));
        assertEquals(ids, windows.getLast().tracks().tracks().stream().map(CandidateTracker.Track::id).sorted().toList());
        assertTrue(windows.getLast().tracks().tracks().stream().allMatch(t -> t.status() == CandidateTracker.Status.TRACKED));
    }

    @Test void oneToneSplittingIntoTwoReportsAmbiguousSplit() {
        var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(6, 1, 2, 4));
        var windows = scanner.accept(tones(2, new double[][]{{105},{100,110}}, 7292)).observations();
        var split = windows.getLast().tracks().tracks();
        assertEquals(2, split.size());
        assertTrue(split.stream().allMatch(t -> t.qualityFlags().contains("POSSIBLE_SPLIT")));
    }

    @Test void threeSeparatedSyntheticPeaksProduceSymmetrySuggestion() {
        var observations = scanner().accept(tones(3,
                new double[][]{{-80,0,80},{-80,0,80},{-80,0,80}}, 7231)).observations();
        var candidates = observations.getLast().tracks().tracks().stream().map(t -> {
            double f = t.region().centerOffsetHz();
            return new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Candidate(t.id(), t.status().name(), f,
                    t.region().peakOffsetHz(), t.region().thresholdWidthHz(), t.region().excessPower(), false,
                    t.region().method().name(), t.lastSeenSample(), f - 0.5, f + 0.5);
        }).toList();
        var groups = eu.dariolucia.jsatdecode.api.analysis.SpectralSymmetry.find(candidates, 1, 16);
        assertEquals(1, groups.groups().size());
        assertFalse(groups.truncated());
    }
}
