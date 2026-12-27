package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CombinedRateFamilyDiagnosticTest {
    @Test void recordFamilyRateResults() throws Exception {
        String[] families={"BPSK","QPSK","OQPSK","8PSK","OOK","16QAM"};int[] rates={256,512,1024},snrs={30,12};
        int n=8192,fs=8192;var csv=new StringBuilder("family,rate_hz,snr_db,seed,combined_rate_top3,combined_observed_or_derived_top3\n");
        for(int family=0;family<families.length;family++)for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++) {
            int rate=rates[ri],sps=fs/rate,seed=61000+1000*family+100*ri+si;var random=new Random(seed);
            int[] a=new int[n/sps+1],b=new int[a.length];for(int j=0;j<a.length;j++){a[j]=random.nextInt(8);b[j]=random.nextInt(8);}
            float[] iq=new float[n*2];double power=0;
            for(int i=0;i<n;i++) {
                int sym=i/sps,delay=Math.max(0,i-sps/2)/sps;double x=0,y=0;
                switch(family) {
                    case 0 -> x=(a[sym]&1)==0?1:-1;
                    case 1 -> {x=(a[sym]&1)==0?1:-1;y=(a[sym]&2)==0?1:-1;}
                    case 2 -> {x=(a[sym]&1)==0?1:-1;y=(b[delay]&1)==0?1:-1;}
                    case 3 -> {double p=2*Math.PI*a[sym]/8;x=Math.cos(p);y=Math.sin(p);}
                    case 4 -> x=(a[sym]&1)==0?1:0;
                    case 5 -> {x=2*(a[sym]&3)-3;y=2*(b[sym]&3)-3;}
                    default -> throw new IllegalStateException();
                }
                double p=2*Math.PI*73*i/fs,c=Math.cos(p),s=Math.sin(p);iq[2*i]=(float)(x*c-y*s);iq[2*i+1]=(float)(x*s+y*c);power+=x*x+y*y;
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[si]/10.0)/2);
            for(int i=0;i<iq.length;i++)iq[i]+=(float)(sigma*random.nextGaussian());
            var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0),new SignalFeatureFactory.RateSearch(100,1500),0);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();
            var combined=worker.combine(List.of(new RateFeatureFactory().create().analyse(input),worker.analyse(input),new ConjugateCyclicRateFactory().create().analyse(input)));
            boolean match=combined.measurements().stream().anyMatch(m->m.id().matches("combined_rate\\.[123]\\.frequency") && Math.abs(m.value()-rate)<=Math.max(1,rate*.01));
            boolean interpreted=match || combined.measurements().stream().anyMatch(m->m.id().matches("combined_rate\\.[123]\\.(half|double)_interpretation") && Math.abs(m.value()-rate)<=Math.max(1,rate*.01));
            assertNotEquals("VALIDATED",combined.status());
            csv.append(families[family]).append(',').append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(match).append(',').append(interpreted).append('\n');
        }
        Files.writeString(Path.of("target","phase2-combined-rate-families.csv"),csv);
    }
}
