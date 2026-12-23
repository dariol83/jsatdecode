package eu.dariolucia.jsatdecode.api.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Bounded geometric suggestions, not evidence that peaks share a transmitter. */
public final class SpectralSymmetry {
    private SpectralSymmetry() { }

    /** Three separate regions approximately symmetric about the middle region. */
    public record Group(long leftId, long middleId, long rightId, double asymmetryHz) { }
    /** Suggestions and whether the caller's result limit was exceeded. */
    public record Result(List<Group> groups, boolean truncated) {
        public Result { groups = List.copyOf(groups); }
    }

    /**
     * Examines each frequency-ordered candidate and its immediate neighbours.
     * The neighbours must be disjoint, and the difference between their two
     * centre spacings must not exceed the explicit tolerance. This deliberately
     * does not search non-adjacent peaks. Stale and lost candidates are ignored.
     * @param candidates bounded candidate snapshot, at most 512 entries
     * @param toleranceHz nonnegative finite spacing-asymmetry tolerance in Hz
     * @param maxGroups bound in [1,256]
     * @return deterministic geometric suggestions and truncation indicator
     */
    public static Result find(List<SignalScannerFactory.Candidate> candidates, double toleranceHz, int maxGroups) {
        Objects.requireNonNull(candidates);
        if (candidates.size() > 512 || !Double.isFinite(toleranceHz) || toleranceHz < 0 || maxGroups < 1 || maxGroups > 256)
            throw new IllegalArgumentException("Invalid symmetry search parameters");
        var ordered = candidates.stream().filter(c -> !"STALE".equals(c.status()) && !"LOST".equals(c.status()))
                .sorted(Comparator.comparingDouble(SignalScannerFactory.Candidate::centerOffsetHz)
                        .thenComparingLong(SignalScannerFactory.Candidate::id)).toList();
        List<Group> groups = new ArrayList<>();
        for (int i = 1; i + 1 < ordered.size(); i++) {
            var left = ordered.get(i - 1); var middle = ordered.get(i); var right = ordered.get(i + 1);
            if (left.upperOffsetHz() >= middle.lowerOffsetHz() || middle.upperOffsetHz() >= right.lowerOffsetHz()) continue;
            double asymmetry = Math.abs((middle.centerOffsetHz() - left.centerOffsetHz())
                    - (right.centerOffsetHz() - middle.centerOffsetHz()));
            if (asymmetry <= toleranceHz) {
                if (groups.size() == maxGroups) return new Result(groups, true);
                groups.add(new Group(left.id(), middle.id(), right.id(), asymmetry));
            }
        }
        return new Result(groups, false);
    }
}
