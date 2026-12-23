package eu.dariolucia.jsatdecode.analysis;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks persistence, stable identities, stale/lost transitions and reset. */
class CandidateTrackerTest {
    private static SpectralDetector.Detection detection(double... centers) {
        var regions = java.util.Arrays.stream(centers).mapToObj(center ->
                new SpectralDetector.Region(center, center, 10, 1, 0, 0, false, SpectralDetector.Method.LOCAL_MEDIAN)).toList();
        return new SpectralDetector.Detection(regions, 0, regions.size());
    }

    @Test void tracksPersistenceLossAndReappearance() {
        var tracker = new CandidateTracker(10, 2, 1, 4);
        assertTrue(tracker.update(0, detection(100)).tracks().isEmpty());
        var first = tracker.update(100, detection(102)).tracks().getFirst();
        assertEquals(CandidateTracker.Status.NEW, first.status());
        assertEquals(2, first.observedWindows());
        assertEquals(2, first.detectedWindows());
        var next = tracker.update(200, detection(105)).tracks().getFirst();
        assertEquals(first.id(), next.id());
        assertEquals(CandidateTracker.Status.TRACKED, next.status());
        var stale = tracker.update(300, detection()).tracks().getFirst();
        assertEquals(CandidateTracker.Status.STALE, stale.status());
        assertEquals(0, stale.consecutiveHits());
        assertEquals(4, stale.observedWindows());
        assertEquals(3, stale.detectedWindows());
        var lost = tracker.update(400, detection()).tracks().getFirst();
        assertEquals(CandidateTracker.Status.LOST, lost.status());
        assertEquals(0, lost.consecutiveHits());
        assertEquals(5, lost.observedWindows());
        assertEquals(3, lost.detectedWindows());
        assertEquals(400, lost.lastEvaluatedSample());
        assertTrue(tracker.update(500, detection(100)).tracks().isEmpty());
        assertNotEquals(first.id(), tracker.update(600, detection(100)).tracks().getFirst().id());
        assertThrows(IllegalArgumentException.class, () -> tracker.update(600, detection()));
    }

    @Test void hitCountRestartsAfterAStaleObservation() {
        var tracker = new CandidateTracker(10, 2, 2, 4);
        tracker.update(0, detection(100));
        long id = tracker.update(100, detection(100)).tracks().getFirst().id();
        assertEquals(0, tracker.update(200, detection()).tracks().getFirst().consecutiveHits());
        var recovered = tracker.update(300, detection(100)).tracks().getFirst();
        assertEquals(id, recovered.id());
        assertEquals(1, recovered.consecutiveHits());
        assertEquals(2, tracker.update(400, detection(100)).tracks().getFirst().consecutiveHits());
    }

    @Test void exactMatchIsNotTakenByAnEarlierMoreDistantDetection() {
        var tracker = new CandidateTracker(10, 1, 1, 4);
        var initial = tracker.update(0, detection(100, 110)).tracks();
        long first = initial.get(0).id(), second = initial.get(1).id();
        var next = tracker.update(1, detection(108, 110)).tracks();
        assertEquals(108, next.stream().filter(t -> t.id() == first).findFirst().orElseThrow().region().centerOffsetHz());
        assertEquals(110, next.stream().filter(t -> t.id() == second).findFirst().orElseThrow().region().centerOffsetHz());
    }

    @Test void reassignmentPreservesBothTracksWhenGreedyMatchingWouldLoseOne() {
        var tracker = new CandidateTracker(6, 1, 0, 2);
        var initial = tracker.update(0, detection(0, 10)).tracks();
        long left = initial.get(0).id(), right = initial.get(1).id();
        var result = tracker.update(1, detection(4, -5));
        assertEquals(0, result.rejectedRegions());
        assertEquals(2, result.tracks().size());
        assertEquals(-5, result.tracks().stream().filter(t -> t.id() == left).findFirst().orElseThrow().region().centerOffsetHz());
        assertEquals(4, result.tracks().stream().filter(t -> t.id() == right).findFirst().orElseThrow().region().centerOffsetHz());
        assertTrue(result.tracks().stream().allMatch(t -> t.status() == CandidateTracker.Status.TRACKED));
    }

