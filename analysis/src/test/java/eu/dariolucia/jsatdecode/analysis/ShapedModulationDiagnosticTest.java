package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShapedModulationDiagnosticTest {
    private static double rrc(double t,double beta) {
        if(Math.abs(t)<1e-10)return 1+beta*(4/Math.PI-1);
        if(Math.abs(Math.abs(t)-1/(4*beta))<1e-10)
            return beta/Math.sqrt(2)*((1+2/Math.PI)*Math.sin(Math.PI/(4*beta))+(1-2/Math.PI)*Math.cos(Math.PI/(4*beta)));
        return (Math.sin(Math.PI*t*(1-beta))+4*beta*t*Math.cos(Math.PI*t*(1+beta)))/(Math.PI*t*(1-16*beta*beta*t*t));
    }
    @Test void recordsShapedPskAlternatives() throws Exception { runSweep(95000,129,"phase2-shaped-modulation.csv"); }
    @Test void independentShapedPskFollowUp() throws Exception { runSweep(101000,211,"phase2-shaped-modulation-independent.csv"); }
    @Test void shapedPskSecondPowerFollowUp() throws Exception { runSweep(111000,219,"phase2-shaped-modulation-second-power.csv"); }
    private static void runSweep(int seedBase,double carrier,String output) throws Exception {
        String[] family={"BPSK","QPSK","OQPSK","8PSK"};int[] snrs={30,12};int n=8192,fs=8192,sps=16;
        var csv=new StringBuilder("family,snr_db,seed,psk_top3,cv,p2_fraction,p4_fraction,p8_fraction,p8_peak,ordered_hypotheses\n");
        for(int f=0;f<family.length;f++)for(int s=0;s<snrs.length;s++)for(int repeat=0;repeat<3;repeat++) {
            int seed=seedBase+1000*f+100*s+repeat;var rng=new Random(seed);double[] a=new double[n/sps+20],b=new double[a.length];
            for(int j=0;j<a.length;j++) {
                if(f==3){double p=2*Math.PI*rng.nextInt(8)/8;a[j]=Math.cos(p);b[j]=Math.sin(p);}
                else {a[j]=rng.nextBoolean()?1:-1;b[j]=f==0?0:(rng.nextBoolean()?1:-1);}
            }
            double[] re=new double[n],im=new double[n];double power=0;
            for(int i=0;i<n;i++) {double t=(double)i/sps+8;
                for(int k=-5;k<=5;k++){int j=(int)Math.floor(t)+k;if(j<0||j>=a.length)continue;
                    double ar=t-j,br=t-j-(f==2?.5:0);if(Math.abs(ar)<=4)re[i]+=a[j]*rrc(ar,.35);if(Math.abs(br)<=4)im[i]+=b[j]*rrc(br,.35);}
                power+=re[i]*re[i]+im[i]*im[i];
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[s]/10.0)/2);float[] iq=new float[n*2];
            for(int i=0;i<n;i++){double p=2*Math.PI*carrier*i/fs,c=Math.cos(p),q=Math.sin(p);
                iq[2*i]=(float)(re[i]*c-im[i]*q+sigma*rng.nextGaussian());iq[2*i+1]=(float)(re[i]*q+im[i]*c+sigma*rng.nextGaussian());}
            var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var in=new SignalFeatureFactory.Input(1,req,new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0));
            var evidence=List.of(new SpectralFeatureFactory().create().analyse(in),new ModulationFeatureFactory().create().analyse(in),
                    new PowerLineFeatureFactory().create().analyse(in),new QualityFeatureFactory().create().analyse(in));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            var names=result.hypotheses().stream().map(SignalFeatureFactory.Hypothesis::family).toList();
            boolean match=names.stream().limit(3).anyMatch(name->name.equals("BPSK") || name.equals("QPSK/OQPSK") || name.equals("8PSK") || name.equals("PSK family") || name.equals("PSK or continuous-phase modulation"));
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
            String cv=value(evidence,"envelope.coefficient_of_variation"),p2=value(evidence,"power2.peak_fraction"),p4=value(evidence,"power4.peak_fraction"),fraction=value(evidence,"power8.peak_fraction"),peak=value(evidence,"power8.peak_to_median");
            csv.append(family[f]).append(',').append(snrs[s]).append(',').append(seed).append(',').append(match).append(',').append(cv).append(',').append(p2).append(',').append(p4).append(',').append(fraction).append(',').append(peak).append(",\"")
                    .append(String.join(" | ",names).replace("\"","\"\"")).append("\"\n");
        }
        Files.writeString(Path.of("target",output),csv);
    }
    private static String value(List<SignalFeatureFactory.Result> evidence,String id) {
        return evidence.stream().flatMap(r->r.measurements().stream()).filter(m->m.id().equals(id)).map(m->Double.toString(m.value())).findFirst().orElse("");
    }

}
