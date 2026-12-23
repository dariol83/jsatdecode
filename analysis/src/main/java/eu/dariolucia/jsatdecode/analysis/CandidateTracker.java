package eu.dariolucia.jsatdecode.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Thread-confined bounded nearest-frequency tracker. Observations must use the
 * same detector method and widths within a factor of four to match. Reset on
 * retune, rate change or discontinuity; matching does not prove signal identity.
 */
public final class CandidateTracker {
    private final double maxDistanceHz;
    private final int persistence, maxMisses, maxTracks;
    private final List<MutableTrack> tracks = new ArrayList<>();
    private long nextId = 1, previousIndex;
    private boolean observed;

    /**
     * @param maxDistanceHz maximum centre displacement per update in Hz
     * @param persistence consecutive detections required for publication [1,100]
     * @param maxMisses missed updates retained before LOST [0,100]
     * @param maxTracks maximum retained tracks [1,256]
     */
    public CandidateTracker(double maxDistanceHz, int persistence, int maxMisses, int maxTracks) {
        if (!Double.isFinite(maxDistanceHz) || maxDistanceHz <= 0 || persistence < 1 || persistence > 100
                || maxMisses < 0 || maxMisses > 100 || maxTracks < 1 || maxTracks > 256)
            throw new IllegalArgumentException("Invalid tracking parameters");
        this.maxDistanceHz = maxDistanceHz; this.persistence = persistence;
        this.maxMisses = maxMisses; this.maxTracks = maxTracks;
    }

    /**
     * Matches compatible track/observation pairs in ascending frequency
     * distance, breaking ties by track ID and then detector order. A subsequent
     * augmenting-path pass preserves as many existing tracks as possible.
     * Sample indices
     * must increase; reset on epoch changes and known gaps. Unmatched tracks
     * are stale and are emitted once as lost after the configured hold.
     * Tentative tracks are discarded on their first miss. When capacity is
     * exhausted new regions are rejected and counted in the returned snapshot.
     * Existing matches are reserved first; tracks that expire on this update
     * release their slots before unmatched regions are considered.
     * @param sampleIndex first input sample of this observation
     * @param detection detector output, capped by its configured region limit
     * @return immutable published tracks and count of capacity-rejected regions
     */
    public Snapshot update(long sampleIndex, SpectralDetector.Detection detection) {
        Objects.requireNonNull(detection);
        if (sampleIndex < 0 || observed && sampleIndex <= previousIndex)
            throw new IllegalArgumentException("Observation indices must increase");
        for (MutableTrack track : tracks) { track.matched = false; track.qualityFlags.clear(); }
        List<SpectralDetector.Region> regions = detection.regions();
        if (regions.size() > 1024) throw new IllegalArgumentException("Too many detector regions");
        boolean[] assigned = new boolean[regions.size()];
        var owner = new IdentityHashMap<MutableTrack, Integer>();
        // Distinct nearest tracks already constitute a maximum-cardinality
        // assignment. Avoid allocating and sorting a dense graph in that case.
        boolean distinctNearest = regions.size() <= tracks.size();
        for (int index = 0; distinctNearest && index < regions.size(); index++) {
            MutableTrack nearest = null;
            double best = maxDistanceHz;
            for (MutableTrack track : tracks) {
                double distance = distance(track, regions.get(index));
                if (distance <= best && (nearest == null || distance < best || distance == best && track.id < nearest.id)) {
                    nearest = track; best = distance;
                }
            }
            if (nearest == null || owner.containsKey(nearest)) distinctNearest = false;
            else owner.put(nearest, index);
        }
        if (distinctNearest) {
            java.util.Arrays.fill(assigned, true);
        } else {
            owner.clear();
            List<Match> matches = new ArrayList<>();
            for (int index = 0; index < regions.size(); index++) {
                for (MutableTrack track : tracks) {
                    double distance = distance(track, regions.get(index));
                    if (distance <= maxDistanceHz) matches.add(new Match(track, index, distance));
                }
            }
            matches.sort(Comparator.comparingDouble(Match::distance).thenComparingLong(m -> m.track.id)
                    .thenComparingInt(Match::regionIndex));
            for (Match match : matches) {
                MutableTrack track = match.track;
                if (owner.containsKey(track) || assigned[match.regionIndex]) continue;
                owner.put(track, match.regionIndex);
                assigned[match.regionIndex] = true;
            }
            List<List<MutableTrack>> compatible = new ArrayList<>(regions.size());
            for (int i = 0; i < regions.size(); i++) compatible.add(new ArrayList<>());
            for (Match match : matches) compatible.get(match.regionIndex).add(match.track);
            for (int i = 0; i < regions.size(); i++) {
                if (!assigned[i] && augment(i, compatible, owner, new java.util.HashSet<>())) assigned[i] = true;
            }
        }
        // These are ambiguity warnings, not claims that two emitters are related.
        // Evaluate against prior track regions before replacing their measurements.
        List<java.util.Set<String>> newFlags = new ArrayList<>(regions.size());
        for (int i = 0; i < regions.size(); i++) newFlags.add(new java.util.LinkedHashSet<>());
        for (var entry : owner.entrySet()) {
            int regionIndex = entry.getValue();
            for (MutableTrack other : tracks) {
                if (other != entry.getKey() && !owner.containsKey(other)
                        && distance(other, regions.get(regionIndex)) <= maxDistanceHz) {
                    entry.getKey().qualityFlags.add("POSSIBLE_MERGE");
                    other.qualityFlags.add("POSSIBLE_MERGE");
                }
            }
            for (int i = 0; i < regions.size(); i++) {
                if (!assigned[i] && distance(entry.getKey(), regions.get(i)) <= maxDistanceHz) {
                    entry.getKey().qualityFlags.add("POSSIBLE_SPLIT");
                    newFlags.get(i).add("POSSIBLE_SPLIT");
                }
            }
        }
        for (var entry : owner.entrySet()) {
            MutableTrack track = entry.getKey();
            track.region = regions.get(entry.getValue());
            track.hits = track.misses == 0 ? Math.min(100, track.hits + 1) : 1;
            track.misses = 0;
            track.lastSeen = sampleIndex;
            track.matched = true;
        }
        List<Track> result = new ArrayList<>();
        for (var iterator = tracks.iterator(); iterator.hasNext();) {
            MutableTrack track = iterator.next();
            track.observedWindows = Math.incrementExact(track.observedWindows);
            if (track.matched) track.detectedWindows = Math.incrementExact(track.detectedWindows);
            track.lastEvaluated = sampleIndex;
            if (!track.matched) {
                if (!track.published) { iterator.remove(); continue; }
                track.hits = 0;
                track.misses++;
                if (track.misses > maxMisses) {
                    result.add(track.snapshot(Status.LOST));
                    iterator.remove();
                } else result.add(track.snapshot(Status.STALE));
            } else if (track.published) result.add(track.snapshot(Status.TRACKED));
            else if (track.hits >= persistence) {
                track.published = true;
                result.add(track.snapshot(Status.NEW));
            }
        }
        int rejected = 0;
        for (int index = 0; index < regions.size(); index++) {
            if (assigned[index]) continue;
            SpectralDetector.Region region = regions.get(index);
            if (tracks.size() >= maxTracks) { rejected++; continue; }
            MutableTrack track = new MutableTrack(nextId++, region, sampleIndex);
            track.qualityFlags.addAll(newFlags.get(index));
            track.matched = true;
            track.observedWindows = 1;
            track.detectedWindows = 1;
            track.lastEvaluated = sampleIndex;
            tracks.add(track);
            if (persistence == 1) {
                track.published = true;
                result.add(track.snapshot(Status.NEW));
            }
        }
        observed = true;
        previousIndex = sampleIndex;
        return new Snapshot(result, rejected);
    }

