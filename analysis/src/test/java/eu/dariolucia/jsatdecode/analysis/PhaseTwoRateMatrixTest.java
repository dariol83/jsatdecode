package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Fixed initial rate fixtures, preregistered in qualification/signal-analysis. */
class PhaseTwoRateMatrixTest {
    private static final int N=8192, FS=8192;
    @Test void rectangularBpskAndOokFundamentalsAppearInObservedTopThree() {
        int[] rates={256,512,1024};
        for(int family=0;family<2;family++)for(int k=0;k<rates.length;k++) {
            int rate=rates[k], sps=FS/rate, symbol=1; float[] samples=new float[N*2];
            var random=new Random(40100L+100*family+k);
            for(int i=0;i<N;i++) {
                if(i%sps==0)symbol=random.nextBoolean()?1:(family==0?-1:0);
                double phase=2*Math.PI*73*i/FS;
                samples[2*i]=(float)(symbol*Math.cos(phase)+.01*random.nextGaussian());
                samples[2*i+1]=(float)(symbol*Math.sin(phase)+.01*random.nextGaussian());
            }
            var direct=analyse(samples);float[] assembled=new float[samples.length];
            for(int i=0;i<N;i+=73)System.arraycopy(samples,2*i,assembled,2*i,2*Math.min(73,N-i));
            var chunked=analyse(assembled);
            assertEquals(direct,chunked,"Numerical result changed with chunk assembly");
            String prefix=family==0?"phase_change_spectrum.candidate.":"envelope_change_spectrum.candidate.";
            assertTrue(direct.measurements().stream().filter(m->m.id().matches(prefix.replace(".","\\.")+"[123]"))
                    .anyMatch(m->Math.abs(m.value()-rate)<=Math.max(1,rate*.01)),
                    "Missing fundamental "+rate+" for "+(family==0?"BPSK":"OOK")+": "+direct);
        }
    }
    @Test void unmodulatedCarrierDoesNotGenerateARate() {
        float[] samples=new float[N*2];
        for(int i=0;i<N;i++){double p=2*Math.PI*73*i/FS;samples[2*i]=(float)Math.cos(p);samples[2*i+1]=(float)Math.sin(p);}
        var result=analyse(samples);
        assertTrue(result.measurements().stream().noneMatch(m->m.id().contains("candidate")),result.toString());
    }
    private static SignalFeatureFactory.Result analyse(float[] samples) {
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,N);
        var data=new SignalScannerFactory.ChannelData(samples,0,0,0,FS,1,63,0);
        return new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,request,data,
                new SignalFeatureFactory.RateSearch(100,1500),0));
    }
}
