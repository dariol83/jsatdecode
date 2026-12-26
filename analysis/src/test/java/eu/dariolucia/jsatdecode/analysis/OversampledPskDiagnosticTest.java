package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OversampledPskDiagnosticTest {
    @Test void recordHighlyOversampledPsk() {
        final int n=8192,rate=8192;
        for(int epoch=0;epoch<2;epoch++) for(int variant=0;variant<2;variant++) {
            int top1=0,top3=0,phaseFirst=0;
            for(int trial=0;trial<10;trial++) {
                var random=new Random((epoch==0?26000:28000)+variant*100+trial);float[] iq=new float[n*2];int symbol=0;
                for(int i=0;i<n;i++) {
                    if(i%128==0)symbol=random.nextInt(variant==0?2:4);
                    double p=2*Math.PI*symbol/(variant==0?2:4)+2*Math.PI*73*i/rate;
                    iq[2*i]=(float)(Math.cos(p)+.01*random.nextGaussian());iq[2*i+1]=(float)(Math.sin(p)+.01*random.nextGaussian());
                }
                var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
                var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,rate,1,63,0));
                var evidence=List.of(new SpectralFeatureFactory().create().analyse(input),new ModulationFeatureFactory().create().analyse(input),
                        new PowerLineFeatureFactory().create().analyse(input),new QualityFeatureFactory().create().analyse(input));
                var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
                assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
                String expected=variant==0?"BPSK":"QPSK/OQPSK";
                if(!result.hypotheses().isEmpty() && result.hypotheses().getFirst().family().equals(expected))top1++;
                if(result.hypotheses().stream().limit(3).anyMatch(h->h.family().equals(expected)||h.family().equals("PSK family")))top3++;
                if(!result.hypotheses().isEmpty() && result.hypotheses().getFirst().family().contains("FSK/CPFSK"))phaseFirst++;
            }
            System.out.println((variant==0?"Oversampled BPSK":"Oversampled QPSK")+(epoch==0?" original":" follow-up")+" top1="+top1+"/10 top3="+top3+"/10 CPM-first="+phaseFirst+"/10");
        }
    }
}