    @Test void fullCapacityReplacementFitsPublicSnapshot() {
        var tracker = new CandidateTracker(1, 1, 0, 256);
        double[] oldCenters = new double[256], newCenters = new double[256];
        for (int i = 0; i < 256; i++) { oldCenters[i] = i * 10; newCenters[i] = 10000 + i * 10; }
        assertEquals(256, tracker.update(0, detection(oldCenters)).tracks().size());
        var replacement = tracker.update(1, detection(newCenters));
        assertEquals(512, replacement.tracks().size());
        assertEquals(256, replacement.tracks().stream().filter(t -> t.status() == CandidateTracker.Status.LOST).count());
        var candidates = replacement.tracks().stream().map(t -> {
            double f = t.region().centerOffsetHz();
            return new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Candidate(
                    t.id(), t.status().name(), f, f, 10, 1, false, "LOCAL_MEDIAN", t.lastSeenSample(), f - 5, f + 5);
        }).toList();
        var snapshot = new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Snapshot(1, 0, 0, false, 0, 0, candidates);
        assertEquals(512, snapshot.candidates().size());
        var tooMany = new java.util.ArrayList<>(candidates);
        tooMany.add(candidates.getFirst());
        assertThrows(IllegalArgumentException.class, () -> new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Snapshot(1, 0, 0, false, 0, 0, tooMany));
    }

    @Test void denseMaximumConfiguredAssociationRetainsAllTracks() {
        var tracker = new CandidateTracker(1000, 1, 0, 256);
        double[] first = new double[256], second = new double[256];
        for (int i = 0; i < 256; i++) { first[i] = i; second[i] = i + 0.25; }
        tracker.update(0, detection(first));
        long start = System.nanoTime();
        var result = tracker.update(1, detection(second));
        long elapsed = System.nanoTime() - start;
        assertEquals(256, result.tracks().size());
        assertEquals(0, result.rejectedRegions());
        assertTrue(result.tracks().stream().allMatch(t -> t.status() == CandidateTracker.Status.TRACKED));
        System.out.printf(java.util.Locale.ROOT, "Dense 256 x 256 candidate association: %.3f ms%n", elapsed / 1e6);
    }

    @Test void fullyAmbiguousMaximumAssociationIsBoundedAndDeterministic() {
        var tracker = new CandidateTracker(10, 1, 0, 256);
        double[] coincident = new double[256];
        var first = tracker.update(0, detection(coincident)).tracks();
        long start = System.nanoTime();
        var next = tracker.update(1, detection(coincident));
        long elapsed = System.nanoTime() - start;
        assertEquals(256, next.tracks().size());
        assertEquals(first.stream().map(CandidateTracker.Track::id).toList(),
                next.tracks().stream().map(CandidateTracker.Track::id).toList());
        assertTrue(next.tracks().stream().allMatch(t -> t.status() == CandidateTracker.Status.TRACKED));
        System.out.printf(java.util.Locale.ROOT, "Ambiguous 256 x 256 candidate association: %.3f ms%n", elapsed / 1e6);
    }

    @Test void associationCardinalityMatchesExhaustiveReference() {
        var random = new java.util.Random(77519);
        for (int trial = 0; trial < 500; trial++) {
            double[] previous = new double[4], current = new double[4];
            for (int i = 0; i < 4; i++) { previous[i] = random.nextInt(20); current[i] = random.nextInt(20); }
            var tracker = new CandidateTracker(3, 1, 0, 4);
            tracker.update(0, detection(previous));
            long actual = tracker.update(1, detection(current)).tracks().stream()
                    .filter(t -> t.status() == CandidateTracker.Status.TRACKED).count();
            assertEquals(referenceCardinality(previous, current, 0, 0), actual, "trial " + trial);
        }
    }

    private static int referenceCardinality(double[] previous, double[] current, int index, int used) {
        if (index == current.length) return 0;
        int best = referenceCardinality(previous, current, index + 1, used);
        for (int i = 0; i < previous.length; i++) {
            if ((used & (1 << i)) == 0 && Math.abs(previous[i] - current[index]) <= 3)
                best = Math.max(best, 1 + referenceCardinality(previous, current, index + 1, used | (1 << i)));
        }
        return best;
    }

