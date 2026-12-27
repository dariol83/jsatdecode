package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Measurement;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RateCandidateReconcilerTest {
    private static Measurement measurement(String id,double value,double resolution) {
        return new Measurement(id,value,"Hz",resolution,"observed");
    }
    private static double value(ArrayList<Measurement> list,String id) {
        return list.stream().filter(m->m.id().equals(id)).findFirst().orElseThrow().value();
    }
    @Test void groupsMeasuredPeaksRanksSupportAndReportsObservedHarmonic() {
        var list=new ArrayList<Measurement>();
        list.add(measurement("envelope_spectrum.candidate.1",800,2));
        list.add(measurement("phase_change_spectrum.candidate.2",400,2));
        list.add(measurement("phase_change_autocorrelation.candidate.1",401,3));
        list.add(measurement("envelope_change_spectrum.candidate.3",400,2));
        list.add(measurement("cyclic.delay_product.candidate.1.frequency",400,1));
        RateCandidateReconciler.append(list);
        assertEquals(401,value(list,"rate_group.1.frequency"));
        assertEquals(2,value(list,"rate_group.1.feature_count"));
        assertEquals(2,value(list,"rate_group.1.method_count"));
        assertEquals(1,value(list,"rate_group.1.observed_half_double_groups"));
        assertEquals(800,value(list,"rate_group.2.frequency"));
    }
    @Test void emptyAndInterpretationsDoNotBecomeObservedCandidates() {
        var list=new ArrayList<Measurement>();
        list.add(measurement("phase_change_spectrum.candidate.1.half_interpretation",256,1));
        RateCandidateReconciler.append(list);
        assertEquals(1,list.size());
    }
    @Test void respectsBoundAndLeavesSpaceForHistory() {
        var list=new ArrayList<Measurement>();
        for(int i=0;i<183;i++)list.add(measurement("other."+i,1,1));
        list.add(measurement("phase_change_spectrum.candidate.1",512,1));
        list.add(measurement("phase_change_spectrum.candidate.2",1024,1));
        RateCandidateReconciler.append(list);
        assertEquals(185,list.size());
    }
    @Test void combinedRankingRetainsHighestRankedConditionalCyclicAlternative() {
        var list=new ArrayList<Measurement>();
        list.add(measurement("envelope_spectrum.candidate.1",200,1));
        list.add(measurement("phase_change_spectrum.candidate.1",300,1));
        list.add(measurement("frequency_transition_spectrum.candidate.1",400,1));
        list.add(measurement("conjugate_cyclic_spectrum.candidate.2",700,1));
        list.add(measurement("conjugate_cyclic_spectrum.candidate.1",800,1));
        RateCandidateReconciler.append(list,"combined_rate",1000,true);
        assertEquals(800,value(list,"combined_rate.3.frequency"));
        assertEquals(1,value(list,"combined_rate.3.conditional_cyclic_support"));
    }

}
