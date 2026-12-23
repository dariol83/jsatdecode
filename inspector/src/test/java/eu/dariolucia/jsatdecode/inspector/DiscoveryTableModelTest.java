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
        assertEquals(Double.class, model.getColumnClass(7));
        assertEquals(0.75, model.getValueAt(0, 7));
        assertEquals("intermittent detections", model.getValueAt(0, 8));
        model.setCandidates(List.of(second, first));
        assertEquals(1, model.rowForId(7));
        assertEquals(3, model.idAt(0));
        assertNull(model.getValueAt(0, 7));
    }

    @Test void marksOverlappingCandidatesWithoutLinkingTouchingOrLostRegions() {
        var model = new DiscoveryTableModel();
        var wide = new SignalScannerFactory.Candidate(1, "TRACKED", 0, 0, 20, 1, false, "GLOBAL_COARSE", 0, -10, 10);
        var narrow = new SignalScannerFactory.Candidate(2, "NEW", 4, 4, 2, 1, false, "LOCAL_MEDIAN", 0, 3, 5);
        var touching = new SignalScannerFactory.Candidate(3, "NEW", 11, 11, 2, 1, false, "LOCAL_MEDIAN", 0, 10, 12);
        var lost = new SignalScannerFactory.Candidate(4, "LOST", 0, 0, 2, 1, false, "LOCAL_MEDIAN", 0, -1, 1);
        model.setCandidates(List.of(wide, narrow, touching, lost));
        assertEquals("GLOBAL_COARSE overlap: 2 possible parent/child: 1/2", model.getValueAt(0, 5));
        assertEquals("LOCAL_MEDIAN overlap: 1 possible parent/child: 1/2", model.getValueAt(1, 5));
        assertEquals("LOCAL_MEDIAN", model.getValueAt(2, 5));
        assertEquals("LOCAL_MEDIAN", model.getValueAt(3, 5));
    }

    @Test void boundsOverlapLabelsForDenseSpectra() {
        var rows = new java.util.ArrayList<SignalScannerFactory.Candidate>();
        for (int id = 1; id <= 7; id++) rows.add(new SignalScannerFactory.Candidate(id, "TRACKED", 0, 0, 2, 1, false,
                "LOCAL_MEDIAN", 0, -1, 1));
        var model = new DiscoveryTableModel();
        model.setCandidates(rows);
        assertEquals("LOCAL_MEDIAN overlap: 2, 3, 4, 5 (+2 more)", model.getValueAt(0, 5));
    }

    @Test void parentLinksAreGeometricBoundedAndExcludeStaleCandidates() {
        var parent = new SignalScannerFactory.Candidate(1, "TRACKED", 0, 0, 20, 1, false, "GLOBAL_COARSE", 0, -10, 10);
        var first = new SignalScannerFactory.Candidate(2, "NEW", -2, -2, 2, 1, false, "LOCAL_MEDIAN", 0, -3, -1);
        var second = new SignalScannerFactory.Candidate(3, "TRACKED", 2, 2, 2, 1, false, "LOCAL_MEDIAN", 0, 1, 3);
        var stale = new SignalScannerFactory.Candidate(4, "STALE", 0, 0, 2, 1, false, "LOCAL_MEDIAN", 0, -1, 1);
        var outside = new SignalScannerFactory.Candidate(5, "NEW", 20, 20, 2, 1, false, "LOCAL_MEDIAN", 0, 19, 21);
        var candidates = List.of(second, stale, parent, outside, first);
        var limited = eu.dariolucia.jsatdecode.api.analysis.CandidateRelations.parents(candidates, 1);
        assertTrue(limited.truncated());
        assertEquals(List.of(new eu.dariolucia.jsatdecode.api.analysis.CandidateRelations.ParentLink(1, 2)), limited.links());
        var complete = eu.dariolucia.jsatdecode.api.analysis.CandidateRelations.parents(candidates, 8);
        assertFalse(complete.truncated());
        assertEquals(2, complete.links().size());
    }

    @Test void activityDescriptionsReflectOnlyObservedWindows() {
        var single = new SignalScannerFactory.TrackEvidence(0, 0, 1, 1);
        var continuous = new SignalScannerFactory.TrackEvidence(0, 10, 4, 4);
        var intermittent = new SignalScannerFactory.TrackEvidence(0, 10, 4, 3);
        assertEquals(SignalScannerFactory.SampledActivity.INSUFFICIENT, single.sampledActivity());
        assertEquals(SignalScannerFactory.SampledActivity.DETECTED_EVERY_WINDOW, continuous.sampledActivity());
        assertEquals(SignalScannerFactory.SampledActivity.INTERMITTENT, intermittent.sampledActivity());
    }

    @Test void displaysDistinctLocalReferenceMeasurements() {
        var model = new DiscoveryTableModel();
        model.setCandidates(List.of(new SignalScannerFactory.Candidate(1, "NEW", 0, 0, 2, 1, false,
                "LOCAL_MEDIAN", 0, -1, 1, List.of(), null, 31.0, 24.0, List.of("POSSIBLE_MERGE"))));
        assertEquals(Double.class, model.getColumnClass(9));
        assertEquals(31.0, model.getValueAt(0, 9));
        assertEquals(24.0, model.getValueAt(0, 10));
        assertEquals("LOCAL_MEDIAN POSSIBLE_MERGE", model.getValueAt(0, 5));
        assertNull(model.getValueAt(0, 11));
        model.setGaussianNoiseAssumed(true);
        double expected = 10 * Math.log10(Math.log(2) * (1 + Math.pow(10, 2.4)) - 1);
        assertEquals(expected, (Double) model.getValueAt(0, 11), 1e-10);
        model.setGaussianNoiseAssumed(false);
        assertNull(model.getValueAt(0, 11));
    }

    @Test void displaysSymmetryAsTentativeGeometry() {
        var model = new DiscoveryTableModel();
        model.setCandidates(List.of(
                new SignalScannerFactory.Candidate(1, "TRACKED", -10, -10, 2, 1, false, "LOCAL_MEDIAN", 0, -11, -9),
                new SignalScannerFactory.Candidate(2, "TRACKED", 0, 0, 2, 1, false, "LOCAL_MEDIAN", 0, -1, 1),
                new SignalScannerFactory.Candidate(3, "TRACKED", 10, 10, 2, 1, false, "LOCAL_MEDIAN", 0, 9, 11)));
        assertEquals("LOCAL_MEDIAN possible symmetry: 1/2/3", model.getValueAt(1, 5));
    }
}
