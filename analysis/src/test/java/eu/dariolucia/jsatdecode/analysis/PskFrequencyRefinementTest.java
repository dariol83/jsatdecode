package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PskFrequencyRefinementTest {
 @Test void offBinCarrierStaysCoherentAcrossThreeBlocks() {
  for(double frequency:new double[]{64.21,-71.22}) {
   int n=8192,fs=8192;float[] iq=new float[n*3*2];int[] bits=new int[1536];var rng=new Random(41072);
   for(int i=0;i<n*3;i++){int s=i/16;if(i%16==0)bits[s]=rng.nextBoolean()?1:0;double p=2*Math.PI*frequency*i/fs+.41,a=bits[s]==0?1:-1;iq[2*i]=(float)(a*Math.cos(p));iq[2*i+1]=(float)(a*Math.sin(p));}
   var cfg=new Configuration(Family.BPSK,fs,512,frequency-4,0,8,1,.5);var trial=new CoarsePskDemodulatorFactory().create(cfg);int invert=-1,count=0;
   for(int block=0;block<3;block++){float[] part=java.util.Arrays.copyOfRange(iq,block*n*2,(block+1)*n*2);var out=trial.accept(new ChannelData(part,block*n,block*1000000000L,1,fs,1,0,0));assertEquals("TENTATIVE",out.status());
    for(var sym:out.symbols()){int bit=sym.soft0()>0?0:1;if(invert<0)invert=bit^bits[count];assertEquals(bits[count],bit^invert,"frequency "+frequency+" symbol "+count);count++;}}
   assertEquals(bits.length,count);
  }
 }
}
