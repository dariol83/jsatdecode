package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PhaseTransitionModulationTest {
    private static SignalFeatureFactory.Input generate(int family,int snr,int seed) {
        int n=8192,fs=8192,symbol=0;float[] iq=new float[n*2];var rng=new Random(seed);double phase=0;
        int order=family==0?2:family==1?4:8;
        for(int i=0;i<n;i++) {
            if(i%16==0)symbol=rng.nextInt(family==3?2:order);
            double p;if(family==3){phase+=2*Math.PI*(symbol==0?-512:512)/fs;p=phase+2*Math.PI*73*i/fs;}
            else p=2*Math.PI*symbol/order+2*Math.PI*73*i/fs;
            iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);
        }
        double sigma=Math.sqrt(1/Math.pow(10,snr/10.0)/2);
        for(int i=0;i<iq.length;i++)iq[i]+=(float)(sigma*rng.nextGaussian());
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        return new SignalFeatureFactory.Input(1,req,new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0));
    }
    private static List<SignalFeatureFactory.Result> evidence(SignalFeatureFactory.Input in) {
        return List.of(new SpectralFeatureFactory().create().analyse(in),new ModulationFeatureFactory().create().analyse(in),
                new PowerLineFeatureFactory().create().analyse(in),new QualityFeatureFactory().create().analyse(in));
    }
    private static String value(SignalFeatureFactory.Result r,String id) {
        return r.measurements().stream().filter(m->m.id().equals(id)).map(m->Double.toString(m.value())).findFirst().orElse("");
    }
    private static String labels(SignalFeatureFactory.Result r) {
        return String.join(" | ",r.hypotheses().stream().map(SignalFeatureFactory.Hypothesis::family).toList());
    }
    @Test void recordsIndependentSyntheticHypotheses() throws Exception {
        String[] family={"BPSK","QPSK","8PSK","2FSK"};int[] snrs={30,12};
        var csv=new StringBuilder("family,snr_db,seed,transition_fraction,moment2,moment4,moment8,ordered_hypotheses\n");
        for(int f=0;f<family.length;f++)for(int s=0;s<snrs.length;s++)for(int j=0;j<5;j++) {
            int seed=87000+1000*f+100*s+j;var observations=evidence(generate(f,snrs[s],seed));var feature=observations.get(1);
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(observations);
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
            csv.append(family[f]).append(',').append(snrs[s]).append(',').append(seed).append(',').append(value(feature,"transition_phase.fraction")).append(',')
                    .append(value(feature,"transition_phase.moment2")).append(',').append(value(feature,"transition_phase.moment4")).append(',')
                    .append(value(feature,"transition_phase.moment8")).append(",\"").append(labels(result).replace("\"","\"\"")).append("\"\n");
        }
        Files.writeString(Path.of("target","phase2-transition-modulation.csv"),csv);
    }
    @Test void noiseOnlyIsNeverValidated() {
        int candidates=0,n=8192;
        for(int seed=92000;seed<92020;seed++) {
            float[] iq=new float[n*2];var rng=new Random(seed);for(int i=0;i<iq.length;i++)iq[i]=(float)rng.nextGaussian();
            var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var in=new SignalFeatureFactory.Input(1,req,new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence(in));
            if(!result.hypotheses().isEmpty())candidates++;
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
        }
        System.out.println("Phase-transition noise-only hypotheses: "+candidates+"/20");
    }
    @Test void transitionMomentsAreInvariantToConstantOffsetAndScale() {
        var original=generate(1,30,87001);var x=original.samples();float[] shifted=new float[x.size()*2];
        for(int i=0;i<x.size();i++) {
            double p=2*Math.PI*765*i/x.sampleRate(),c=Math.cos(p),s=Math.sin(p);
            shifted[2*i]=(float)(3*(x.i(i)*c-x.q(i)*s));shifted[2*i+1]=(float)(3*(x.i(i)*s+x.q(i)*c));
        }
        var moved=new SignalFeatureFactory.Input(1,original.channel(),new SignalScannerFactory.ChannelData(shifted,0,0,0,x.sampleRate(),1,63,0));
        var a=new ModulationFeatureFactory().create().analyse(original);var b=new ModulationFeatureFactory().create().analyse(moved);
        for(String id:List.of("transition_phase.fraction","transition_phase.moment2","transition_phase.moment4","transition_phase.moment8")) {
            double left=Double.parseDouble(value(a,id)),right=Double.parseDouble(value(b,id));
            assertEquals(left,right,1e-5,id);
        }
    }
    @Test void idealCarrierDoesNotInventPhaseTransitions() {
        int n=8192;float[] iq=new float[n*2];for(int i=0;i<n;i++){double p=2*Math.PI*73*i/8192;iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);}
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var in=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0));
        var r=new ModulationFeatureFactory().create().analyse(in);
        assertEquals("0.0",value(r,"transition_phase.count"));
        assertTrue(r.measurements().stream().noneMatch(m->m.id().startsWith("transition_phase.moment")));
    }

}
