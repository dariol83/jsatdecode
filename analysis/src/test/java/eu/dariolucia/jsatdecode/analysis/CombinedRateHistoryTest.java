package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CombinedRateHistoryTest {
    private static SignalFeatureFactory.Input input(long channel,long first,long generation,long revision,long time) {
        int n=2048;var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var data=new SignalScannerFactory.ChannelData(new float[2*n],first,time,generation,8192,1,63,0);
        return new SignalFeatureFactory.Input(channel,request,data,new SignalFeatureFactory.RateSearch(100,1500),revision);
    }
    private static SignalFeatureFactory.Result observation(double frequency) {
        var m=new SignalFeatureFactory.Measurement("phase_change_spectrum.candidate.1",frequency,"Hz",1.0,"fixture");
        return new SignalFeatureFactory.Result("jsatdecode.rf.rate","CANDIDATE","",List.of(m),List.of());
    }
    private static SignalFeatureFactory.Result run(SignalFeatureFactory.FusionAnalyser worker,SignalFeatureFactory.Input input,Double frequency) {
        worker.analyse(input);return worker.combine(frequency==null?List.of():List.of(observation(frequency)));
    }
    private static double value(SignalFeatureFactory.Result result,String name) {
        return result.measurements().stream().filter(m->m.id().equals("combined_rate.1."+name)).findFirst().orElseThrow().value();
    }
    @Test void tracksCandidatesAcrossSeparateWindowsIncludingMisses() {
        var w=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();
        var first=run(w,input(1,0,0,1,0),512.0);assertEquals(1,value(first,"repeat_windows"));assertEquals(1,value(first,"observed_windows"));
        var second=run(w,input(1,2048,0,1,1),512.5);assertEquals(2,value(second,"repeat_windows"));assertEquals(2,value(second,"observed_windows"));
        var other=run(w,input(1,4096,0,1,2),768.0);assertEquals(1,value(other,"repeat_windows"));assertEquals(3,value(other,"observed_windows"));
        assertEquals("INCONCLUSIVE",run(w,input(1,6144,0,1,3),null).status());
        var resumed=run(w,input(1,8192,0,1,4),512.0);assertEquals(3,value(resumed,"repeat_windows"));assertEquals(5,value(resumed,"observed_windows"));
    }
    @Test void resetsOnOverlapConfigurationGenerationOrChannelAndBoundsHistory() {
        var w=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();
        for(int i=0;i<12;i++) {
            var r=run(w,input(1,2048L*i,0,1,i),512.0);
            assertEquals(Math.min(i+1,8),value(r,"observed_windows"));assertEquals(Math.min(i+1,8),value(r,"repeat_windows"));
        }
        var overlap=run(w,input(1,2048L*11+1,0,1,12),512.0);assertEquals(1,value(overlap,"observed_windows"));
        var revision=run(w,input(1,2048L*13,0,2,13),512.0);assertEquals(1,value(revision,"observed_windows"));
        var generation=run(w,input(1,2048L*14,1,2,14),512.0);assertEquals(1,value(generation,"observed_windows"));
        var channel=run(w,input(2,2048L*15,1,2,15),512.0);assertEquals(1,value(channel,"observed_windows"));
        w.reset();var reset=run(w,input(2,2048L*16,1,2,16),512.0);assertEquals(1,value(reset,"observed_windows"));
    }
}
