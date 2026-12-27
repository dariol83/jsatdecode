package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrequencyTransitionRateTest {
    private static SignalFeatureFactory.Input input(int family,int snr,int seed) {
        int n=8192,fs=8192,symbol=0;float[] iq=new float[n*2];var rng=new Random(seed);double phase=0;
        for(int i=0;i<n;i++) {
            if(i%16==0)symbol=rng.nextInt(family==1?4:2);
            double p;
            if(family==2)p=2*Math.PI*73*i/fs+(symbol==0?0:Math.PI);
            else {double f=family==0?(symbol==0?-256:256):(2*symbol-3)*128;phase+=2*Math.PI*f/fs;p=phase+2*Math.PI*73*i/fs;}
            iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);
        }
        double sigma=Math.sqrt(1/Math.pow(10,snr/10.0)/2);
        for(int i=0;i<iq.length;i++)iq[i]+=(float)(sigma*rng.nextGaussian());
        return wrap(iq);
    }
    private static SignalFeatureFactory.Input independent(int family,int rate,int snr,int seed) {
        int n=8192,fs=8192,symbol=0,previous=-1;float[] iq=new float[n*2];var rng=new Random(seed);double phase=0;
        for(int i=0;i<n;i++) {
            int index=(int)((long)i*rate/fs);
            if(index!=previous){symbol=rng.nextInt(family==1?4:2);previous=index;}
            double p;
            if(family==2)p=2*Math.PI*73*i/fs+(symbol==0?0:Math.PI);
            else {double f=family==0?(symbol==0?-rate/2.0:rate/2.0):(2*symbol-3)*rate/4.0;phase+=2*Math.PI*f/fs;p=phase+2*Math.PI*73*i/fs;}
            iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);
        }
        double sigma=Math.sqrt(1/Math.pow(10,snr/10.0)/2);
        for(int i=0;i<iq.length;i++)iq[i]+=(float)(sigma*rng.nextGaussian());
        return wrap(iq);
    }
    @Test void independentRateAndSnrSweep() throws Exception {
        int[] rates={256,512,1024},snrs={30,12};String[] families={"2FSK","4FSK","BPSK"};
        var csv=new StringBuilder("family,rate_hz,snr_db,seed,smoothed_spectrum_top3,combined_rate_top3\n");
        for(int family=0;family<3;family++)for(int ri=0;ri<rates.length;ri++)for(int si=0;si<snrs.length;si++)for(int repeat=0;repeat<3;repeat++) {
            int seed=52000+1000*family+100*ri+10*si+repeat, rate=rates[ri];
            var in=independent(family,rate,snrs[si],seed);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();
            var transition=worker.analyse(in);var original=new RateFeatureFactory().create().analyse(in);
            var combined=worker.combine(List.of(original,transition,new ConjugateCyclicRateFactory().create().analyse(in)));double tolerance=Math.max(1,rate*.01);
            boolean smooth=transition.measurements().stream().anyMatch(m->m.id().matches("frequency_transition_smooth_spectrum\\.candidate\\.[123]")&&Math.abs(m.value()-rate)<=tolerance);
            boolean ranked=combined.measurements().stream().anyMatch(m->m.id().matches("combined_rate\\.[123]\\.frequency")&&Math.abs(m.value()-rate)<=tolerance);
            csv.append(families[family]).append(',').append(rate).append(',').append(snrs[si]).append(',').append(seed).append(',').append(smooth).append(',').append(ranked).append('\n');
        }
        Files.writeString(Path.of("target","phase2-frequency-transition-independent.csv"),csv);
    }
    private static SignalFeatureFactory.Input wrap(float[] iq) {
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,iq.length/2);
        var data=new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0);
        return new SignalFeatureFactory.Input(1,req,data,new SignalFeatureFactory.RateSearch(100,1500),0);
    }
    private static boolean hit(SignalFeatureFactory.Result result,String regex) {
        return result.measurements().stream().anyMatch(m->m.id().matches(regex) && Math.abs(m.value()-512)<=5.12);
    }
    @Test void syntheticRateDiagnostic() throws Exception {
        String[] family={"2FSK","4FSK","BPSK"};int[] snrs={30,12};
        var csv=new StringBuilder("family,snr_db,seed,transition_spectrum_top3,smoothed_spectrum_top3,combined_rate_top3\n");
        for(int f=0;f<3;f++)for(int s=0;s<2;s++)for(int repeat=0;repeat<5;repeat++) {
            int seed=45000+1000*f+100*s+repeat;var in=input(f,snrs[s],seed);
            var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();
            var transition=worker.analyse(in);var original=new RateFeatureFactory().create().analyse(in);
            var combined=worker.combine(List.of(original,transition));
            boolean spectrum=hit(transition,"frequency_transition_spectrum\\.candidate\\.[123]");
            boolean smooth=hit(transition,"frequency_transition_smooth_spectrum\\.candidate\\.[123]");
            boolean ranked=hit(combined,"combined_rate\\.[123]\\.frequency");
            assertNotEquals("VALIDATED",combined.status());
            csv.append(family[f]).append(',').append(snrs[s]).append(',').append(seed).append(',').append(spectrum).append(',').append(smooth).append(',').append(ranked).append('\n');
        }
        Files.writeString(Path.of("target","phase2-frequency-transition-diagnostic.csv"),csv);
    }
    @Test void cwAndNoiseAreUnvalidatedAndBounded() {
        int n=8192,noiseHits=0;
        for(int seed=49000;seed<49020;seed++) {
            var rng=new Random(seed);float[] iq=new float[2*n];for(int i=0;i<iq.length;i++)iq[i]=(float)rng.nextGaussian();
            var result=new FrequencyTransitionRateFactory().create().analyse(wrap(iq));
            if(result.status().equals("CANDIDATE"))noiseHits++;
            assertTrue(result.measurements().stream().filter(m->m.id().matches("frequency_transition_(spectrum|autocorrelation)\\.candidate\\.[123]"))
                    .allMatch(m->m.value()>=100 && m.value()<=1500));
        }
        float[] cw=new float[2*n];for(int i=0;i<n;i++){double p=2*Math.PI*73*i/8192;cw[2*i]=(float)Math.cos(p);cw[2*i+1]=(float)Math.sin(p);}
        var result=new FrequencyTransitionRateFactory().create().analyse(wrap(cw));
        assertEquals("INCONCLUSIVE",result.status());
        System.out.println("Frequency-transition noise-only candidates: "+noiseHits+"/20");
    }
    @Test void fusionLabelsDerivedValuesAndExcludesSkippedEvidence() {
        var worker=(SignalFeatureFactory.FusionAnalyser)new FrequencyTransitionRateFactory().create();
        var in=input(0,30,45000);worker.analyse(in);
        var measured=new SignalFeatureFactory.Measurement("frequency_transition_spectrum.candidate.1",1024,"Hz",1.0,"fixture");
        var available=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","CANDIDATE","",List.of(measured),List.of());
        var r=worker.combine(List.of(available));
        assertTrue(r.measurements().stream().anyMatch(m->m.id().equals("combined_rate.1.half_interpretation") && m.value()==512 && m.method().contains("not a separately measured")));
        assertTrue(r.measurements().stream().noneMatch(m->m.id().equals("combined_rate.1.double_interpretation")));
        assertTrue(r.measurements().stream().anyMatch(m->m.id().equals("combined_rate.1.samples_per_period") && m.value()==8));
        assertTrue(r.measurements().stream().anyMatch(m->m.id().equals("combined_rate.1.observed_cycles") && m.value()==1024));
        assertTrue(r.measurements().stream().anyMatch(m->m.id().equals("combined_rate.1.few_cycles") && m.value()==0));
        var skipped=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","SKIPPED","",List.of(measured),List.of());
        assertEquals("INCONCLUSIVE",worker.combine(List.of(skipped)).status());
    }
    @Test void lowEnergyAndShortWindowsAreExplicitlyInconclusive() {
        var r=new FrequencyTransitionRateFactory().create().analyse(wrap(new float[8192*2]));
        assertEquals("INCONCLUSIVE",r.status());
        assertTrue(r.measurements().stream().noneMatch(m->m.id().contains("candidate.")));
        var small=wrap(new float[512*2]);
        assertEquals("INSUFFICIENT",new FrequencyTransitionRateFactory().create().analyse(small).status());
    }

    @Test void constantCarrierOffsetDoesNotMoveFrequencyTransitionEvidence() {
        var base=independent(0,512,30,52001);var data=base.samples();float[] shifted=new float[data.size()*2];
        for(int i=0;i<data.size();i++) {
            double p=2*Math.PI*765*i/data.sampleRate(),c=Math.cos(p),s=Math.sin(p);
            shifted[2*i]=(float)(data.i(i)*c-data.q(i)*s);shifted[2*i+1]=(float)(data.i(i)*s+data.q(i)*c);
        }
        var original=new FrequencyTransitionRateFactory().create().analyse(base);
        var shiftedResult=new FrequencyTransitionRateFactory().create().analyse(wrap(shifted));
        for(String id:List.of("frequency_transition_spectrum.candidate.1","frequency_transition_smooth_spectrum.candidate.1")) {
            var a=original.measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow();
            var b=shiftedResult.measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow();
            assertEquals(a.value(),b.value(),1e-12);
        }
    }

    @Test void exposesActualPowerOfTwoTailForNonPowerOfTwoInput() {
        var in=wrap(new float[3000*2]);
        var original=new RateFeatureFactory().create().analyse(in);
        var transition=new FrequencyTransitionRateFactory().create().analyse(in);
        assertEquals(2048,original.measurements().stream().filter(m->m.id().equals("rate_window.samples")).findFirst().orElseThrow().value());
        assertEquals(952,original.measurements().stream().filter(m->m.id().equals("rate_window.discarded_valid_prefix")).findFirst().orElseThrow().value());
        assertEquals(2048,transition.measurements().stream().filter(m->m.id().equals("frequency_transition.window_samples")).findFirst().orElseThrow().value());
        assertEquals(952,transition.measurements().stream().filter(m->m.id().equals("frequency_transition.discarded_valid_prefix")).findFirst().orElseThrow().value());
    }

}
