package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AmplitudeAmbiguityDiagnosticTest {
    @Test void recordsBpskAlternativesForAmplitudeWaveforms() throws Exception {
        String[] family={"AM","OOK","16QAM"};int[] snrs={30,12};int n=8192,fs=8192;
        var csv=new StringBuilder("family,snr_db,seed,bpsk_rank,ordered_hypotheses\n");
        for(int f=0;f<family.length;f++)for(int s=0;s<snrs.length;s++)for(int repeat=0;repeat<5;repeat++) {
            int seed=118000+1000*f+100*s+repeat;var rng=new Random(seed);float[] iq=new float[n*2];int symbol=0;double power=0;
            for(int i=0;i<n;i++) {
                if(i%16==0)symbol=rng.nextInt(f==2?16:2);
                double x=f==0?1+.8*Math.cos(2*Math.PI*128*i/fs):f==1?symbol:(2*(symbol%4)-3)/Math.sqrt(10);
                double y=f==2?(2*(symbol/4)-3)/Math.sqrt(10):0,p=2*Math.PI*219*i/fs,c=Math.cos(p),q=Math.sin(p);
                iq[2*i]=(float)(x*c-y*q);iq[2*i+1]=(float)(x*q+y*c);power+=x*x+y*y;
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[s]/10.0)/2);
            for(int i=0;i<iq.length;i++)iq[i]+=(float)(sigma*rng.nextGaussian());
            var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var in=new SignalFeatureFactory.Input(1,req,new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0));
            var evidence=List.of(new SpectralFeatureFactory().create().analyse(in),new ModulationFeatureFactory().create().analyse(in),
                    new PowerLineFeatureFactory().create().analyse(in),new QualityFeatureFactory().create().analyse(in));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            int rank=0;for(int i=0;i<result.hypotheses().size();i++)if(result.hypotheses().get(i).family().equals("BPSK"))rank=i+1;
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
            csv.append(family[f]).append(',').append(snrs[s]).append(',').append(seed).append(',').append(rank).append(",\"")
                    .append(String.join(" | ",result.hypotheses().stream().map(SignalFeatureFactory.Hypothesis::family).toList()).replace("\"","\"\""))
                    .append("\"\n");
        }
        Files.writeString(Path.of("target","phase2-amplitude-ambiguity.csv"),csv);
    }
}
