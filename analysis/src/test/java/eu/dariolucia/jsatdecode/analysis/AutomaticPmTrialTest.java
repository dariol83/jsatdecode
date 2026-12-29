package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AutomaticPmTrialTest {
    private static SignalFeatureFactory.Measurement m(String id,double value){return new SignalFeatureFactory.Measurement(id,value,"Hz",1.,"synthetic");}
    private SignalFeatureFactory.Snapshot evidence(boolean edge,double asymmetry,double rate){
        var spectrum=List.of(m("wide_sideband.peak.reference_offset",0),m("wide_sideband.peak.pair.mean_offset",1024),
                m("wide_sideband.block_width",16),m("wide_sideband.peak.pair.offset_asymmetry",asymmetry),
                m("wide_sideband.peak.pair.carrier_to_sidebands",4),m("wide_sideband.peak.left.edge_truncated",edge?1:0),m("wide_sideband.peak.right.edge_truncated",0),m("peak.offset",0));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.spectrum","OBSERVED","synthetic",spectrum,List.of());
        var fusion=new SignalFeatureFactory.Result("fusion","CANDIDATE","synthetic",List.of(m("combined_rate.1.frequency",rate)),
                List.of(new SignalFeatureFactory.Hypothesis("Residual-carrier PCM/PSK/PM","ALTERNATIVE","fixture")));
        return new SignalFeatureFactory.Snapshot(1,1,0,0,8192,8192,0,0,List.of(result,fusion));
    }
    @Test void constructsAndExecutesParameterizedPmTrial() throws Exception {
        var provider=new ResidualCarrierPmTimingDemodulatorFactory();var snapshot=evidence(false,2,511.7);
        var plans=DemodulationTrialPlanner.plan(snapshot,List.of(provider));assertEquals(1,plans.size());
        assertEquals(512,plans.getFirst().configuration().symbolRate());assertEquals(1024.0,plans.getFirst().parameters().get("subcarrier_hz").doubleValue());
        int count=4096,sps=16;int[] bits=new int[count];float[] iq=new float[count*sps*2];var rng=new Random(1228);
        for(int i=0;i<count;i++)bits[i]=rng.nextBoolean()?1:-1;
        for(int n=0;n<count*sps;n++){double phase=.3+2*Math.PI*n/8192+.8*bits[n/sps]*Math.cos(2*Math.PI*1024.4*n/8192+.7);iq[2*n]=(float)Math.cos(phase);iq[2*n+1]=(float)Math.sin(phase);}
        try(var session=new StandardAutomaticTrialFactory().create(1,List.of(provider))){
            session.update(snapshot);assertTrue(session.offer(new ChannelData(iq,0,0,1,8192,1,0,0)));
            String event=null;long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(event==null && System.nanoTime()<until){event=session.poll();if(event==null)Thread.sleep(2);}
            assertNotNull(event);assertTrue(event.contains("TENTATIVE"),event);var obs=session.latestObservation();assertNotNull(obs);
            assertEquals(plans.getFirst().parameters(),session.providerParameters());int errors=0,scored=0;
            for(var symbol:obs.output().symbols()){int index=(int)(symbol.inputSampleIndex()/sps);if(index<512)continue;
                if((symbol.soft0()>=0?1:-1)!=bits[index])errors++;scored++;}
            assertTrue(scored>3500);assertTrue(Math.min(errors,scored-errors)<scored/100,"errors="+errors);
        }
    }
    @Test void constructsPlanFromMeasuredPmSidebands() {
        int n=8192,fs=8192;float[] iq=new float[n*2];var random=new Random(7741);int bit=1;
        for(int i=0;i<n;i++) {
            if(i%32==0)bit=random.nextBoolean()?1:-1;
            double phase=2*Math.PI*128*i/fs+.6*bit*Math.cos(2*Math.PI*1024*i/fs);
            iq[2*i]=(float)(Math.cos(phase)+.001*random.nextGaussian());
            iq[2*i+1]=(float)(Math.sin(phase)+.001*random.nextGaussian());
        }
        var request=new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelRequest(0,3500,1,127,n);
        var input=new SignalFeatureFactory.Input(1,request,new ChannelData(iq,0,0,0,fs,1,63,0));
        var spectrum=new SpectralFeatureFactory().create().analyse(input);
        var modulation=new ModulationFeatureFactory().create().analyse(input);
        var hypothesis=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(List.of(spectrum,modulation));
        var rate=new SignalFeatureFactory.Result("fixture.rate","OBSERVED","known fixture rate",List.of(m("combined_rate.1.frequency",256)),List.of());
        var snapshot=new SignalFeatureFactory.Snapshot(1,0,0,0,fs,n,0,0,List.of(spectrum,hypothesis,rate));
        var plans=DemodulationTrialPlanner.plan(snapshot,List.of(new ResidualCarrierPmTimingDemodulatorFactory()));
        assertFalse(plans.isEmpty(),"Actual spectral and hypothesis providers should supply usable PM priors: "+hypothesis);
        assertEquals(1024,plans.getFirst().parameters().get("subcarrier_hz"),80);
        assertEquals(128,plans.getFirst().configuration().carrierOffsetHz(),2);
    }
    @Test void refusesUnreliableOrMissingPmPriors(){
        List<eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory> providers=List.of(new ResidualCarrierPmTimingDemodulatorFactory());
        assertTrue(DemodulationTrialPlanner.plan(evidence(true,0,512),providers).isEmpty());
        assertTrue(DemodulationTrialPlanner.plan(evidence(false,600,512),providers).isEmpty());
        assertTrue(DemodulationTrialPlanner.plan(evidence(false,0,470),providers).isEmpty());
    }
}
