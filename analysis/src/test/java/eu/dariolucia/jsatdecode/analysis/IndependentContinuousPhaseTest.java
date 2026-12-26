package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IndependentContinuousPhaseTest {
    @Test void recordHeldOutHighSnrCases() {
        final int n=8192,rate=8192,sps=16;
        for(int epoch=0;epoch<2;epoch++) for(int variant=0;variant<2;variant++) {
            int top1=0,top3=0;
            for(int trial=0;trial<10;trial++) {
                var random=new Random((epoch==0?25000:27000)+variant*100+trial);double[] bits=new double[n/sps+10];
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
                if(!result.hypotheses().isEmpty() && result.hypotheses().getFirst().family().contains("FSK/CPFSK"))top1++;
                if(result.hypotheses().stream().limit(3).anyMatch(h->h.family().contains("FSK/CPFSK")))top3++;
            }
            System.out.println((variant==0?"Independent MSK":"Independent Gaussian-smoothed CPM")+(epoch==0?" original":" follow-up")+" broad-family top1="+top1+"/10 top3="+top3+"/10");
        }
    }
}
