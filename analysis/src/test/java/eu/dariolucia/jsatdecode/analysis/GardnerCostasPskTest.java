package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GardnerCostasPskTest {
    private record Fixture(float[] iq, int[] a, int[] b, double period, double offset) { }
    private Fixture fixture(Family family, double cfo) {
        int n=200000; double actualPeriod=8.008, offset=1.35; var random=new Random(731);
        int[] a=new int[26000], b=new int[26000];
        for(int k=0;k<a.length;k++){a[k]=random.nextBoolean()?1:-1;b[k]=random.nextBoolean()?1:-1;}
        float[] iq=new float[n*2];
        for(int k=0;k<n;k++){
            int symbol=Math.max(0,(int)Math.floor((k-offset)/actualPeriod));
            double x=a[symbol], y=family==Family.QPSK?b[symbol]:0;
            if(family==Family.QPSK){x/=Math.sqrt(2);y/=Math.sqrt(2);}
            double p=.35+2*Math.PI*cfo*k/8192,co=Math.cos(p),si=Math.sin(p);
            iq[2*k]=(float)(x*co-y*si);iq[2*k+1]=(float)(x*si+y*co);
        }
        return new Fixture(iq,a,b,actualPeriod,offset);
    }
    @Test void tracksTimingAndBothSignsOfCarrierOffset() {
        for(var family:ListHolder.FAMILIES)for(double cfo:new double[]{-3,3})for(double sigma:new double[]{0,.1}){
            var f=fixture(family,cfo);
            if(sigma>0){var noise=new Random(819);for(int j=0;j<f.iq().length;j++)f.iq()[j]+=(float)(sigma*noise.nextGaussian());}
            var config=new Configuration(family,8192,1024,0,0,5.35,1,.5);
            var trial=new GardnerCostasPskDemodulatorFactory().create(config);
            int[] errors=new int[family==Family.BPSK?2:4];int scored=0,previous=-1,slips=0;
            for(int first=0;first<200000;first+=10000){
                var out=trial.accept(new ChannelData(Arrays.copyOfRange(f.iq(),2*first,2*(first+10000)),first,0,1,8192,1,0,0));
                assertEquals("jsatdecode.demod.gardner_costas_psk",out.providerId());
                assertTrue(out.explanation().contains("no lock assessment"));
                for(var s:out.symbols()){
                    if(s.inputSampleIndex()<30000)continue;
                    int symbol=(int)Math.floor((s.inputSampleIndex()+s.fractionalInputSamples()-f.offset())/f.period());
                    if(previous>=0 && symbol!=previous+1)slips++;previous=symbol;
                    double x=s.i(),y=s.q();
                    for(int rotation=0;rotation<errors.length;rotation++){
                        if((x>=0?1:-1)!=f.a()[symbol])errors[rotation]++;
                        if(family==Family.QPSK && (y>=0?1:-1)!=f.b()[symbol])errors[rotation]++;
                        if(family==Family.BPSK){x=-x;y=-y;}else{double t=x;x=-y;y=t;}
                    }
                    scored++;
                }
            }
            int best=Arrays.stream(errors).min().orElseThrow();
            assertTrue(scored>20000,"coverage "+scored);
            assertEquals(0,slips,"symbol slips "+family+" "+cfo);
            assertTrue(best<scored/100,"bit errors "+best+"/"+scored+" for "+family+" "+cfo+" noise "+sigma);
            System.out.printf("Gardner/Costas %s CFO %.1f Hz noise sigma %.1f: %d symbols, %d bit errors, %d slips%n",family,cfo,sigma,scored,best,slips);
        }
    }
    private static class ListHolder {static final Family[] FAMILIES={Family.BPSK,Family.QPSK};}
    @Test void partitionAndGapResetRemainDeterministic() {
        var f=fixture(Family.QPSK,2.0); var cfg=new Configuration(Family.QPSK,8192,1024,0,0,5.35,1,.5);
        var factory=new GardnerCostasPskDemodulatorFactory();var all=factory.create(cfg);var split=factory.create(cfg);
        float[] iq=Arrays.copyOf(f.iq(),120000);var expected=all.accept(new ChannelData(iq,0,0,1,8192,1,0,0));
        var actual=new ArrayList<Symbol>();
        for(int first=0;first<60000;first+=10000){var block=Arrays.copyOfRange(iq,first*2,(first+10000)*2);actual.addAll(split.accept(new ChannelData(block,first,0,1,8192,1,0,0)).symbols());}
        assertEquals(expected.symbols(),actual);
        var gap=split.accept(new ChannelData(Arrays.copyOf(iq,20000),65000,0,1,8192,1,0,0));assertTrue(gap.reset());
        var fresh=factory.create(cfg).accept(new ChannelData(Arrays.copyOf(iq,20000),65000,0,1,8192,1,0,0));
        assertEquals(fresh.symbols(),gap.symbols());
    }
    @Test void plannerAddsBoundedTrackingAlternativeForIntegerPeriod() {
        var m=java.util.List.of(new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Measurement("combined_rate.1.frequency",512,"Hz",1.0,"fixture"));
        var h=java.util.List.of(new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Hypothesis("BPSK","CANDIDATE","fixture"));
        var result=new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Result("fixture","CANDIDATE","",m,h);
        var snapshot=new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot(1,1,0,0,8192,8192,0,0,java.util.List.of(result));
        var plans=DemodulationTrialPlanner.plan(snapshot,java.util.List.of(new TimingPskDemodulatorFactory(),new GardnerCostasPskDemodulatorFactory()));
        assertEquals(2,plans.size());assertEquals("jsatdecode.demod.timing_psk",plans.get(0).providerId());
        assertEquals("jsatdecode.demod.gardner_costas_psk",plans.get(1).providerId());
    }
}
