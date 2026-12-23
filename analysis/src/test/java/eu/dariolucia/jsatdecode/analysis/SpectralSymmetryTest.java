package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.analysis.SpectralSymmetry;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpectralSymmetryTest {
    private static SignalScannerFactory.Candidate candidate(long id, double f, String status) {
        return new SignalScannerFactory.Candidate(id, status, f, f, 2, 1, false,
                "LOCAL_MEDIAN", 0, f - 1, f + 1);
    }
    @Test void findsAdjacentSymmetryWithoutClaimingIdentity() {
        var result = SpectralSymmetry.find(List.of(candidate(3, 10.2, "NEW"), candidate(1, -10, "NEW"),
                candidate(2, 0, "TRACKED"), candidate(4, 20, "STALE")), 0.3, 8);
        assertEquals(1, result.groups().size());
        var group = result.groups().getFirst();
        assertEquals(1, group.leftId()); assertEquals(2, group.middleId()); assertEquals(3, group.rightId());
        assertEquals(0.2, group.asymmetryHz(), 1e-9);
        assertTrue(SpectralSymmetry.find(List.of(candidate(1, -10, "NEW"), candidate(2, 0, "NEW"),
                candidate(3, 10.2, "NEW")), 0.1, 8).groups().isEmpty());
        assertTrue(SpectralSymmetry.find(List.of(candidate(1, -2, "NEW"), candidate(2, 0, "NEW"),
                candidate(3, 2, "NEW")), 1, 8).groups().isEmpty());
    }
    @Test void limitsResultsAndValidatesConfiguration() {
        var candidates = new ArrayList<SignalScannerFactory.Candidate>();
        for (int i = 0; i < 10; i++) candidates.add(candidate(i + 1, i * 10, "TRACKED"));
        var result = SpectralSymmetry.find(candidates, 0, 2);
        assertEquals(2, result.groups().size()); assertTrue(result.truncated());
        assertThrows(IllegalArgumentException.class, () -> SpectralSymmetry.find(candidates, -1, 2));
        assertThrows(IllegalArgumentException.class, () -> SpectralSymmetry.find(candidates, 1, 0));
    }
}
