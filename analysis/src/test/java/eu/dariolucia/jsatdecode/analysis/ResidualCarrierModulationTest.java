package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidualCarrierModulationTest {
    private static String value(SignalFeatureFactory.Result result,String id) {
        return result.measurements().stream().filter(m->m.id().equals(id)).map(m->Double.toString(m.value())).findFirst().orElse("");
    }
    @Test void recordsResidualCarrierAlternatives() throws Exception {
        int n=8192,fs=8192;int[] snrs={30,12};var csv=new StringBuilder("snr_db,seed,residual_rank,pair_spacing,carrier_to_pair_db,ordered_hypotheses\n");
        for(int s=0;s<snrs.length;s++)for(int repeat=0;repeat<5;repeat++) {
            int seed=106000+100*s+repeat;var rng=new Random(seed);float[] iq=new float[n*2];int bit=1;
            double sigma=Math.sqrt(1/Math.pow(10,snrs[s]/10.0)/2);
            for(int i=0;i<n;i++) {if(i%16==0)bit=rng.nextBoolean()?1:-1;
                double p=2*Math.PI*73*i/fs+.65*bit*Math.sin(2*Math.PI*1024*i/fs);
                iq[2*i]=(float)(Math.cos(p)+sigma*rng.nextGaussian());iq[2*i+1]=(float)(Math.sin(p)+sigma*rng.nextGaussian());}
            var request=new SignalScannerFactory.ChannelRequest(0,3500,1,127,n);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0));
            var spectrum=new SpectralFeatureFactory().create().analyse(input);
            var evidence=List.of(spectrum,new ModulationFeatureFactory().create().analyse(input),
                    new PowerLineFeatureFactory().create().analyse(input),new QualityFeatureFactory().create().analyse(input));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            int rank=0;for(int i=0;i<result.hypotheses().size();i++)if(result.hypotheses().get(i).family().equals("Residual-carrier PCM/PSK/PM"))rank=i+1;
            if(snrs[s]==30)assertTrue(rank>0 && rank<=3,"residual-carrier family missing from top three for seed "+seed);
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
            String labels=String.join(" | ",result.hypotheses().stream().map(SignalFeatureFactory.Hypothesis::family).toList());
            csv.append(snrs[s]).append(',').append(seed).append(',').append(rank).append(',').append(value(spectrum,"symmetric_pair.spacing")).append(',')
                    .append(value(spectrum,"symmetric_pair.center_to_pair_power")).append(",\"").append(labels.replace("\"","\"\"")).append("\"\n");
        }
        Files.writeString(Path.of("target","phase2-residual-carrier-modulation.csv"),csv);
    }
}
