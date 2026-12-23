package eu.dariolucia.jsatdecode.analysis;

import java.util.ArrayList;
import java.util.Comparator;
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
     * distance, breaking ties by track ID and then detector order. Sample indices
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
        for (MutableTrack track : tracks) track.matched = false;
        List<SpectralDetector.Region> regions = detection.regions();
        if (regions.size() > 1024) throw new IllegalArgumentException("Too many detector regions");
        List<Match> matches = new ArrayList<>();
        for (int index = 0; index < regions.size(); index++) {
            SpectralDetector.Region region = regions.get(index);
            for (MutableTrack track : tracks) {
                double narrow = Math.min(track.region.thresholdWidthHz(), region.thresholdWidthHz());
                double wide = Math.max(track.region.thresholdWidthHz(), region.thresholdWidthHz());
                if (track.region.method() != region.method() || wide > 4 * narrow) continue;
                double distance = Math.abs(track.region.centerOffsetHz() - region.centerOffsetHz());
                if (distance <= maxDistanceHz) matches.add(new Match(track, index, distance));
            }
        }
        matches.sort(Comparator.comparingDouble(Match::distance).thenComparingLong(m -> m.track.id)
                .thenComparingInt(Match::regionIndex));
        boolean[] assigned = new boolean[regions.size()];
        for (Match match : matches) {
            MutableTrack track = match.track;
            if (track.matched || assigned[match.regionIndex]) continue;
            track.region = regions.get(match.regionIndex);
            track.hits = track.misses == 0 ? Math.min(100, track.hits + 1) : 1;
            track.misses = 0;
            track.lastSeen = sampleIndex;
            track.matched = true;
            assigned[match.regionIndex] = true;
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

    /** Lifecycle state; LOST is emitted only once. */
    public enum Status { NEW, TRACKED, STALE, LOST }

    /** Immutable observation; sample indices belong to the caller's epoch.
     * Consecutive hits is zero for stale and lost observations and restarts at
     * one when a retained track is detected again.
     */
    public record Track(long id, Status status, SpectralDetector.Region region,
                        long firstSeenSample, long lastSeenSample, int consecutiveHits, int missedUpdates,
                        long lastEvaluatedSample, long observedWindows, long detectedWindows) { }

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
        MutableTrack(long id, SpectralDetector.Region region, long sampleIndex) {
            this.id = id; this.region = region; firstSeen = sampleIndex; lastSeen = sampleIndex;
        }
        Track snapshot(Status status) {
            return new Track(id, status, region, firstSeen, lastSeen, hits, misses,
                    lastEvaluated, observedWindows, detectedWindows);
        }
    }

    private record Match(MutableTrack track, int regionIndex, double distance) { }
}
