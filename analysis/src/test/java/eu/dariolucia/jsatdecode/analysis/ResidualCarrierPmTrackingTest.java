package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidualCarrierPmTrackingTest {
    private static final double FS=8192, RATE=512, SUB=1024;
    private static final Configuration CONFIG=new Configuration(Family.RESIDUAL_CARRIER_PM,FS,RATE,0,0,7.5,1,.5);
    private static final Map<String,Double> PARAMS=Map.of("subcarrier_hz",SUB,"subcarrier_phase_radians",0.);
    private record Fixture(float[] iq,int[] bits) { }
    private Fixture fixture(double subError,double initialPhase,double noise){
        int count=16000,sps=16;int[] bits=new int[count];float[] iq=new float[count*sps*2];var rng=new Random(934);
        for(int i=0;i<count;i++)bits[i]=rng.nextBoolean()?1:-1;
        for(int n=0;n<count*sps;n++){
            double carrier=.4+2*Math.PI*n/FS,sub=2*Math.PI*(SUB+subError)*n/FS+initialPhase;
            double phase=carrier+.8*bits[n/sps]*Math.cos(sub);
            iq[2*n]=(float)(Math.cos(phase)+noise*rng.nextGaussian());iq[2*n+1]=(float)(Math.sin(phase)+noise*rng.nextGaussian());
        }
        return new Fixture(iq,bits);
    }
    @Test void tracksSubcarrierPhaseAndFrequencyWithPhaseAmbiguity() {
        for(double frequencyError:new double[]{-.6,.6})for(double initialPhase:new double[]{.8,2.4})for(double noise:new double[]{0,.05}){
            var f=fixture(frequencyError,initialPhase,noise);var trial=new ResidualCarrierPmTrackingDemodulatorFactory().create(CONFIG,PARAMS);
            int scored=0,errors=0,previous=-1,slips=0;
            for(int first=0;first<256000;first+=32000){
                var out=trial.accept(new ChannelData(Arrays.copyOfRange(f.iq(),2*first,2*(first+32000)),first,0,1,FS,1,0,0));
                assertEquals("jsatdecode.demod.residual_pm_tracking_bpsk",out.providerId());assertTrue(out.explanation().contains("no lock assessment"));
                for(var s:out.symbols()){
                    int symbol=(int)(s.inputSampleIndex()/16);if(symbol<2000)continue;
                    if(previous>=0 && symbol!=previous+1)slips++;previous=symbol;
                    if((s.soft0()>=0?1:-1)!=f.bits()[symbol])errors++;scored++;
                }
            }
            int ambiguous=Math.min(errors,scored-errors);
            System.out.printf("PM subcarrier offset %.1f Hz initial %.1f noise %.2f: %d scored, %d errors after polarity, %d slips%n",frequencyError,initialPhase,noise,scored,ambiguous,slips);
            assertTrue(scored>=13990);assertEquals(0,slips);assertTrue(ambiguous<scored/100,"errors "+ambiguous);
        }
    }
    @Test void partitionsAndGapResetRemainDeterministic() {
        var f=fixture(.4,.8,0);var factory=new ResidualCarrierPmTrackingDemodulatorFactory();var one=factory.create(CONFIG,PARAMS);var parts=factory.create(CONFIG,PARAMS);
        float[] input=Arrays.copyOf(f.iq(),120000);var expected=one.accept(new ChannelData(input,0,0,1,FS,1,0,0));var actual=new ArrayList<Symbol>();
        for(int first=0;first<60000;first+=10000)actual.addAll(parts.accept(new ChannelData(Arrays.copyOfRange(input,2*first,2*(first+10000)),first,0,1,FS,1,0,0)).symbols());
        assertEquals(expected.symbols(),actual);
        var block=Arrays.copyOf(input,20000);var gap=parts.accept(new ChannelData(block,65000,0,1,FS,1,0,0));assertTrue(gap.reset());
        assertEquals(factory.create(CONFIG,PARAMS).accept(new ChannelData(block,65000,0,1,FS,1,0,0)).symbols(),gap.symbols());
    }
}
