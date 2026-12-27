package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RateHypothesisSummaryTest {
    private static SignalFeatureFactory.Measurement m(String id,double value,String unit) {
        return new SignalFeatureFactory.Measurement(id,value,unit,1.0,"fixture");
    }
    private static SignalFeatureFactory.Result candidate(String provider,String prefix) {
        var values=new ArrayList<SignalFeatureFactory.Measurement>();
        values.add(m(prefix+".1.frequency",512,"Hz"));values.add(m(prefix+".1.feature_count",2,"count"));
        values.add(m(prefix+".1.method_count",2,"count"));values.add(m(prefix+".1.repeat_windows",3,"count"));
        values.add(m(prefix+".1.observed_windows",4,"count"));values.add(m(prefix+".1.half_interpretation",256,"Hz"));
        values.add(m(prefix+".1.double_interpretation",1024,"Hz"));values.add(m(prefix+".1.conditional_cyclic_support",1,"flag"));
        values.add(m(prefix+".2.frequency",1024,"Hz"));values.add(m(prefix+".2.near_nyquist",1,"flag"));
        return new SignalFeatureFactory.Result(provider,"CANDIDATE","",values,List.of());
    }
    private static SignalFeatureFactory.Snapshot snap(long channel,long generation,long sample,long revision,SignalFeatureFactory.Result... results) {
        return new SignalFeatureFactory.Snapshot(channel,generation,sample,0,8192,4096,0,63,
                SignalFeatureFactory.RateSearch.automatic(),revision,List.of(results));
    }
    @Test void presentsRankedCandidatesAndInterpretations() {
        var summary=new RateHypothesisSummary();
        String text=summary.update(snap(1,2,100,3,candidate("jsatdecode.rf.frequency_transition_rate","combined_rate")));
        assertTrue(text.contains("sample 100"));assertTrue(text.indexOf("1. 512.00 Hz")<text.indexOf("2. 1024.0 Hz"));
        assertTrue(text.contains("256.00 Hz (half)"));assertTrue(text.contains("1024.0 Hz (double)"));
        assertTrue(text.contains("seen in 3/4 windows"));assertTrue(text.contains("conditional cyclic support"));assertTrue(text.contains("low samples/period"));
    }
    @Test void scheduledSkipHoldsOriginalSampleOnlyUntilInvalidated() {
        var summary=new RateHypothesisSummary();
        var measured=candidate("jsatdecode.rf.frequency_transition_rate","combined_rate");
        var skipped=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","SKIPPED","",List.of(),List.of());
        var unavailable=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","UNAVAILABLE","",List.of(),List.of());
        summary.update(snap(1,2,100,3,measured));
        assertTrue(summary.update(snap(1,2,200,3,skipped)).contains("sample 100, held"));
        assertTrue(summary.update(snap(1,2,150,3,skipped)).contains("no candidate"));
        summary.update(snap(1,2,100,3,measured));
        assertTrue(summary.update(snap(1,3,200,3,skipped)).contains("no candidate"));
        summary.update(snap(1,2,100,3,measured));
        assertTrue(summary.update(snap(1,2,200,4,skipped)).contains("no candidate"));
        summary.update(snap(1,2,100,3,measured));
        assertTrue(summary.update(snap(1,2,200,3,unavailable)).contains("no candidate"));
        summary.update(snap(1,2,100,3,measured));summary.update(null);
        assertTrue(summary.update(snap(1,2,200,3,skipped)).contains("no candidate"));
    }
    @Test void fallsBackToAvailableSpectralCandidates() {
        var summary=new RateHypothesisSummary();
        var unavailable=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","UNAVAILABLE","",List.of(),List.of());
        String text=summary.update(snap(1,2,100,3,unavailable,candidate("jsatdecode.rf.rate","rate_group")));
        assertTrue(text.contains("combined ranking unavailable"));assertTrue(text.contains("1. 512.00 Hz"));
    }
}
