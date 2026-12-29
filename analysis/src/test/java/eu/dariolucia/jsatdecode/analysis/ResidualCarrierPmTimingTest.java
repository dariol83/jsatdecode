package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidualCarrierPmTimingTest {
    private static final double FS=8192, RATE=512, SUB=1024, OFFSET=.8;
    private static final Configuration CONFIG=new Configuration(Family.RESIDUAL_CARRIER_PM,FS,RATE,0,0,8.3,1,.5);
    private static final Map<String,Double> PARAMS=Map.of("subcarrier_hz",SUB,"subcarrier_phase_radians",0.);
    private record Fixture(float[] iq,int[] bits,double period) { }
    private Fixture fixture(double period,double subcarrierError,double noise) {
        int n=320000;int[] bits=new int[21000];float[] iq=new float[n*2];var rng=new Random(1451);
        for(int i=0;i<bits.length;i++)bits[i]=rng.nextBoolean()?1:-1;
        for(int n0=0;n0<n;n0++){
            int symbol=Math.max(0,(int)Math.floor((n0-OFFSET)/period));
            double carrier=.35+2*Math.PI*n0/FS,sub=2*Math.PI*(SUB+subcarrierError)*n0/FS+.7;
            double phase=carrier+.8*bits[symbol]*Math.cos(sub);
            iq[2*n0]=(float)(Math.cos(phase)+noise*rng.nextGaussian());iq[2*n0+1]=(float)(Math.sin(phase)+noise*rng.nextGaussian());
        }
        return new Fixture(iq,bits,period);
    }
    @Test void tracksClockDriftAndSubcarrierWithFixedPolarityAmbiguity() {
        for(double period:new double[]{15.984,16.016})for(double subError:new double[]{-.4,.4})for(double noise:new double[]{0,.05}){
            var f=fixture(period,subError,noise);var trial=new ResidualCarrierPmTimingDemodulatorFactory().create(CONFIG,PARAMS);
            int scored=0,errors=0,slips=0,previous=-1;double timingError=0;
            for(int first=0;first<320000;first+=32000){
                var out=trial.accept(new ChannelData(Arrays.copyOfRange(f.iq(),2*first,2*(first+32000)),first,0,1,FS,1,0,0));
                assertEquals("jsatdecode.demod.residual_pm_timing_bpsk",out.providerId());assertTrue(out.explanation().contains("no lock assessment"));
                for(var s:out.symbols()){
                    double position=s.inputSampleIndex()+s.fractionalInputSamples();int symbol=(int)Math.floor((position-OFFSET)/period);
                    if(symbol<3000 || symbol>=f.bits().length)continue;
                    if(previous>=0 && symbol!=previous+1)slips++;previous=symbol;
                    timingError+=Math.abs((position-OFFSET)/period-symbol-.5);
                    if((s.soft0()>=0?1:-1)!=f.bits()[symbol])errors++;scored++;
                }
            }
            int best=Math.min(errors,scored-errors);
            System.out.printf("PM timing period %.3f subcarrier %.1f noise %.2f: %d symbols, %d errors, %d slips, mean timing %.4f symbol%n",period,subError,noise,scored,best,slips,timingError/scored);
            assertTrue(scored>16000);assertEquals(0,slips);assertTrue(best<scored/100,"bit errors "+best);assertTrue(timingError/scored<.2,"timing mean "+timingError/scored);
        }
    }
    @Test void partitionAndGapResetAndServiceDiscovery() {
        var f=fixture(16.016,.4,0);var factory=new ResidualCarrierPmTimingDemodulatorFactory();var one=factory.create(CONFIG,PARAMS);var parts=factory.create(CONFIG,PARAMS);
        float[] input=Arrays.copyOf(f.iq(),120000);var expected=one.accept(new ChannelData(input,0,0,1,FS,1,0,0));var actual=new ArrayList<Symbol>();
        for(int first=0;first<60000;first+=10000)actual.addAll(parts.accept(new ChannelData(Arrays.copyOfRange(input,2*first,2*(first+10000)),first,0,1,FS,1,0,0)).symbols());
        assertEquals(expected.symbols(),actual);
        var block=Arrays.copyOf(input,20000);var gap=parts.accept(new ChannelData(block,65000,0,1,FS,1,0,0));assertTrue(gap.reset());
        assertEquals(factory.create(CONFIG,PARAMS).accept(new ChannelData(block,65000,0,1,FS,1,0,0)).symbols(),gap.symbols());
        assertTrue(ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.class).stream().anyMatch(x->x.type().equals(ResidualCarrierPmTimingDemodulatorFactory.class)));
    }
    @Test void noInputInvalidSamplesAndLargeSourceIndicesAreHandled() {
        var factory=new ResidualCarrierPmTimingDemodulatorFactory();var trial=factory.create(CONFIG,PARAMS);
        var zero=trial.accept(new ChannelData(new float[2048],0,0,1,FS,1,0,0));
        assertEquals("ACQUIRING",zero.status());assertTrue(zero.symbols().isEmpty());
        long first=9_007_199_254_741_000L;float[] input=Arrays.copyOf(fixture(16,.0,0).iq(),4096);
        var output=trial.accept(new ChannelData(input,first,0,2,FS,4,12,0));assertTrue(output.reset());assertFalse(output.symbols().isEmpty());
        assertEquals(first+97,output.symbols().getFirst().inputSampleIndex());assertEquals(.2,output.symbols().getFirst().fractionalInputSamples(),1e-9);
        assertEquals(12,output.filterDelayInputSamples());assertEquals(4,output.inputSamplesPerChannelSample());
        input[0]=Float.NaN;var invalid=trial.accept(new ChannelData(input,first+8192,0,2,FS,4,12,0));assertEquals("INVALID",invalid.status());assertTrue(invalid.symbols().isEmpty());
        var wrongRate=trial.accept(new ChannelData(new float[32],first+16384,0,2,FS*2,4,12,0));assertEquals("UNSUPPORTED",wrongRate.status());
        var nonInteger=new Configuration(Family.RESIDUAL_CARRIER_PM,FS,500,0,0,8,1,.5);
        assertThrows(UnsupportedOperationException.class,()->factory.create(nonInteger,PARAMS));
    }
    @Test void integerSamplesPerSymbolBoundaryProfilesRemainUsable() {
        for(int sps:new int[]{8,64}){
            int count=3000,n=count*sps;double rate=FS/sps,sub=2*rate;int[] bits=new int[count];float[] iq=new float[n*2];var rng=new Random(1452+sps);
            for(int i=0;i<count;i++)bits[i]=rng.nextBoolean()?1:-1;
            for(int k=0;k<n;k++){double p=.2+.8*bits[k/sps]*Math.cos(2*Math.PI*sub*k/FS+.7);iq[2*k]=(float)Math.cos(p);iq[2*k+1]=(float)Math.sin(p);}
            var cfg=new Configuration(Family.RESIDUAL_CARRIER_PM,FS,rate,0,0,(sps-1)/2.0,1,.5);
            var trial=new ResidualCarrierPmTimingDemodulatorFactory().create(cfg,Map.of("subcarrier_hz",sub,"subcarrier_phase_radians",0.));
            int scored=0,errors=0;
            for(int first=0;first<n;first+=32000){int end=Math.min(n,first+32000);
                var out=trial.accept(new ChannelData(Arrays.copyOfRange(iq,2*first,2*end),first,0,1,FS,1,0,0));
                for(var symbol:out.symbols()){int idx=(int)(symbol.inputSampleIndex()/sps);if(idx<512)continue;
                    if((symbol.soft0()>=0?1:-1)!=bits[idx])errors++;scored++;}
            }
            assertTrue(scored>2400);assertEquals(0,Math.min(errors,scored-errors),"sps="+sps);
        }
    }
    @Test void maximumBlockRunsThroughAssistedLiveRunner() throws Exception {
        var f=fixture(16.016,.4,.05);
        var factory=new ResidualCarrierPmTimingDemodulatorFactory();
        try(var session=new StandardAutomaticTrialFactory().createAssisted(7,factory,CONFIG,PARAMS)) {
            assertFalse(session.requiresEvidence());assertTrue(session.assisted());assertEquals(PARAMS,session.providerParameters());
            assertTrue(session.offer(new ChannelData(Arrays.copyOf(f.iq(),131072),4000,0,1,FS,1,0,0)));
            long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(3);String event=null;
            while(event==null && System.nanoTime()<until){event=session.poll();if(event==null)Thread.sleep(2);}
            assertNotNull(event);assertTrue(event.contains("TENTATIVE"),event);
            var observation=session.latestObservation();assertNotNull(observation);int scored=0,errors=0;
            for(var symbol:observation.output().symbols()){
                int idx=(int)Math.floor((symbol.inputSampleIndex()+symbol.fractionalInputSamples()-4000-OFFSET)/f.period());
                if(idx<512)continue;if((symbol.soft0()>=0?1:-1)!=f.bits()[idx])errors++;scored++;
            }
            assertTrue(scored>3500);assertTrue(Math.min(errors,scored-errors)<scored/100);
        }
    }
    @Test void noiseOnlyDoesNotClaimLock() {
        var rng=new Random(1453);float[] noise=new float[65536];
        for(int i=0;i<noise.length;i++)noise[i]=(float)rng.nextGaussian();
        var trial=new ResidualCarrierPmTimingDemodulatorFactory().create(CONFIG,PARAMS);
        var out=trial.accept(new ChannelData(noise,0,0,1,FS,1,0,0));
        assertEquals("TENTATIVE",out.status());assertTrue(out.explanation().contains("no lock assessment"));
    }
}
