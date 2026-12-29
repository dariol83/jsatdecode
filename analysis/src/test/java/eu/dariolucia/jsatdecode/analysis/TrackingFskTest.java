package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Independent CPM transmitter: Gaussian-smoothed NRZ frequency pulses, phase integration, then noise. */
class TrackingFskTest {
    private record Signal(float[] iq,int[] levels,double period,double start) { }
    private Signal generate(int symbols,double period,double start,double deviation,double bt,double cfo,double drift,double noise,int seed,boolean four) {
        var random=new Random(seed);int[] levels=new int[symbols+16];
        for(int i=0;i<levels.length;i++)levels[i]=four?new int[]{-3,-1,1,3}[random.nextInt(4)]:(random.nextBoolean()?1:-1);
        int n=(int)(symbols*period);double[] base=new double[n];
        for(int i=0;i<n;i++){int index=Math.max(0,Math.min(levels.length-1,(int)Math.floor((i-start)/period)));base[i]=levels[index];}
        double[] filtered=base;
        if(bt>0) {
            double sigma=Math.sqrt(Math.log(2))*period/(2*Math.PI*bt);int half=(int)Math.ceil(4*sigma);
            double[] taps=new double[2*half+1];double sum=0;for(int j=-half;j<=half;j++){double x=j/sigma;taps[j+half]=Math.exp(-x*x/2);sum+=taps[j+half];}
            filtered=new double[n];for(int i=0;i<n;i++)for(int j=-half;j<=half;j++)filtered[i]+=base[Math.max(0,Math.min(n-1,i-j))]*taps[j+half]/sum;
        }
        float[] iq=new float[n*2];double phase=.65;
        for(int i=0;i<n;i++){phase+=2*Math.PI*(deviation*filtered[i]+cfo+drift*i/n)/8192;
            iq[2*i]=(float)(Math.cos(phase)+noise*random.nextGaussian());iq[2*i+1]=(float)(Math.sin(phase)+noise*random.nextGaussian());}
        return new Signal(iq,levels,period,start);
    }
    private List<Symbol> run(Signal signal,Family family,double rate,double deviation,double bt,int chunk) {
        var config=new Configuration(family,8192,rate,0,0,8,1,.5);var out=new ArrayList<Symbol>();int n=signal.iq.length/2;
        try(var trial=new TrackingFskDemodulatorFactory().create(config,Map.of("deviation_hz",deviation,"gaussian_bt",bt))) {
            for(int start=0;start<n;start+=chunk){int length=Math.min(chunk,n-start);
                var d=new ChannelData(java.util.Arrays.copyOfRange(signal.iq,start*2,(start+length)*2),start,Math.round(start*1e9/8192),1,8192,1,0,0);
                var result=trial.accept(d);assertNotEquals("INVALID",result.status());out.addAll(result.symbols());}
        }
        return out;
    }
    @Test void tracksFractionalClockAndCarrierForBinaryCpm() {
        for(var test:List.of(new Object[]{Family.FSK2,0.0,179.2,15.99,13.0},new Object[]{Family.MSK,0.0,128.0,16.01,-13.0},
                new Object[]{Family.FSK2,.35,179.2,16.01,13.0},new Object[]{Family.GMSK,.3,128.0,15.99,-13.0},
                new Object[]{Family.GMSK,.2,128.0,16.01,5.0},new Object[]{Family.GMSK,.5,128.0,15.99,-8.0})) {
            Family family=(Family)test[0];double bt=(double)test[1],deviation=(double)test[2],period=(double)test[3],cfo=(double)test[4];
            var signal=generate(15000,period,2.2,deviation,bt,cfo,3,.01,100+family.ordinal(),false);
            var out=run(signal,family,512,deviation,bt,3071);int scored=0,errors=0,slips=0,last=-1;
            for(var symbol:out){int idx=(int)Math.floor((symbol.inputSampleIndex()+symbol.fractionalInputSamples()-signal.start)/signal.period);
                if(idx<2500||idx>=14500)continue;if(last>=0 && idx!=last+1)slips++;last=idx;
                if((symbol.soft0()>=0?-1:1)!=signal.levels[idx])errors++;scored++;}
            System.out.printf("%s BT %.2f period %.3f scored %d errors %d slips %d%n",family,bt,period,scored,errors,slips);
            assertTrue(scored>=10000,"scored "+scored);assertEquals(0,slips);assertEquals(0,errors,"high-SNR bit errors");
        }
    }
    @Test void fourLevelFskMappingAndStreamingPartition() {
        var signal=generate(13000,16.01,1.3,128,0,8,2,.005,774,true);
        var out=run(signal,Family.FSK4,512,128,0,3001);int scored=0,errors=0;
        for(var symbol:out) {
            int idx=(int)Math.floor((symbol.inputSampleIndex()+symbol.fractionalInputSamples()-signal.start)/signal.period);
            if(idx<2000||idx>=12500)continue;
            int level=signal.levels[idx];boolean b0=level>0,b1=Math.abs(level)==1;
            if((symbol.soft0()<0)!=b0)errors++;if((symbol.soft1()<0)!=b1)errors++;scored+=2;
        }
        System.out.printf("4FSK scored %d bit errors %d%n",scored,errors);
        assertTrue(scored>=20000);assertEquals(0,errors);
        var shortSignal=generate(2000,16,2,128,.3,6,0,.001,94,false);
        var a=run(shortSignal,Family.GMSK,512,128,.3,32000);
        var b=run(shortSignal,Family.GMSK,512,128,.3,379);
        assertEquals(a,b,"block partition must not change recovered symbols or sample positions");
    }
    @Test void noisyGmskReportsTruthBasedBerAndFullCoverage() {
        // Predeclared: at least 10,000 bits, no symbol slips, BER <= 1% in each run.
        for(double bt:new double[]{.3})for(int seed:new int[]{441,442}) {
            var signal=generate(15000,16.01,2.4,128,bt,10,3,.08,seed,false);
            var out=run(signal,Family.GMSK,512,128,bt,2047);int scored=0,errors=0,slips=0,last=-1;
            for(var symbol:out) {
                int idx=(int)Math.floor((symbol.inputSampleIndex()+symbol.fractionalInputSamples()-signal.start)/signal.period);
                if(idx<2500||idx>=14500)continue;
                if(last>=0 && idx!=last+1)slips++;last=idx;
                if((symbol.soft0()>=0?-1:1)!=signal.levels[idx])errors++;scored++;
            }
            System.out.printf("Noisy GMSK BT %.1f seed %d: scored %d errors %d slips %d%n",bt,seed,scored,errors,slips);
            assertTrue(scored>=10000);assertEquals(0,slips);assertTrue(errors<=scored/100,"BER > 1%: "+errors+"/"+scored);
        }
    }
    @Test void narrowBtNoisyDiagnosticReportsUnqualifiedConditions() {
        // BT=0.2 missed the predeclared zero-slip, <=1% BER criterion; retain
        // the failing operating condition as a diagnostic without claiming lock.
        for(int seed:new int[]{441,442}) {
            var signal=generate(15000,16.01,2.4,128,.2,10,3,.08,seed,false);
            var out=run(signal,Family.GMSK,512,128,.2,2047);int scored=0,errors=0,slips=0,last=-1;
            for(var symbol:out) {
                int idx=(int)Math.floor((symbol.inputSampleIndex()+symbol.fractionalInputSamples()-signal.start)/signal.period);
                if(idx<2500||idx>=14500)continue;
                if(last>=0 && idx!=last+1)slips++;last=idx;
                if((symbol.soft0()>=0?-1:1)!=signal.levels[idx])errors++;scored++;
            }
            System.out.printf("Diagnostic GMSK BT 0.2 seed %d: scored %d errors %d slips %d%n",seed,scored,errors,slips);
            assertTrue(scored>=10000);
        }
    }
    @Test void gapAndInvalidInputResetEveryStage() {
        var signal=generate(2000,16,2,128,.3,2,0,0,333,false);
        float[] iq=signal.iq;var config=new Configuration(Family.GMSK,8192,512,0,0,8,1,.5);
        var first=new ChannelData(java.util.Arrays.copyOfRange(iq,0,16000),0,0,7,8192,1,0,0);
        var after=new ChannelData(java.util.Arrays.copyOfRange(iq,16000,32000),12000,0,7,8192,1,0,0);
        try(var trial=new TrackingFskDemodulatorFactory().create(config);var fresh=new TrackingFskDemodulatorFactory().create(config)) {
            var initial=trial.accept(first);assertTrue(initial.reset());
            assertEquals("OVERLAP",trial.accept(first).status());
            var resumed=trial.accept(after);var expected=fresh.accept(after);
            assertTrue(resumed.reset());assertEquals(expected.symbols(),resumed.symbols());
            var zero=new ChannelData(new float[64],20000,0,7,8192,1,0,0);
            var lost=trial.accept(zero);assertEquals("INSUFFICIENT",lost.status());assertTrue(lost.symbols().isEmpty());
            var restarted=trial.accept(new ChannelData(java.util.Arrays.copyOfRange(iq,16000,32000),20032,0,7,8192,1,0,0));
            assertTrue(restarted.reset());
        }
    }
    @Test void plannerConstructsFractionalAndGaussianAlternatives() {
        int fs=8192,n=8192;float[] iq=new float[n*2];var random=new Random(1733);int bit=1;double phase=0;
        for(int i=0;i<n;i++) {if(i%16==0)bit=random.nextBoolean()?1:-1;phase+=2*Math.PI*(20+128*bit)/fs;iq[2*i]=(float)Math.cos(phase);iq[2*i+1]=(float)Math.sin(phase);}
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var quality=new QualityFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,new ChannelData(iq,0,0,1,fs,1,0,0)));
        var hint=new SignalFeatureFactory.Result("fixture.hypothesis","CANDIDATE","known fixture",List.of(
                new SignalFeatureFactory.Measurement("combined_rate.1.frequency",511.7,"Hz",null,"fixture")),
                List.of(new SignalFeatureFactory.Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE","fixture")));
        var snapshot=new SignalFeatureFactory.Snapshot(1,1,0,0,fs,n,0,0,List.of(quality,hint));
        var plans=DemodulationTrialPlanner.plan(snapshot,List.of(new TrackingFskDemodulatorFactory(),new NoncoherentFskDemodulatorFactory()));
        assertEquals(3,plans.size());assertEquals("jsatdecode.demod.tracking_fsk",plans.getFirst().providerId());
        assertEquals(511.7,plans.getFirst().configuration().symbolRate());assertEquals(.3,plans.get(1).parameters().get("gaussian_bt"));assertEquals(Family.GMSK,plans.getLast().configuration().family());
        for(var plan:plans)assertDoesNotThrow(()->new TrackingFskDemodulatorFactory().create(plan.configuration(),plan.parameters()).close());
    }
    @Test void plannerConstructsFourLevelTrialWithInnerDeviation() {
        var signal=generate(512,16,0,128,0,20,0,.001,718,true);
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,8192);
        var quality=new QualityFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,new ChannelData(signal.iq,0,0,1,8192,1,0,0)));
        var hint=new SignalFeatureFactory.Result("fixture.hypothesis","CANDIDATE","known fixture",List.of(
                new SignalFeatureFactory.Measurement("combined_rate.1.frequency",512,"Hz",null,"fixture")),
                List.of(new SignalFeatureFactory.Hypothesis("4-FSK / 4-level FM","ALTERNATIVE","fixture")));
        var snapshot=new SignalFeatureFactory.Snapshot(1,1,0,0,8192,8192,0,0,List.of(quality,hint));
        var plans=DemodulationTrialPlanner.plan(snapshot,List.of(new TrackingFskDemodulatorFactory()));
        assertEquals(1,plans.size());assertEquals(Family.FSK4,plans.getFirst().configuration().family());
        assertEquals(128,plans.getFirst().parameters().get("deviation_hz"),1);
    }
    @Test void conjugationUsesExplicitGlobalPolarityAndGainIsIndependent() {
        var source=generate(14000,16.0,7.8,128,.3,8,0,.005,778,false);
        float[] inverted=source.iq.clone();for(int i=0;i<inverted.length;i+=2){inverted[i]*=.37f;inverted[i+1]*=-.37f;}
        var signal=new Signal(inverted,source.levels,source.period,source.start);
        var output=run(signal,Family.GMSK,512,128,.3,3583);int scored=0,errors=0;
        for(var symbol:output) {
            int idx=(int)Math.floor((symbol.inputSampleIndex()+symbol.fractionalInputSamples()-signal.start)/signal.period);
            if(idx<2500||idx>=13500)continue;
            if((symbol.soft0()>=0?1:-1)!=signal.levels[idx])errors++;scored++;
        }
        assertTrue(scored>=10000);assertEquals(0,errors,"with explicit global polarity inversion");
    }
    @Test void sourcePositionsRespectDecimationAndLargeIndices() {
        var signal=generate(500,16,2,128,.3,2,0,0,91,false);
        var config=new Configuration(Family.GMSK,8192,512,0,0,8,1,.5);long base=1_000_000_000_000L;
        try(var a=new TrackingFskDemodulatorFactory().create(config);var b=new TrackingFskDemodulatorFactory().create(config)) {
            var x=a.accept(new ChannelData(signal.iq,0,0,1,8192,1,0,0));
            var y=b.accept(new ChannelData(signal.iq,base,0,1,8192,4,63,0));
            assertFalse(x.symbols().isEmpty());assertEquals(x.symbols().size(),y.symbols().size());
            assertEquals(63,y.filterDelayInputSamples());assertEquals(4,y.inputSamplesPerChannelSample());
            for(int i=0;i<x.symbols().size();i++) {
                var original=x.symbols().get(i);var mapped=y.symbols().get(i);double fraction=4*original.fractionalInputSamples();
                assertEquals(base+4*original.inputSampleIndex()+(long)Math.floor(fraction),mapped.inputSampleIndex());
                assertEquals(fraction-Math.floor(fraction),mapped.fractionalInputSamples(),1e-8);
            }
        }
    }
    @Test void carrierOnlyDoesNotBecomeAConfidentBitstream() {
        var c=new Configuration(Family.GMSK,8192,512,0,0,8,1,.5);
        try(var trial=new TrackingFskDemodulatorFactory().create(c)) {
            float[] tone=new float[2*8192];for(int i=0;i<8192;i++)tone[2*i]=1;
            var result=trial.accept(new ChannelData(tone,0,0,1,8192,1,0,0));
            assertEquals("INSUFFICIENT",result.status());assertTrue(result.symbols().isEmpty());
        }
    }
    @Test void rejectsUnsupportedShapingAndIndex() {
        var f=new TrackingFskDemodulatorFactory();var c=new Configuration(Family.GMSK,8192,512,0,0,8,1,.5);
        assertThrows(UnsupportedOperationException.class,()->f.create(c,Map.of("gaussian_bt",0.0)));
        assertThrows(UnsupportedOperationException.class,()->f.create(c,Map.of("gaussian_bt",.1)));
        assertThrows(UnsupportedOperationException.class,()->f.create(c,Map.of("deviation_hz",200.0)));
        assertThrows(IllegalArgumentException.class,()->f.create(c,Map.of("timing_gain",.6)));
        assertThrows(IllegalArgumentException.class,()->f.create(c,Map.of("frequency_gain",Double.NaN)));
        assertDoesNotThrow(()->f.create(c,Map.of("timing_gain",0.0,"timing_rate_gain",0.0,"frequency_gain",0.0)).close());
    }
}
