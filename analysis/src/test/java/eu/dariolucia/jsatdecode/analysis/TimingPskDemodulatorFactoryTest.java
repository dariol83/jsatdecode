package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TimingPskDemodulatorFactoryTest {
 @Test void estimatesTimingForRectangularBpsk() {
  int n=8192;float[] iq=new float[n*2];int[] bits=new int[512];var random=new Random(9910);
  for(int i=0;i<n;i++){int s=i/16;if(i%16==0)bits[s]=random.nextBoolean()?1:0;double p=2*Math.PI*64*i/8192+.3,a=bits[s]==0?1:-1;iq[2*i]=(float)(a*Math.cos(p));iq[2*i+1]=(float)(a*Math.sin(p));}
  var cfg=new Configuration(Family.BPSK,8192,512,60,0,2,1,.5);var r=new TimingPskDemodulatorFactory().create(cfg).accept(new ChannelData(iq,0,0,0,8192,1,0,0));
  assertEquals("TENTATIVE",r.status());assertEquals("jsatdecode.demod.timing_psk",r.providerId());assertEquals(512,r.symbols().size());assertEquals(8,r.symbols().getFirst().inputSampleIndex());
  int invert=(r.symbols().getFirst().soft0()>0?0:1)^bits[0];for(int i=0;i<512;i++)assertEquals(bits[i],(r.symbols().get(i).soft0()>0?0:1)^invert);
 }
 @Test void nonintegerSamplesPerSymbolIsExplicitlyUnsupported() {
  float[] iq=new float[8192*2];for(int i=0;i<8192;i++)iq[2*i]=1;
  var cfg=new Configuration(Family.BPSK,8192,500,0,0,2,1,.5);var r=new TimingPskDemodulatorFactory().create(cfg).accept(new ChannelData(iq,0,0,0,8192,1,0,0));
  assertEquals("UNSUPPORTED",r.status());assertTrue(r.symbols().isEmpty());
 }
}
