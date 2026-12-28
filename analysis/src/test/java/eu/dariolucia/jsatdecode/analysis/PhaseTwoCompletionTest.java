package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PhaseTwoCompletionTest {
    private static SignalFeatureFactory.Input input(long index,long generation,long revision,int kind) {
        int n=8192,rate=8192;float[] iq=new float[n*2];var rng=new Random(991);
        for(int i=0;i<n;i++) {
            double a=kind==1 && i>=3200 && i<3456?.1:kind==2 && (i<2048 || i>=4096)?0:1;
            double p=2*Math.PI*320*i/rate;
            iq[2*i]=(float)(a*Math.cos(p)+.02*rng.nextGaussian());iq[2*i+1]=(float)(a*Math.sin(p)+.02*rng.nextGaussian());
            if(kind==3){iq[2*i]=(float)(.1*rng.nextGaussian());iq[2*i+1]=(float)(.1*rng.nextGaussian());}
        }
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        return new SignalFeatureFactory.Input(1,req,new SignalScannerFactory.ChannelData(iq,index,index*1000,generation,rate,1,63,0),SignalFeatureFactory.RateSearch.automatic(),revision);
    }
    private static double v(SignalFeatureFactory.Result r,String id){return r.measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow().value();}
    private static SignalFeatureFactory.Measurement m(String id,double x){return new SignalFeatureFactory.Measurement(id,x,"",null,"fixture");}
    private static List<SignalFeatureFactory.Result> evidence(boolean cw,boolean suspect) {
        return List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",List.of(m("envelope.coefficient_of_variation",cw?.01:.5),m("phase_increment.coherence",cw?.99999:.7),m("peak.to_median",35),m("quality.noise.assessed",1),m("quality.snr.suspect",suspect?1:0)),List.of()));
    }
    @Test void activityDetectsSteadyFadeAndBurstWithoutCallingNoiseSteady() {
        var a=new ActivityFeatureFactory().create();var steady=a.analyse(input(0,0,0,0));
        assertEquals(1,v(steady,"activity.possible_continuous"));assertEquals(0,v(steady,"activity.possible_fades"));
        var faded=a.analyse(input(8192,0,0,1));assertEquals(1,v(faded,"activity.possible_fades"));
        assertEquals(3200.0/8192,v(faded,"activity.first_fade_start"),64.0/8192);
        var burst=a.analyse(input(16384,0,0,2));assertEquals(0,v(burst,"activity.possible_fades"));assertTrue(v(burst,"activity.sampled_fraction")>.1);
        var noise=a.analyse(input(24576,0,0,3));assertEquals(0,v(noise,"activity.possible_continuous"));
    }
    @Test void qualityAndLeadingFamilyHistoryAreBoundedAndReset() {
        var c=(SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create();
        c.analyse(input(0,0,0,0));var first=c.combine(evidence(true,true));
        assertEquals(1,v(first,"modulation.quality.suspect"));assertEquals(1,v(first,"modulation.repeatability.matches"));
        c.analyse(input(8192,0,0,0));var same=c.combine(evidence(true,false));assertEquals(2,v(same,"modulation.repeatability.matches"));
        c.analyse(input(16384,0,0,0));var different=c.combine(evidence(false,false));assertEquals(3,v(different,"modulation.repeatability.windows"));assertEquals(2,v(different,"modulation.repeatability.conflicts"));
        c.analyse(input(20000,0,0,0));var overlap=c.combine(evidence(true,false));assertTrue(overlap.measurements().stream().noneMatch(x->x.id().equals("modulation.repeatability.windows")));
        c.analyse(input(24576,1,0,0));var reset=c.combine(evidence(true,false));assertEquals(1,v(reset,"modulation.repeatability.windows"));
        c.analyse(input(32768,1,1,0));var reconfig=c.combine(evidence(true,false));assertEquals(1,v(reconfig,"modulation.repeatability.windows"));
        c.analyse(input(40960,1,1,0));var inconclusive=c.combine(List.of());assertEquals(2,v(inconclusive,"modulation.repeatability.windows"));
        c.analyse(input(49152,1,1,0));var afterEmpty=c.combine(evidence(true,false));assertEquals(3,v(afterEmpty,"modulation.repeatability.windows"));assertEquals(2,v(afterEmpty,"modulation.repeatability.matches"));
        c.analyse(input(131072,1,1,0));var sampledGap=c.combine(evidence(true,false));assertEquals(4,v(sampledGap,"modulation.repeatability.windows"));

    }
}
