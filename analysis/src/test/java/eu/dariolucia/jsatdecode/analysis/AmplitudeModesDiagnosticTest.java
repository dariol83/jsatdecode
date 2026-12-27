package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Diagnostic declared in PHASE2_SYNTHETIC_CLASS_MATRIX.md. */
class AmplitudeModesDiagnosticTest {
    @Test void recordsTentativeAmplitudeAlternatives() throws Exception {
        int n=8192,fs=8192;String[] families={"OOK","QAM16","CW","noise"};int[] snrs={30,12,3};
        var csv=new StringBuilder("family,snr_db,seed,concentrations,qam_alternative_rank\n");
        for(int family=0;family<families.length;family++)for(int level=0;level<snrs.length;level++)for(int repeat=0;repeat<5;repeat++) {
            int seed=37000+1000*family+100*level+repeat;var random=new Random(seed);float[] iq=new float[n*2];
            double[] real=new double[n],imag=new double[n];double power=0;int symbol=0;
            for(int i=0;i<n;i++) {
                if(i%16==0)symbol=random.nextInt(family==1?16:2);
                double a=1,b=0;
                if(family==0)a=symbol;
                if(family==1){a=(2*(symbol%4)-3)/Math.sqrt(10);b=(2*(symbol/4)-3)/Math.sqrt(10);}
                double p=2*Math.PI*73*i/fs;real[i]=a*Math.cos(p)-b*Math.sin(p);imag[i]=a*Math.sin(p)+b*Math.cos(p);
                power+=real[i]*real[i]+imag[i]*imag[i];
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[level]/10.0)/2);
            for(int i=0;i<n;i++) {
                iq[2*i]=(float)((family==3?0:real[i])+(family==3?1:sigma)*random.nextGaussian());
                iq[2*i+1]=(float)((family==3?0:imag[i])+(family==3?1:sigma)*random.nextGaussian());
            }
            var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0));
            var quality=new QualityFeatureFactory().create().analyse(input);
            var evidence=List.of(quality,new SpectralFeatureFactory().create().analyse(input),
                    new ModulationFeatureFactory().create().analyse(input),new PowerLineFeatureFactory().create().analyse(input));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            var fraction=quality.measurements().stream().filter(m->m.id().equals("envelope.relative_histogram.concentrations")).findFirst().orElseThrow().value();
            int rank=0;for(int i=0;i<result.hypotheses().size();i++)if(result.hypotheses().get(i).family().equals("QAM/ASK or multilevel envelope"))rank=i+1;
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
            if(family==1 && level==0)assertTrue(rank>0,"clean 16-QAM fixture "+seed+" did not produce the alternative");
            csv.append(families[family]).append(',').append(snrs[level]).append(',').append(seed).append(',')
                    .append(String.format(Locale.ROOT,"%.6f",fraction)).append(',').append(rank).append('\n');
        }
        var path=Path.of("target","phase2-amplitude-modes.csv");Files.createDirectories(path.getParent());Files.writeString(path,csv);
        assertEquals(61,csv.toString().lines().count());
    }
}
