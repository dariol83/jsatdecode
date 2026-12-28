package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WideSidebandSummaryTest {
    private static SignalFeatureFactory.Measurement m(String id,double value) {
        return new SignalFeatureFactory.Measurement("wide_sideband."+id,value,"",null,"fixture");
    }
    private static SignalFeatureFactory.Snapshot snapshot(String status,List<SignalFeatureFactory.Measurement> measurements) {
        return new SignalFeatureFactory.Snapshot(1,2,321,0,8192,4096,0,63,List.of(
                new SignalFeatureFactory.Result("jsatdecode.rf.spectrum",status,"",measurements,List.of())));
    }
    @Test void presentsExplicitReferenceAndEdge() {
        String text=WideSidebandSummary.format(snapshot("OBSERVED",List.of(m("peak.reference_offset",128),
                m("peak.right.detected",1),m("peak.right.centroid_offset",300),m("peak.right.width_90",180),m("peak.right.edge_truncated",1))));
        assertTrue(text.contains("Strongest peak candidate (+128 Hz)"));
        assertTrue(text.contains("right centroid +300 Hz, 90% width 180 Hz (passband edge)"));
        assertFalse(text.contains("carrier/sidebands"));
    }
    @Test void unavailableDataIsNotReused() {
        assertTrue(WideSidebandSummary.format(null).contains("waiting"));
        assertTrue(WideSidebandSummary.format(snapshot("UNAVAILABLE",List.of())).contains("unavailable"));
        assertTrue(WideSidebandSummary.format(snapshot("OBSERVED",List.of(m("center.reference_offset",0)))).contains("No broad region"));
    }
}
