package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NoiseValiditySummaryTest {
    private static SignalFeatureFactory.Measurement m(String id,double value){return new SignalFeatureFactory.Measurement(id,value,"",null,"fixture");}
    private static SignalFeatureFactory.Snapshot snapshot(String status,SignalFeatureFactory.Measurement... m){
        return new SignalFeatureFactory.Snapshot(1,2,321,0,8192,4096,0,63,List.of(new SignalFeatureFactory.Result("jsatdecode.rf.spectrum",status,"",List.of(m),List.of())));
    }
    @Test void presentsSuspectAndOverlapWithoutAssertionOfInterference() {
        String s=NoiseValiditySummary.format(snapshot("OBSERVED",m("quality.noise.assessed",1),m("quality.noise.uneven",1),m("quality.interference.possible_impulse",1),m("quality.interference.strong_lines",2),m("snr.if_flat_gaussian",5)));
        assertTrue(s.contains("suspect"));assertTrue(s.contains("Possible impulse or burst"));assertTrue(s.contains("possible overlap or modulation"));
    }
    @Test void positiveSnrAndLowContrastAreNotDescribedAsMissing() {
        String s=NoiseValiditySummary.format(snapshot("OBSERVED",m("quality.noise.assessed",1),m("quality.snr.suspect",1),m("quality.snr.excess_resolved",0),m("snr.if_flat_gaussian",-15)));
        assertTrue(s.contains("Low excess contrast"));assertTrue(s.contains("(suspect)"));assertFalse(s.contains("No positive"));
    }
    @Test void noStaleOrFalseValidity() {
        assertTrue(NoiseValiditySummary.format(null).contains("waiting"));
        assertTrue(NoiseValiditySummary.format(snapshot("UNAVAILABLE")).contains("unavailable"));
        assertTrue(NoiseValiditySummary.format(snapshot("INCONCLUSIVE")).contains("insufficient"));
        assertTrue(NoiseValiditySummary.format(snapshot("OBSERVED",m("quality.noise.assessed",1))).contains("remain unverified"));
    }
}
