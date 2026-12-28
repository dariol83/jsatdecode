package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidualCarrierPmDemodulatorFactoryTest {
    private static final double FS=8192, RATE=512, SUB=1024, SUB_PHASE=.6;
    private static final Map<String,Double> PARAMS=Map.of("subcarrier_hz",SUB,"subcarrier_phase_radians",SUB_PHASE);
    private static final Configuration CONFIG=new Configuration(Family.RESIDUAL_CARRIER_PM,FS,RATE,0,0,7.5,1,.5);
    private record Fixture(float[] iq,int[] bits) { }
    private Fixture fixture(double cfo,double noise) {
        int count=12000,sps=16;int[] bits=new int[count];float[] iq=new float[count*sps*2];var random=new Random(831);
        for(int i=0;i<count;i++)bits[i]=random.nextBoolean()?1:-1;
        for(int n=0;n<count*sps;n++){
            double carrier=.4+2*Math.PI*cfo*n/FS,sub=2*Math.PI*SUB*n/FS+SUB_PHASE;
            double phase=carrier+.8*bits[n/sps]*Math.cos(sub);
            iq[2*n]=(float)(Math.cos(phase)+noise*random.nextGaussian());iq[2*n+1]=(float)(Math.sin(phase)+noise*random.nextGaussian());
        }
        return new Fixture(iq,bits);
    }
    @Test void carrierAndRealBpskSubcarrierRecoverKnownSyntheticBits() {
        for(double cfo:new double[]{-1,1})for(double noise:new double[]{0,.05}){
            var f=fixture(cfo,noise);var trial=new ResidualCarrierPmDemodulatorFactory().create(CONFIG,PARAMS);
            int scored=0,errors=0,previous=-1,slips=0;
            for(int first=0;first<192000;first+=32000){
                var out=trial.accept(new ChannelData(Arrays.copyOfRange(f.iq(),2*first,2*(first+32000)),first,0,1,FS,1,0,0));
                assertEquals("jsatdecode.demod.residual_pm_bpsk",out.providerId());assertTrue(out.explanation().contains("no subcarrier/timing or lock acquisition"));
                for(var s:out.symbols()){
                    int symbol=(int)(s.inputSampleIndex()/16);if(symbol<1000)continue;
                    if(previous>=0 && symbol!=previous+1)slips++;previous=symbol;
                    if((s.soft0()>=0?1:-1)!=f.bits()[symbol])errors++;scored++;
                }
            }
            System.out.printf("Residual PM CFO %.1f Hz noise sigma %.2f: %d symbols, %d bit errors, %d slips%n",cfo,noise,scored,errors,slips);
            assertTrue(scored>=10990);assertEquals(0,errors);assertEquals(0,slips);
        }
    }
    @Test void streamPartitionsMatchAndGapAndInvalidSamplesReset() {
        var f=fixture(1,0);var factory=new ResidualCarrierPmDemodulatorFactory();var whole=factory.create(CONFIG,PARAMS);var parts=factory.create(CONFIG,PARAMS);
        var input=Arrays.copyOf(f.iq(),120000);var expected=whole.accept(new ChannelData(input,0,0,1,FS,1,0,0));var actual=new ArrayList<Symbol>();
        for(int first=0;first<60000;first+=10000){var block=Arrays.copyOfRange(input,2*first,2*(first+10000));actual.addAll(parts.accept(new ChannelData(block,first,0,1,FS,1,0,0)).symbols());}
        assertEquals(expected.symbols(),actual);
        float[] block=Arrays.copyOf(input,20000);var gap=parts.accept(new ChannelData(block,65000,0,1,FS,1,0,0));assertTrue(gap.reset());
        assertEquals(factory.create(CONFIG,PARAMS).accept(new ChannelData(block,65000,0,1,FS,1,0,0)).symbols(),gap.symbols());
        block[0]=Float.NaN;var invalid=parts.accept(new ChannelData(block,75000,0,1,FS,1,0,0));assertEquals("INVALID",invalid.status());assertTrue(invalid.symbols().isEmpty());
    }
    @Test void parametersAreExplicitAndServiceIsAvailable() {
        var factory=new ResidualCarrierPmDemodulatorFactory();assertEquals(2,factory.parameters(Family.RESIDUAL_CARRIER_PM).size());
        assertThrows(UnsupportedOperationException.class,()->factory.create(CONFIG));
        assertThrows(IllegalArgumentException.class,()->factory.create(CONFIG,Map.of("subcarrier_hz",SUB)));
        assertThrows(UnsupportedOperationException.class,()->factory.create(CONFIG,Map.of("subcarrier_hz",4000.,"subcarrier_phase_radians",0.)));
        assertTrue(ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.class).stream().anyMatch(x->x.type().equals(ResidualCarrierPmDemodulatorFactory.class)));
    }
    @Test void preservesLargeSourceIndicesAndDoesNotEmitBitsForZeroInput() {
        var factory=new ResidualCarrierPmDemodulatorFactory();var trial=factory.create(CONFIG,PARAMS);
        var empty=trial.accept(new ChannelData(new float[2048],0,0,1,FS,1,0,0));
        assertEquals("ACQUIRING",empty.status());assertTrue(empty.symbols().isEmpty());
        var signal=Arrays.copyOf(fixture(0,0).iq(),2048);long first=9_007_199_254_741_000L;
        var out=trial.accept(new ChannelData(signal,first,0,2,FS,4,12,0));
        assertTrue(out.reset());assertFalse(out.symbols().isEmpty());
        assertEquals(first+30,out.symbols().getFirst().inputSampleIndex());assertEquals(0,out.symbols().getFirst().fractionalInputSamples());
        assertEquals(12,out.filterDelayInputSamples());assertEquals(4,out.inputSamplesPerChannelSample());
    }
}
