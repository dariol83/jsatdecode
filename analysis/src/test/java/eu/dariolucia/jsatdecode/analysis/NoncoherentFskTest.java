package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NoncoherentFskTest {
    @Test void binaryFskMskAndGaussianContinuousPhase() {
        run(Family.FSK2,false,179.2);run(Family.MSK,false,128);run(Family.FSK2,true,179.2);run(Family.GMSK,true,128);
    }
    @Test void rejectsNonMskDeviationForMskFamily() {
        var cfg=new Configuration(Family.GMSK,8192,512,0,0,0,1,.5);
        assertThrows(UnsupportedOperationException.class,()->new NoncoherentFskDemodulatorFactory().create(cfg,Map.of("deviation_hz",200.0)));
    }
    @Test void constructsFskTrialFromFrequencyPercentiles() {
        int fs=8192,n=8192;float[] iq=new float[n*2];var random=new Random(1733);int bit=1;double phase=0;
        for(int i=0;i<n;i++) {
            if(i%16==0)bit=random.nextBoolean()?1:-1;
            phase+=2*Math.PI*(20+128*bit)/fs;iq[2*i]=(float)Math.cos(phase);iq[2*i+1]=(float)Math.sin(phase);
        }
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var data=new ChannelData(iq,0,0,1,fs,1,0,0);
        var quality=new QualityFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,request,data));
        var hint=new SignalFeatureFactory.Result("fixture.hypothesis","CANDIDATE","known fixture",List.of(
                new SignalFeatureFactory.Measurement("combined_rate.1.frequency",512,"Hz",null,"fixture")),
                List.of(new SignalFeatureFactory.Hypothesis("2-FSK / 2-level FM","ALTERNATIVE","fixture")));
        var snapshot=new SignalFeatureFactory.Snapshot(1,1,0,0,fs,n,0,0,List.of(quality,hint));
        var plans=DemodulationTrialPlanner.plan(snapshot,List.of(new NoncoherentFskDemodulatorFactory()));
        assertEquals(1,plans.size());assertEquals(20,plans.getFirst().configuration().carrierOffsetHz(),1);
        assertEquals(128,plans.getFirst().parameters().get("deviation_hz"),1);
    }
    private void run(Family family,boolean gaussian,double deviation) {
        int count=11000,sps=16,fs=8192,total=count*sps;int[] bits=new int[count];var random=new Random(1228);
        for(int i=0;i<count;i++)bits[i]=random.nextBoolean()?1:-1;
        double[] kernel=new double[4*sps+1];double norm=0;
        for(int k=-2*sps;k<=2*sps;k++){double x=k/(.40*sps);kernel[k+2*sps]=Math.exp(-.5*x*x);norm+=kernel[k+2*sps];}
        float[] iq=new float[2*total];double phase=.3;
        for(int n=0;n<total;n++) {
            double v=0;
            if(gaussian)for(int k=-2*sps;k<=2*sps;k++) {
                int p=Math.max(0,Math.min(total-1,n-k));v+=kernel[k+2*sps]*bits[p/sps]/norm;
            } else v=bits[n/sps];
            phase+=2*Math.PI*(deviation*v+.2)/fs;iq[2*n]=(float)Math.cos(phase);iq[2*n+1]=(float)Math.sin(phase);
        }
        var cfg=new Configuration(family,fs,fs/(double)sps,0,0,0,1,.5);var out=new ArrayList<Symbol>();
        try(var trial=new NoncoherentFskDemodulatorFactory().create(cfg,Map.of("deviation_hz",deviation))) {
            for(int start=0;start<total;start+=4096) {
                int len=Math.min(4096,total-start);var data=new ChannelData(java.util.Arrays.copyOfRange(iq,start*2,(start+len)*2),start,Math.round(start*1e9/fs),1,fs,1,0,0);
                var result=trial.accept(data);assertNotEquals("INVALID",result.status());out.addAll(result.symbols());
            }
        }
        int wrong=0,scored=0;
        for(var symbol:out) { int index=(int)(symbol.inputSampleIndex()/sps);if(index<200 || index>=count-1)continue;
            if((symbol.soft0()>=0?-1:1)!=bits[index])wrong++;scored++; }
        assertTrue(scored>=10000,"scored "+scored);assertEquals(0,wrong, family+" gaussian="+gaussian);
    }
}
