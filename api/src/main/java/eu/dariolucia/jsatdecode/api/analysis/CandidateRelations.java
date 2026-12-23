package eu.dariolucia.jsatdecode.api.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Geometry-only relationships between coarse regions and contained local peaks. */
public final class CandidateRelations {
    private CandidateRelations() { }
    /** Candidate IDs; this link does not assert a common emitter. */
    public record ParentLink(long parentId, long childId) { }
    /** Bounded list of possible links, with explicit truncation. */
    public record Result(List<ParentLink> links, boolean truncated) {
        public Result { links = List.copyOf(links); }
    }
    /** Links current local candidates centred within coarse candidates. */
    public static Result parents(List<SignalScannerFactory.Candidate> candidates, int limit) {
        Objects.requireNonNull(candidates);
        if (candidates.size() > 512 || limit < 1 || limit > 1024) throw new IllegalArgumentException("Invalid relation bounds");
        var ordered = candidates.stream().filter(c -> !"LOST".equals(c.status()) && !"STALE".equals(c.status()))
                .sorted(java.util.Comparator.comparingLong(SignalScannerFactory.Candidate::id)).toList();
        List<ParentLink> links = new ArrayList<>();
        for (var parent : ordered) {
            if (!"GLOBAL_COARSE".equals(parent.method())) continue;
            for (var child : ordered) {
                if (!"LOCAL_MEDIAN".equals(child.method()) || child.id() == parent.id()
                        || child.centerOffsetHz() < parent.lowerOffsetHz() || child.centerOffsetHz() > parent.upperOffsetHz()) continue;
                if (links.size() == limit) return new Result(links, true);
                links.add(new ParentLink(parent.id(), child.id()));
            }
        }
        return new Result(links, false);
    }
}
