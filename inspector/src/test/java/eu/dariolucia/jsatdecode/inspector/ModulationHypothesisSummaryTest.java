package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModulationHypothesisSummaryTest {
    private static SignalFeatureFactory.Snapshot snapshot(SignalFeatureFactory.Result... results) {
        return new SignalFeatureFactory.Snapshot(1,2,321,0,8192,4096,0,63,List.of(results));
    }
    @Test void showsRankedCurrentWindowAndReason() {
        var hypotheses=List.of(new SignalFeatureFactory.Hypothesis("BPSK","CANDIDATE","phase evidence"),
                new SignalFeatureFactory.Hypothesis("QPSK","ALTERNATIVE","possible alternative"));
        var combined=new SignalFeatureFactory.Result("jsatdecode.rf.hypotheses","CANDIDATE","",List.of(),hypotheses);
        String text=ModulationHypothesisSummary.format(snapshot(combined));
        assertTrue(text.contains("sample 321"));assertTrue(text.indexOf("1. BPSK")<text.indexOf("2. QPSK"));
        assertTrue(text.contains("phase evidence"));
    }
    @Test void fallsBackAndDoesNotReuseUnavailableData() {
        var hypothesis=new SignalFeatureFactory.Hypothesis("PSK family","CANDIDATE","phase evidence");
        var unavailable=new SignalFeatureFactory.Result("jsatdecode.rf.hypotheses","UNAVAILABLE","",List.of(),List.of());
        var fallback=new SignalFeatureFactory.Result("jsatdecode.rf.modulation","CANDIDATE","",List.of(),List.of(hypothesis));
        assertTrue(ModulationHypothesisSummary.format(snapshot(unavailable,fallback)).contains("combined ranking unavailable"));
        assertTrue(ModulationHypothesisSummary.format(snapshot(unavailable)).contains("no candidate"));
        assertTrue(ModulationHypothesisSummary.format(null).contains("waiting"));
    }
    @Test void presentsQualityAndRecurrence() {
        var ms=List.of(new SignalFeatureFactory.Measurement("modulation.quality.assessed",1,"flag",null,"fixture"),
                new SignalFeatureFactory.Measurement("modulation.quality.suspect",1,"flag",null,"fixture"),
                new SignalFeatureFactory.Measurement("modulation.repeatability.windows",3,"count",null,"fixture"),
                new SignalFeatureFactory.Measurement("modulation.repeatability.matches",2,"count",null,"fixture"),
                new SignalFeatureFactory.Measurement("modulation.repeatability.conflicts",1,"count",null,"fixture"));
        var r=new SignalFeatureFactory.Result("jsatdecode.rf.hypotheses","CANDIDATE","",ms,List.of(new SignalFeatureFactory.Hypothesis("CW","CANDIDATE","fixture")));
        var text=ModulationHypothesisSummary.format(snapshot(r));assertTrue(text.contains("Data-quality cautions"));assertTrue(text.contains("2 of 3"));assertTrue(text.contains("1 conflicting"));
    }

}
