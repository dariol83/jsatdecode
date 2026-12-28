package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CoarsePskDemodulatorFactoryTest {
    @Test void acquiresOffsetCarrierAndPreservesBpskUpToPolarity() {
        int n=8192,fs=8192;float[] iq=new float[n*2];int[] bits=new int[512];var random=new Random(92017);
        for(int i=0;i<n;i++){int s=i/16;if(i%16==0)bits[s]=random.nextBoolean()?1:0;double p=2*Math.PI*64*i/fs+.37,a=bits[s]==0?1:-1;iq[2*i]=(float)(a*Math.cos(p));iq[2*i+1]=(float)(a*Math.sin(p));}
        var cfg=new Configuration(Family.BPSK,fs,512,50,0,8,1,.5);var trial=new CoarsePskDemodulatorFactory().create(cfg);
        var r=trial.accept(new ChannelData(iq,0,0,1,fs,1,0,0));assertEquals("TENTATIVE",r.status());assertEquals(512,r.symbols().size());
        int invert=(r.symbols().getFirst().soft0()>0?0:1)^bits[0];for(int i=0;i<bits.length;i++)assertEquals(bits[i],(r.symbols().get(i).soft0()>0?0:1)^invert);
        var overlap=trial.accept(new ChannelData(iq,0,0,1,fs,1,0,0));assertEquals("OVERLAP",overlap.status());
        var gap=trial.accept(new ChannelData(iq,16384,0,1,fs,1,0,0));assertTrue(gap.reset());
    }
    @Test void acquiresQpskUpToQuarterTurn() {
        int n=8192,fs=8192;float[] iq=new float[n*2];int[] a=new int[512],b=new int[512];var random=new Random(92018);
        for(int i=0;i<n;i++){int s=i/16;if(i%16==0){a[s]=random.nextBoolean()?1:-1;b[s]=random.nextBoolean()?1:-1;}double p=2*Math.PI*96*i/fs+.41,c=Math.cos(p),d=Math.sin(p);iq[2*i]=(float)((a[s]*c-b[s]*d)/Math.sqrt(2));iq[2*i+1]=(float)((a[s]*d+b[s]*c)/Math.sqrt(2));}
        var cfg=new Configuration(Family.QPSK,fs,512,90,0,8,1,.5);var r=new CoarsePskDemodulatorFactory().create(cfg).accept(new ChannelData(iq,0,0,2,fs,1,0,0));
        assertEquals(512,r.symbols().size());int best=1024;
        for(int rot=0;rot<4;rot++){int errors=0;for(int i=0;i<512;i++){var z=r.symbols().get(i);double x=z.i(),y=z.q();for(int k=0;k<rot;k++){double t=x;x=-y;y=t;}if((x>0?1:-1)!=a[i])errors++;if((y>0?1:-1)!=b[i])errors++;}best=Math.min(best,errors);}assertEquals(0,best);
    }
    @Test void noSignalIsNotPromotedToLock() {
        var cfg=new Configuration(Family.QPSK,8192,512,0,0,8,1,.5);var t=new CoarsePskDemodulatorFactory().create(cfg);
        var r=t.accept(new ChannelData(new float[16384],0,0,0,8192,1,0,0));assertEquals("ACQUIRING",r.status());assertTrue(r.symbols().isEmpty());
    }
}
