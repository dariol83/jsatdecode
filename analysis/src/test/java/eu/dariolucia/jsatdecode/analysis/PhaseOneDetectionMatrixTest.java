package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Broader deterministic P1-G03 detection matrix: multi-carrier mixtures, close
 * resolvable tones, partial-window bursts, faster drift, an extended SNR
 * recall/false-track sweep and masked-DC suspect handling. Tolerances are fixed
 * before running; lower-SNR rows are measurements, not guaranteed limits.
 */
class PhaseOneDetectionMatrixTest {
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
            iq[2 * n] = (float) i; iq[2 * n + 1] = (float) q;
        }
        return new ComplexSampleBlock(iq, windows * N, 0, 0, N);
    }

    @Test void threeToneMixturesAtBothSignsAreFullyTracked() {
        for (double[] set : new double[][]{{-300, 60, 400}, {-400, -60, 300}}) {
            for (int seed = 0; seed < 10; seed++) {
                var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                        new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(8, 2, 1, 32));
                var batch = scanner.accept(tones(3, new double[][]{set, set, set}, 41_000L + seed));
                var tracks = batch.observations().getLast().tracks().tracks();
                assertEquals(3, tracks.size(), "set " + java.util.Arrays.toString(set) + " seed " + seed + " tracks " + tracks);
                for (double expected : set) {
                    var match = tracks.stream().filter(t -> Math.abs(t.region().centerOffsetHz() - expected) <= 2).findFirst();
                    assertTrue(match.isPresent(), "set " + java.util.Arrays.toString(set) + " seed " + seed
                            + " missing " + expected + " in " + tracks);
                    assertEquals(CandidateTracker.Status.TRACKED, match.get().status());
                }
            }
        }
    }

    @Test void resolvableCloseTonesProduceTwoDistinctTracks() {
        for (int seed = 0; seed < 10; seed++) {
            var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                    new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(8, 2, 1, 32));
            var batch = scanner.accept(tones(3, new double[][]{{100, 130}, {100, 130}, {100, 130}}, 43_000L + seed));
            var tracks = batch.observations().getLast().tracks().tracks();
            assertEquals(2, tracks.size(), "seed " + seed + " tracks " + tracks);
            assertTrue(tracks.stream().anyMatch(t -> Math.abs(t.region().centerOffsetHz() - 100) <= 2));
            assertTrue(tracks.stream().anyMatch(t -> Math.abs(t.region().centerOffsetHz() - 130) <= 2));
        }
    }

    @Test void partialWindowBurstIsDetectedOnceWithoutFalseTracks() {
        float[] iq = new float[6 * N * 2];
        Random random = new Random(9811);
        for (int n = 0; n < 6 * N; n++) {
            int window = n / N;
            boolean present = window == 1 && n % N >= N / 2;
            double phase = 2 * Math.PI * 120 * n / N;
            iq[2 * n] = (float) (0.02 * random.nextGaussian() + (present ? Math.cos(phase) : 0));
            iq[2 * n + 1] = (float) (0.02 * random.nextGaussian() + (present ? Math.sin(phase) : 0));
        }
        var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 16), new CandidateTracker(8, 1, 1, 16));
        var observations = scanner.accept(new ComplexSampleBlock(iq, 6 * N, 0, 0, N)).observations();
        assertEquals(6, observations.size());
        // A half-window burst also excites the coarse broadband path; the
        // narrowband claims below concern the local-median tracks only.
        for (var observation : observations)
            for (var track : observation.tracks().tracks())
                if (track.region().method() == SpectralDetector.Method.LOCAL_MEDIAN)
                    assertTrue(Math.abs(track.region().centerOffsetHz() - 120) <= 2,
                            "false local track at " + track.region().centerOffsetHz());
        assertTrue(observations.get(0).tracks().tracks().isEmpty());
        var burst = localTracks(observations.get(1));
        assertEquals(1, burst.size());
        assertEquals(CandidateTracker.Status.NEW, burst.getFirst().status());
        assertTrue(Math.abs(burst.getFirst().region().centerOffsetHz() - 120) <= 2);
        assertEquals(CandidateTracker.Status.STALE, localTracks(observations.get(2)).getFirst().status());
        var lost = localTracks(observations.get(3)).getFirst();
        assertEquals(CandidateTracker.Status.LOST, lost.status());
        assertEquals(1, lost.detectedWindows());
        assertTrue(observations.get(4).tracks().tracks().isEmpty());
        assertTrue(observations.get(5).tracks().tracks().isEmpty());
    }

    private static List<CandidateTracker.Track> localTracks(StreamingScanner.Observation observation) {
        return observation.tracks().tracks().stream()
                .filter(t -> t.region().method() == SpectralDetector.Method.LOCAL_MEDIAN).toList();
    }

    @Test void fasterDriftRetainsSingleIdentityAcrossLargerSteps() {
        var scanner = new StreamingScanner(N, N, WindowFunction.RECTANGULAR,
                new SpectralDetector(32, 3, 25, 1, 32), new CandidateTracker(16, 2, 1, 16));
        var batch = scanner.accept(tones(5, new double[][]{{100}, {110}, {120}, {130}, {140}}, 719));
        var published = batch.observations().get(1).tracks().tracks().getFirst();
        for (int j = 1; j < 5; j++) {
            var tracks = batch.observations().get(j).tracks().tracks();
            assertEquals(1, tracks.size());
            assertEquals(published.id(), tracks.getFirst().id());
            assertEquals(100 + 10 * j, tracks.getFirst().region().centerOffsetHz(), 2);
        }
    }

    @Test void recallAndFalseTracksAcrossExtendedSnrSweep() {
        double[] amplitudes = {0.06, 0.08, 0.12, 0.16, 0.2, 0.28, 0.4};
        for (double amplitude : amplitudes) {
            int detected = 0, falseTracks = 0;
            for (int seed = 0; seed < 20; seed++) {
                Random random = new Random(97_000 + seed);
                float[] iq = new float[4 * N * 2];
                for (int n = 0; n < 4 * N; n++) {
                    double phase = 2 * Math.PI * 140 * n / N;
                    iq[2 * n] = (float) (amplitude * Math.cos(phase) + 0.1 * random.nextGaussian());
                    iq[2 * n + 1] = (float) (amplitude * Math.sin(phase) + 0.1 * random.nextGaussian());
                }
                var observations = scanner().accept(new ComplexSampleBlock(iq, 4 * N, 0, 0, N)).observations();
                var tracks = observations.getLast().tracks().tracks();
                if (tracks.stream().anyMatch(t -> t.status() != CandidateTracker.Status.LOST
                        && Math.abs(t.region().centerOffsetHz() - 140) <= 2)) detected++;
                falseTracks += (int) tracks.stream().filter(t -> t.status() != CandidateTracker.Status.LOST
                        && Math.abs(t.region().centerOffsetHz() - 140) > 2).count();
            }
            System.out.printf(Locale.ROOT, "Extended CW sweep amplitude=%.2f complex-input SNR=%.2f dB recall=%d/20 falseTracks=%d%n",
                    amplitude, 10 * Math.log10(amplitude * amplitude / 0.02), detected, falseTracks);
            if (amplitude == 0.4) { assertEquals(20, detected); assertEquals(0, falseTracks); }
        }
    }

    @Test void dcMaskMarksOverlappingCandidateSuspectButKeepsBothCandidates() {
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(30), () -> {
            var masks = List.of(new SignalScannerFactory.FrequencyMask(-8, 8, "DC area"));
            int size = 4096;
            var settings = new SignalScannerFactory.ScannerSettings(size, size, 25, 1, 2, 1, 32, masks);
            try (var session = new StandardScannerFactory().open(size, settings)) {
                float[] iq = new float[3 * size * 2];
                Random noise = new Random(47_000);
                for (int n = 0; n < 3 * size; n++) {
                    double a = 2 * Math.PI * 0 * n / size, b = 2 * Math.PI * 200 * n / size;
                    iq[2 * n] = (float) (Math.cos(a) + Math.cos(b) + 0.02 * noise.nextGaussian());
                    iq[2 * n + 1] = (float) (Math.sin(a) + Math.sin(b) + 0.02 * noise.nextGaussian());
                }
                assertTrue(session.offer(new ComplexSampleBlock(iq, 3 * size, 0, 0, size)));
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
                while ((session.latest() == null || session.load().processedBlocks() == 0)
                        && session.failure() == null && System.nanoTime() < deadline)
                    Thread.sleep(5);
                assertNull(session.failure());
                var snapshot = session.latest();
                assertNotNull(snapshot);
                var candidates = snapshot.candidates();
                var dc = candidates.stream().filter(c -> Math.abs(c.centerOffsetHz()) <= 8).findFirst().orElseThrow();
                var other = candidates.stream().filter(c -> Math.abs(c.centerOffsetHz() - 200) <= 2).findFirst().orElseThrow();
                assertTrue(dc.suspectMasks().contains("DC area"),
                        "masked candidate must carry the mask label: " + dc.suspectMasks());
                assertTrue(other.suspectMasks().isEmpty(), "unmasked candidate must not be suspect: " + other.suspectMasks());
            }
        });
    }
}
