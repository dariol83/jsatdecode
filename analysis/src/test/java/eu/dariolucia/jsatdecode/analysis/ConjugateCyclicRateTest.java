package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConjugateCyclicRateTest {
    private static SignalFeatureFactory.Input sample(int rate,int snr,int seed) {return sample(rate,snr,seed,73);}
    private static SignalFeatureFactory.Input sample(int rate,int snr,int seed,double carrier) {
        int n=8192,fs=8192,sps=fs/rate;var rng=new Random(seed);int[] a=new int[n/sps+1],b=new int[a.length];
        for(int i=0;i<a.length;i++){a[i]=rng.nextBoolean()?1:-1;b[i]=rng.nextBoolean()?1:-1;}
        float[] iq=new float[n*2];
        for(int i=0;i<n;i++){double x=a[i/sps]/Math.sqrt(2),y=b[Math.max(0,i-sps/2)/sps]/Math.sqrt(2),p=2*Math.PI*carrier*i/fs;
            iq[2*i]=(float)(x*Math.cos(p)-y*Math.sin(p));iq[2*i+1]=(float)(x*Math.sin(p)+y*Math.cos(p));}
        double sigma=Math.sqrt(1/Math.pow(10,snr/10.0)/2);
        for(int i=0;i<iq.length;i++)iq[i]+=(float)(sigma*rng.nextGaussian());
        return wrap(iq);
    }
    private static SignalFeatureFactory.Input wrap(float[] iq) {
        int n=iq.length/2;var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        return new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0),new SignalFeatureFactory.RateSearch(100,1500),0);
    }
    private static boolean hit(SignalFeatureFactory.Result r,String regex,int rate) {
        return r.measurements().stream().anyMatch(m->m.id().matches(regex) && Math.abs(m.value()-rate)<=Math.max(1,rate*.01));
    }
    @Test void oqpskConditionalCyclicDiagnostic() throws Exception {
        int[] rates={256,512,1024},snrs={30,12};var csv=new StringBuilder("rate_hz,snr_db,seed,cyclic_top3,combined_top3,cyclic_match_rank\n");
        for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++)for(int repeat=0;repeat<3;repeat++) {
            int rate=rates[ri],seed=71000+100*ri+10*si+repeat;var in=sample(rate,snrs[si],seed);
            var cyclic=new ConjugateCyclicRateFactory().create().analyse(in);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();var transition=worker.analyse(in);
            var combined=worker.combine(List.of(new RateFeatureFactory().create().analyse(in),transition,cyclic));
            boolean c=hit(cyclic,"conjugate_cyclic_spectrum\\.candidate\\.[123]",rate);
            boolean all=hit(combined,"combined_rate\\.[123]\\.frequency",rate);
            int matchRank=0;
            for(int rank=1;rank<=3;rank++){String id="conjugate_cyclic_spectrum.candidate."+rank;
                if(matchRank==0 && cyclic.measurements().stream().anyMatch(m->m.id().equals(id)&&Math.abs(m.value()-rate)<=Math.max(1,rate*.01)))matchRank=rank;}
            assertNotEquals("VALIDATED",cyclic.status());
            csv.append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(c).append(',').append(all).append(',').append(matchRank).append('\n');
        }
        Files.writeString(Path.of("target","phase2-conjugate-cyclic.csv"),csv);
    }
    @Test void independentOqpskCarrierOffsetDiagnostic() throws Exception {
        int[] rates={256,512,1024},snrs={30,12};var csv=new StringBuilder("rate_hz,snr_db,seed,cyclic_top3,combined_top3\n");
        for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++)for(int repeat=0;repeat<3;repeat++) {
            int rate=rates[ri],seed=75000+100*ri+10*si+repeat;var in=sample(rate,snrs[si],seed,173);
            var cyclic=new ConjugateCyclicRateFactory().create().analyse(in);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();var transition=worker.analyse(in);
            var combined=worker.combine(List.of(new RateFeatureFactory().create().analyse(in),transition,cyclic));
            boolean c=hit(cyclic,"conjugate_cyclic_spectrum\\.candidate\\.[123]",rate);
            boolean all=hit(combined,"combined_rate\\.[123]\\.frequency",rate);
            csv.append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(c).append(',').append(all).append('\n');
        }
        Files.writeString(Path.of("target","phase2-conjugate-cyclic-independent.csv"),csv);
    }
    @Test void heldOutLocalFloorOqpskDiagnostic() throws Exception {
        int[] rates={256,512,1024},snrs={30,12};var csv=new StringBuilder("rate_hz,snr_db,seed,cyclic_top3,combined_top3\n");
        for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++)for(int repeat=0;repeat<3;repeat++) {
            int rate=rates[ri],seed=81000+100*ri+10*si+repeat;var in=sample(rate,snrs[si],seed,173);
            var cyclic=new ConjugateCyclicRateFactory().create().analyse(in);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();var transition=worker.analyse(in);
            var combined=worker.combine(List.of(new RateFeatureFactory().create().analyse(in),transition,cyclic));
            boolean c=hit(cyclic,"conjugate_cyclic_spectrum\\.candidate\\.[123]",rate);
            boolean all=hit(combined,"combined_rate\\.[123]\\.frequency",rate);
            csv.append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(c).append(',').append(all).append('\n');
        }
        Files.writeString(Path.of("target","phase2-conjugate-cyclic-local-floor-heldout.csv"),csv);
    }
    private static double rrc(double t,double beta) {
        if(Math.abs(t)<1e-10)return 1+beta*(4/Math.PI-1);
        if(Math.abs(Math.abs(t)-1/(4*beta))<1e-10)
            return beta/Math.sqrt(2)*((1+2/Math.PI)*Math.sin(Math.PI/(4*beta))+(1-2/Math.PI)*Math.cos(Math.PI/(4*beta)));
        return (Math.sin(Math.PI*t*(1-beta))+4*beta*t*Math.cos(Math.PI*t*(1+beta)))/(Math.PI*t*(1-16*beta*beta*t*t));
    }
    @Test void shapedOqpskDiagnostic() throws Exception {
        int[] rates={256,512,1024},snrs={30,12};int n=8192,fs=8192;double beta=.35;
        var csv=new StringBuilder("rate_hz,snr_db,seed,cyclic_top3,combined_top3,cyclic_status,cyclic_candidates\n");
        for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++)for(int repeat=0;repeat<2;repeat++) {
            int rate=rates[ri],sps=fs/rate,seed=77000+100*ri+10*si+repeat;var rng=new Random(seed);
            double[] a=new double[n/sps+20],b=new double[a.length];for(int j=0;j<a.length;j++){a[j]=rng.nextBoolean()?1:-1;b[j]=rng.nextBoolean()?1:-1;}
            double[] re=new double[n],im=new double[n];double power=0;
            for(int i=0;i<n;i++) {double t=(double)i/sps+8;
                for(int k=-5;k<=5;k++){int j=(int)Math.floor(t)+k;if(j<0||j>=a.length)continue;
                    double ar=t-j,br=t-j-.5;if(Math.abs(ar)<=4)re[i]+=a[j]*rrc(ar,beta);if(Math.abs(br)<=4)im[i]+=b[j]*rrc(br,beta);}
                power+=re[i]*re[i]+im[i]*im[i];
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[si]/10.0)/2);float[] iq=new float[n*2];
            for(int i=0;i<n;i++){double p=2*Math.PI*173*i/fs,c=Math.cos(p),s=Math.sin(p);
                iq[2*i]=(float)(re[i]*c-im[i]*s+sigma*rng.nextGaussian());iq[2*i+1]=(float)(re[i]*s+im[i]*c+sigma*rng.nextGaussian());}
            var in=wrap(iq);var cyclic=new ConjugateCyclicRateFactory().create().analyse(in);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();var transition=worker.analyse(in);
            var combined=worker.combine(List.of(new RateFeatureFactory().create().analyse(in),transition,cyclic));
            boolean c=hit(cyclic,"conjugate_cyclic_spectrum\\.candidate\\.[123]",rate),all=hit(combined,"combined_rate\\.[123]\\.frequency",rate);
            String candidates=cyclic.measurements().stream().filter(m->m.id().matches("conjugate_cyclic_spectrum\\.candidate\\.[123]"))
                    .map(m->Double.toString(m.value())).collect(java.util.stream.Collectors.joining("|"));
            csv.append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(c).append(',').append(all).append(',').append(cyclic.status()).append(',').append(candidates).append('\n');
        }
        Files.writeString(Path.of("target","phase2-conjugate-cyclic-shaped.csv"),csv);
    }
    @Test void independentShapedOqpskDiagnostic() throws Exception {
        int[] rates={256,512,1024},snrs={30,12};int n=8192,fs=8192;double beta=.35;
        var csv=new StringBuilder("rate_hz,snr_db,seed,cyclic_top3,combined_top3,cyclic_status,cyclic_candidates\n");
        for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++)for(int repeat=0;repeat<2;repeat++) {
            int rate=rates[ri],sps=fs/rate,seed=79000+100*ri+10*si+repeat;var rng=new Random(seed);
            double[] a=new double[n/sps+20],b=new double[a.length];for(int j=0;j<a.length;j++){a[j]=rng.nextBoolean()?1:-1;b[j]=rng.nextBoolean()?1:-1;}
            double[] re=new double[n],im=new double[n];double power=0;
            for(int i=0;i<n;i++) {double t=(double)i/sps+8;
                for(int k=-5;k<=5;k++){int j=(int)Math.floor(t)+k;if(j<0||j>=a.length)continue;
                    double ar=t-j,br=t-j-.5;if(Math.abs(ar)<=4)re[i]+=a[j]*rrc(ar,beta);if(Math.abs(br)<=4)im[i]+=b[j]*rrc(br,beta);}
                power+=re[i]*re[i]+im[i]*im[i];
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[si]/10.0)/2);float[] iq=new float[n*2];
            for(int i=0;i<n;i++){double p=2*Math.PI*93*i/fs,c=Math.cos(p),s=Math.sin(p);
                iq[2*i]=(float)(re[i]*c-im[i]*s+sigma*rng.nextGaussian());iq[2*i+1]=(float)(re[i]*s+im[i]*c+sigma*rng.nextGaussian());}
            var in=wrap(iq);var cyclic=new ConjugateCyclicRateFactory().create().analyse(in);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();var transition=worker.analyse(in);
            var combined=worker.combine(List.of(new RateFeatureFactory().create().analyse(in),transition,cyclic));
            boolean c=hit(cyclic,"conjugate_cyclic_spectrum\\.candidate\\.[123]",rate),all=hit(combined,"combined_rate\\.[123]\\.frequency",rate);
            String candidates=cyclic.measurements().stream().filter(m->m.id().matches("conjugate_cyclic_spectrum\\.candidate\\.[123]"))
                    .map(m->Double.toString(m.value())).collect(java.util.stream.Collectors.joining("|"));
            csv.append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(c).append(',').append(all).append(',').append(cyclic.status()).append(',').append(candidates).append('\n');
        }
        Files.writeString(Path.of("target","phase2-conjugate-cyclic-shaped-independent.csv"),csv);
    }
    @Test void heldOutLocalFloorShapedOqpskDiagnostic() throws Exception {
        int[] rates={256,512,1024},snrs={30,12};int n=8192,fs=8192;double beta=.35;
        var csv=new StringBuilder("rate_hz,snr_db,seed,cyclic_top3,combined_top3,cyclic_status,cyclic_candidates\n");
        for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++)for(int repeat=0;repeat<2;repeat++) {
            int rate=rates[ri],sps=fs/rate,seed=83000+100*ri+10*si+repeat;var rng=new Random(seed);
            double[] a=new double[n/sps+20],b=new double[a.length];for(int j=0;j<a.length;j++){a[j]=rng.nextBoolean()?1:-1;b[j]=rng.nextBoolean()?1:-1;}
            double[] re=new double[n],im=new double[n];double power=0;
            for(int i=0;i<n;i++) {double t=(double)i/sps+8;
                for(int k=-5;k<=5;k++){int j=(int)Math.floor(t)+k;if(j<0||j>=a.length)continue;
                    double ar=t-j,br=t-j-.5;if(Math.abs(ar)<=4)re[i]+=a[j]*rrc(ar,beta);if(Math.abs(br)<=4)im[i]+=b[j]*rrc(br,beta);}
                power+=re[i]*re[i]+im[i]*im[i];
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[si]/10.0)/2);float[] iq=new float[n*2];
            for(int i=0;i<n;i++){double p=2*Math.PI*93*i/fs,c=Math.cos(p),s=Math.sin(p);
                iq[2*i]=(float)(re[i]*c-im[i]*s+sigma*rng.nextGaussian());iq[2*i+1]=(float)(re[i]*s+im[i]*c+sigma*rng.nextGaussian());}
            var in=wrap(iq);var cyclic=new ConjugateCyclicRateFactory().create().analyse(in);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();var transition=worker.analyse(in);
            var combined=worker.combine(List.of(new RateFeatureFactory().create().analyse(in),transition,cyclic));
            boolean c=hit(cyclic,"conjugate_cyclic_spectrum\\.candidate\\.[123]",rate),all=hit(combined,"combined_rate\\.[123]\\.frequency",rate);
            String candidates=cyclic.measurements().stream().filter(m->m.id().matches("conjugate_cyclic_spectrum\\.candidate\\.[123]"))
                    .map(m->Double.toString(m.value())).collect(java.util.stream.Collectors.joining("|"));
            csv.append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(c).append(',').append(all).append(',').append(cyclic.status()).append(',').append(candidates).append('\n');
        }
        Files.writeString(Path.of("target","phase2-conjugate-cyclic-shaped-local-floor-heldout.csv"),csv);
    }
    @Test void carrierAndNoiseDoNotBecomeValidatedRates() {
        int n=8192,hits=0;float[] cw=new float[n*2];
        for(int i=0;i<n;i++){double p=2*Math.PI*73*i/8192;cw[2*i]=(float)Math.cos(p);cw[2*i+1]=(float)Math.sin(p);}
        var result=new ConjugateCyclicRateFactory().create().analyse(wrap(cw));
        assertEquals("INCONCLUSIVE",result.status());
        for(int seed=72000;seed<72020;seed++){var rng=new Random(seed);float[] iq=new float[n*2];for(int i=0;i<iq.length;i++)iq[i]=(float)rng.nextGaussian();
            var r=new ConjugateCyclicRateFactory().create().analyse(wrap(iq));if(r.status().equals("CANDIDATE"))hits++;
            assertNotEquals("VALIDATED",r.status());}
        System.out.println("Conjugate-cyclic noise-only candidates: "+hits+"/20");
    }
}
