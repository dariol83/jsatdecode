package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks numeric sorting types and identity lookup for scanner table updates. */
class DiscoveryTableModelTest {
    @Test void exposesNumericValuesAndStableIds() {
        var model = new DiscoveryTableModel();
        var first = new SignalScannerFactory.Candidate(7, "NEW", -10, -10, 5, 0.5, false, "LOCAL_MEDIAN", 0, -12.5, -7.5);
        var second = new SignalScannerFactory.Candidate(3, "TRACKED", 12, 12, 6, 1, true, "GLOBAL_COARSE", 10, 9, 15);
        model.setCandidates(List.of(first, second));
        assertEquals(Double.class, model.getColumnClass(1));
        assertEquals(-10.0, model.getValueAt(0, 1));
        assertEquals("edge GLOBAL_COARSE", model.getValueAt(1, 5));
        var suspect = new SignalScannerFactory.Candidate(4, "NEW", 0, 0, 2, 1, false,
                "LOCAL_MEDIAN", 5, -1, 1, List.of("DC"), new SignalScannerFactory.TrackEvidence(0, 10, 4, 3));
        model.setCandidates(List.of(suspect));
        assertEquals("LOCAL_MEDIAN suspect: DC", model.getValueAt(0, 5));
        assertEquals("3 / 4", model.getValueAt(0, 6));
        model.setCandidates(List.of(second, first));
        assertEquals(1, model.rowForId(7));
        assertEquals(3, model.idAt(0));
    }
}
