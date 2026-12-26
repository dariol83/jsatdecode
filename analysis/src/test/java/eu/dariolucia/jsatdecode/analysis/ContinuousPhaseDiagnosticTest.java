package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContinuousPhaseDiagnosticTest {
    @Test void recordMskAndGaussianSmoothedCpmHypotheses() {
        final int n=8192,rate=8192,sps=16;
        for(int variant=0;variant<2;variant++) {
            var random=new Random(24001+variant);double[] bits=new double[n/sps+10];
            for(int j=0;j<bits.length;j++)bits[j]=random.nextBoolean()?1:-1;
            float[] iq=new float[n*2];double phase=0;
            for(int i=0;i<n;i++) {
                int time=i+4*sps;double level=bits[time/sps];
                if(variant==1) {
                    double sum=0,weight=0;
                    for(int offset=-2*sps;offset<=2*sps;offset++) {
                        double t=(double)offset/sps,w=Math.exp(-2*Math.PI*Math.PI*.3*.3*t*t/Math.log(2));
                        sum+=w*bits[(time-offset)/sps];weight+=w;
                    }
                    level=sum/weight;
                }
                phase+=2*Math.PI*(73+128*level)/rate;
                iq[2*i]=(float)(Math.cos(phase)+.01*random.nextGaussian());
                iq[2*i+1]=(float)(Math.sin(phase)+.01*random.nextGaussian());
            }
            var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,rate,1,63,0));
            var evidence=List.of(new SpectralFeatureFactory().create().analyse(input),new ModulationFeatureFactory().create().analyse(input),
                    new PowerLineFeatureFactory().create().analyse(input),new QualityFeatureFactory().create().analyse(input));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
            assertTrue(result.hypotheses().stream().limit(3).anyMatch(h->h.family().contains("FSK/CPFSK")),result.toString());
            assertTrue(result.hypotheses().getFirst().family().contains("FSK/CPFSK"),result.toString());
            System.out.println((variant==0?"MSK":"Gaussian-smoothed CPM")+" hypotheses: "+result.hypotheses());
        }
    }
}