    /** Clears all tracks; future IDs remain distinct for this instance. */
    public void reset() { tracks.clear(); observed = false; }

    /** Reports published tracks as stale without recording a missed detection.
     * Use when the complete observation lacks a usable noise reference.
     * Consecutive hits reset, but observation counters and retention timeouts
     * do not advance for an invalid observation.
     */
    public Snapshot unobserved() {
        for (MutableTrack track : tracks) track.hits = 0;
        return new Snapshot(tracks.stream().filter(t -> t.published).map(t -> t.snapshot(Status.STALE)).toList(), 0);
    }

    /** Lifecycle state; LOST is emitted only once. */
    public enum Status { NEW, TRACKED, STALE, LOST }

    /** Immutable observation; sample indices belong to the caller's epoch.
     * Consecutive hits is zero for stale and lost observations and restarts at
     * one when a retained track is detected again.
     */
    public record Track(long id, Status status, SpectralDetector.Region region,
                        long firstSeenSample, long lastSeenSample, int consecutiveHits, int missedUpdates,
                        long lastEvaluatedSample, long observedWindows, long detectedWindows, List<String> qualityFlags) {
        /** Defensively copies ambiguity flags. */
        public Track { qualityFlags = List.copyOf(qualityFlags); }
        /** Creates a track without ambiguity flags. */
        public Track(long id, Status status, SpectralDetector.Region region, long firstSeenSample, long lastSeenSample,
                     int consecutiveHits, int missedUpdates, long lastEvaluatedSample, long observedWindows, long detectedWindows) {
            this(id, status, region, firstSeenSample, lastSeenSample, consecutiveHits, missedUpdates,
                    lastEvaluatedSample, observedWindows, detectedWindows, List.of());
        }
    }

    /** Immutable list of visible tracks and capacity-rejection count. */
    public record Snapshot(List<Track> tracks, int rejectedRegions) {
        /** Defensively copies the track list. */
        public Snapshot { tracks = List.copyOf(tracks); }
    }

    private static final class MutableTrack {
        final long id, firstSeen;
        SpectralDetector.Region region;
        long lastSeen, lastEvaluated, observedWindows, detectedWindows;
        int hits = 1, misses;
        boolean matched, published;
        final java.util.Set<String> qualityFlags = new java.util.LinkedHashSet<>();
        MutableTrack(long id, SpectralDetector.Region region, long sampleIndex) {
            this.id = id; this.region = region; firstSeen = sampleIndex; lastSeen = sampleIndex;
        }
        Track snapshot(Status status) {
            return new Track(id, status, region, firstSeen, lastSeen, hits, misses,
                    lastEvaluated, observedWindows, detectedWindows, List.copyOf(qualityFlags));
        }
    }

    private record Match(MutableTrack track, int regionIndex, double distance) { }

    private static double distance(MutableTrack track, SpectralDetector.Region region) {
        double narrow = Math.min(track.region.thresholdWidthHz(), region.thresholdWidthHz());
        double wide = Math.max(track.region.thresholdWidthHz(), region.thresholdWidthHz());
        if (track.region.method() != region.method() || wide > 4 * narrow) return Double.POSITIVE_INFINITY;
        return Math.abs(track.region.centerOffsetHz() - region.centerOffsetHz());
    }

    private static boolean augment(int region, List<List<MutableTrack>> compatible,
                                   IdentityHashMap<MutableTrack, Integer> owner, java.util.Set<MutableTrack> visited) {
        for (MutableTrack track : compatible.get(region)) {
            if (!visited.add(track)) continue;
            Integer previous = owner.get(track);
            if (previous == null || augment(previous, compatible, owner, visited)) {
                owner.put(track, region);
                return true;
            }
        }
        return false;
    }
}
