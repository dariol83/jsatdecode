package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssistedDemodulatorFactoryTest {
    private static final int FS=8192, SPS=16, SYMBOLS=10000;
    private record Fixture(float[] iq,int[] bits0,int[] bits1,int[] bits2,int[] bits3) { }
    private static Fixture generate(Family family) {
        var rng=new Random(87332+family.ordinal());float[] iq=new float[(SYMBOLS*SPS+(family==Family.OQPSK?SPS/2+1:0))*2];int[] a=new int[SYMBOLS],b=new int[SYMBOLS],c=new int[SYMBOLS],d=new int[SYMBOLS];double phase=.31;
        for(int s=0;s<SYMBOLS;s++){a[s]=rng.nextBoolean()?1:0;b[s]=rng.nextBoolean()?1:0;c[s]=rng.nextBoolean()?1:0;d[s]=rng.nextBoolean()?1:0;
            for(int j=0;j<SPS;j++) {
                int k=s*SPS+j;double x=1,y=0;
                if(family==Family.BPSK)x=a[s]==0?1:-1;
                if(family==Family.QPSK){x=(a[s]==0?1:-1)/Math.sqrt(2);y=(b[s]==0?1:-1)/Math.sqrt(2);}
                if(family==Family.OQPSK){x=(a[s]==0?1:-1)/Math.sqrt(2);int qb=j<SPS/2 && s>0?b[s-1]:b[s];y=(qb==0?1:-1)/Math.sqrt(2);}
                if(family==Family.QAM16){x=(a[s]==0?1:-1)*(b[s]==0?1:3);y=(c[s]==0?1:-1)*(d[s]==0?1:3);}
                if(family==Family.OOK)x=a[s];
                double cos=Math.cos(phase),sin=Math.sin(phase);iq[2*k]=(float)(x*cos-y*sin);iq[2*k+1]=(float)(x*sin+y*cos);
                phase+=2*Math.PI*(128+(family==Family.FSK2?(a[s]==0?-512:512):0))/FS;
            }
        }
        if(family==Family.OQPSK)for(int j=0;j<SPS/2+1;j++) {
            int k=SYMBOLS*SPS+j;double x=(a[SYMBOLS-1]==0?1:-1)/Math.sqrt(2),y=(b[SYMBOLS-1]==0?1:-1)/Math.sqrt(2);
            iq[2*k]=(float)(x*Math.cos(phase)-y*Math.sin(phase));iq[2*k+1]=(float)(x*Math.sin(phase)+y*Math.cos(phase));phase+=2*Math.PI*128/FS;
        }
        return new Fixture(iq,a,b,c,d);
    }
    private static List<Symbol> process(Fixture f,Family family,int partition) {
        var cfg=new Configuration(family,FS,FS/SPS,128,.31,8,1,.5);
        var trial=new AssistedDemodulatorFactory().create(cfg);var out=new ArrayList<Symbol>();int count=f.iq.length/2;
        for(int from=0;from<count;) {
            int n=Math.min(count-from,partition);float[] data=java.util.Arrays.copyOfRange(f.iq,2*from,2*(from+n));
            var result=trial.accept(new ChannelData(data,from,from*1000L,7,FS,1,2,0));
            assertTrue(result.status().equals("TENTATIVE")||result.status().equals("ACQUIRING"));out.addAll(result.symbols());from+=n;
        }
        return out;
    }
    @Test void knownRectangularSymbolsAndSoftSignAcrossPartitions() {
        for(Family family:List.of(Family.BPSK,Family.QPSK,Family.OQPSK,Family.OOK,Family.FSK2,Family.QAM16)) {
            var f=generate(family);var a=process(f,family,60000);var b=process(f,family,173);
            assertEquals(SYMBOLS,a.size(),family.toString());assertEquals(a,b,"partition changes symbol outputs: "+family);
            for(int i=0;i<SYMBOLS;i++) {
                var symbol=a.get(i);assertEquals(i*SPS+8,symbol.inputSampleIndex());assertEquals(0,symbol.fractionalInputSamples(),1e-8);
                assertEquals(f.bits0[i],symbol.soft0()>0?0:1,"family="+family+" symbol="+i);
                if(family==Family.QPSK || family==Family.OQPSK || family==Family.QAM16)assertEquals(f.bits1[i],symbol.soft1()>0?0:1,"second bit "+i);
                if(family==Family.QAM16){assertEquals(f.bits2[i],symbol.soft2()>0?0:1);assertEquals(f.bits3[i],symbol.soft3()>0?0:1);}
            }
        }
    }
    @Test void independentNoisyControlReportsAllBits() {
        for(Family family:List.of(Family.BPSK,Family.QPSK,Family.OQPSK,Family.OOK,Family.FSK2,Family.QAM16)) {
            var f=generate(family);var rng=new Random(987654+family.ordinal());
            for(int i=0;i<f.iq.length;i++)f.iq[i]+=(float)(.1*rng.nextGaussian());
            var out=process(f,family,301);assertEquals(SYMBOLS,out.size());int errors=0,bits=0;
            for(int i=0;i<SYMBOLS;i++) {
                var symbol=out.get(i);if((symbol.soft0()>0?0:1)!=f.bits0[i])errors++;bits++;
                if(family==Family.QPSK || family==Family.OQPSK || family==Family.QAM16){if((symbol.soft1()>0?0:1)!=f.bits1[i])errors++;bits++;}
                if(family==Family.QAM16){if((symbol.soft2()>0?0:1)!=f.bits2[i])errors++;if((symbol.soft3()>0?0:1)!=f.bits3[i])errors++;bits+=2;}
            }
            System.out.printf("Assisted %s noisy: %d/%d bit errors%n",family,errors,bits);
            assertTrue(errors<(family==Family.FSK2?.10:.05)*bits,"errors="+errors+" bits="+bits);
        }
    }
    @Test void overlapGapAndInvalidSamplesAreExplicit() {
        var trial=new AssistedDemodulatorFactory().create(new Configuration(Family.BPSK,FS,512,0,0,8,1,.5));
        float[] data=new float[128];java.util.Arrays.fill(data,1);
        var first=trial.accept(new ChannelData(data,0,0,3,FS,1,0,0));assertTrue(first.reset());
        var overlap=trial.accept(new ChannelData(data,0,0,3,FS,1,0,0));assertEquals("OVERLAP",overlap.status());assertTrue(overlap.symbols().isEmpty());
        var gap=trial.accept(new ChannelData(data,128,1000,3,FS,1,0,0));assertTrue(gap.reset());
        data[4]=Float.NaN;var invalid=trial.accept(new ChannelData(data,192,2000,3,FS,1,0,0));assertEquals("INVALID",invalid.status());assertTrue(invalid.symbols().isEmpty());
        var next=trial.accept(new ChannelData(new float[128],256,3000,4,FS,1,0,0));assertTrue(next.reset());
        var mismatch=trial.accept(new ChannelData(new float[128],320,4000,4,FS*2,1,0,0));assertEquals("UNSUPPORTED",mismatch.status());assertTrue(mismatch.reset());
        var afterMismatch=trial.accept(new ChannelData(new float[128],320,5000,4,FS,1,0,0));assertTrue(afterMismatch.reset());
    }
    @Test void fractionalInputCoordinatesRetainLargeIndexPrecision() {
        var trial=new AssistedDemodulatorFactory().create(new Configuration(Family.BPSK,FS,512,0,0,8.375,1,.5));
        float[] data=new float[64];for(int i=0;i<32;i++)data[2*i]=1;
        long first=9_007_199_254_741_000L;
        var out=trial.accept(new ChannelData(data,first,0,1,FS,4,12,0));
        assertFalse(out.symbols().isEmpty());var symbol=out.symbols().getFirst();
        assertEquals(first+33,symbol.inputSampleIndex());assertEquals(.5,symbol.fractionalInputSamples(),1e-12);assertEquals(12,out.filterDelayInputSamples());
    }
    @Test void unusableNumericParametersAndNormalisationOverflowAreRejected() {
        assertThrows(IllegalArgumentException.class,()->new Configuration(Family.BPSK,8192,Double.MIN_VALUE,0,0,0,1,.5));
        var trial=new AssistedDemodulatorFactory().create(new Configuration(Family.BPSK,FS,512,0,0,8,Double.MIN_VALUE,.5));
        var data=new float[64];java.util.Arrays.fill(data,1);
        var out=trial.accept(new ChannelData(data,0,0,1,FS,1,0,0));assertEquals("INVALID",out.status());assertTrue(out.symbols().isEmpty());
    }
    @Test void unsupportedProfilesAreExplicitAndServiceIsRegistered() {
        var factory=new AssistedDemodulatorFactory();assertFalse(factory.descriptor().families().contains(Family.GMSK));
        assertThrows(UnsupportedOperationException.class,()->factory.create(new Configuration(Family.GMSK,FS,512,0,0,8,1,.5)));
        assertTrue(ServiceLoader.load(SignalDemodulatorFactory.class).stream().anyMatch(x->x.get().descriptor().id().equals("jsatdecode.demod.assisted_strobe")));
    }
}