    @Test void boundsCapacityAndResetDoesNotReuseIdentity() {
        var tracker = new CandidateTracker(2, 1, 0, 1);
        var snapshot = tracker.update(0, detection(10, 30));
        assertEquals(1, snapshot.rejectedRegions());
        long id = snapshot.tracks().getFirst().id();
        tracker.reset();
        assertNotEquals(id, tracker.update(0, detection(10)).tracks().getFirst().id());
        assertEquals(List.of(), tracker.update(1, detection()).tracks().stream()
                .filter(t -> t.status() != CandidateTracker.Status.LOST).toList());
    }

    @Test void expiredTrackDoesNotBlockNewSignalInSameObservation() {
        var tracker = new CandidateTracker(2, 1, 0, 1);
        long oldId = tracker.update(0, detection(10)).tracks().getFirst().id();
        var next = tracker.update(1, detection(30));
        assertEquals(0, next.rejectedRegions());
        assertEquals(2, next.tracks().size());
        assertTrue(next.tracks().stream().anyMatch(t -> t.id() == oldId && t.status() == CandidateTracker.Status.LOST));
        assertTrue(next.tracks().stream().anyMatch(t -> t.id() != oldId && t.status() == CandidateTracker.Status.NEW
                && t.region().centerOffsetHz() == 30));
    }

    @Test void replacementDoesNotEvictAStillMatchedTrack() {
        var tracker = new CandidateTracker(2, 1, 0, 1);
        long id = tracker.update(0, detection(10)).tracks().getFirst().id();
        var next = tracker.update(1, detection(30, 10));
        assertEquals(1, next.rejectedRegions());
        assertEquals(1, next.tracks().size());
        assertEquals(id, next.tracks().getFirst().id());
        assertEquals(CandidateTracker.Status.TRACKED, next.tracks().getFirst().status());
    }

    @Test void overlappingNarrowAndCoarseRegionsDoNotExchangeIdentityWhenPowerOrderChanges() {
        var tracker = new CandidateTracker(4, 1, 1, 8);
        var narrow = new SpectralDetector.Region(0, 0, 2, 10, 4, 5, false, SpectralDetector.Method.LOCAL_MEDIAN);
        var broad = new SpectralDetector.Region(0, 0, 64, 5, 0, 63, false, SpectralDetector.Method.GLOBAL_COARSE);
        var first = tracker.update(0, new SpectralDetector.Detection(List.of(narrow, broad), 0, 2));
        long narrowId = first.tracks().stream().filter(t -> t.region().method() == SpectralDetector.Method.LOCAL_MEDIAN).findFirst().orElseThrow().id();
        long broadId = first.tracks().stream().filter(t -> t.region().method() == SpectralDetector.Method.GLOBAL_COARSE).findFirst().orElseThrow().id();
        var second = tracker.update(1, new SpectralDetector.Detection(List.of(broad, narrow), 0, 2));
        assertEquals(narrowId, second.tracks().stream().filter(t -> t.region().method() == SpectralDetector.Method.LOCAL_MEDIAN).findFirst().orElseThrow().id());
        assertEquals(broadId, second.tracks().stream().filter(t -> t.region().method() == SpectralDetector.Method.GLOBAL_COARSE).findFirst().orElseThrow().id());
    }

    @Test void incompatibleWidthsAtTheSameCentreKeepSeparateTracks() {
        var tracker = new CandidateTracker(4, 1, 1, 8);
        var narrow = new SpectralDetector.Region(0, 0, 2, 10, 4, 5, false, SpectralDetector.Method.LOCAL_MEDIAN);
        var broad = new SpectralDetector.Region(0, 0, 32, 5, 0, 31, false, SpectralDetector.Method.LOCAL_MEDIAN);
        var first = tracker.update(0, new SpectralDetector.Detection(List.of(narrow, broad), 0, 2));
        long narrowId = first.tracks().stream().filter(t -> t.region().thresholdWidthHz() == 2).findFirst().orElseThrow().id();
        var second = tracker.update(1, new SpectralDetector.Detection(List.of(broad, narrow), 0, 2));
        assertEquals(narrowId, second.tracks().stream().filter(t -> t.region().thresholdWidthHz() == 2).findFirst().orElseThrow().id());
    }
}
