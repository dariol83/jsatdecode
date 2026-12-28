package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ChannelEvidenceRegionsTest {
    private static SignalFeatureFactory.Measurement m(String id,double x){return new SignalFeatureFactory.Measurement(id,x,"Hz",null,"fixture");}
    private static SignalFeatureFactory.Snapshot snap(String status,List<SignalFeatureFactory.Measurement> ms){return new SignalFeatureFactory.Snapshot(1,2,321,0,8192,8192,0,63,List.of(new SignalFeatureFactory.Result("jsatdecode.rf.spectrum",status,"",ms,List.of())));}
    @Test void positionsRegionsRelativeToPeakAndClearsUnavailable() {
        var ms=List.of(m("peak.offset",128),m("wide_sideband.peak.reference_offset",128),m("wide_sideband.peak.pair.carrier_to_sidebands",10),
                m("wide_sideband.peak.left.inner_offset",-200),m("wide_sideband.peak.left.outer_offset",-400),m("wide_sideband.peak.left.centroid_offset",-300),m("wide_sideband.peak.left.edge_truncated",1));
        var regions=ChannelEvidenceRegions.of(snap("OBSERVED",ms));assertEquals(2,regions.size());
        assertEquals(-272,regions.get(1).lowerOffsetHz());assertEquals(-72,regions.get(1).upperOffsetHz());assertEquals(-172,regions.get(1).centerOffsetHz());assertTrue(regions.get(1).suspect());
        assertTrue(ChannelEvidenceRegions.of(snap("UNAVAILABLE",ms)).isEmpty());assertTrue(ChannelEvidenceRegions.of(null).isEmpty());
    }
}
