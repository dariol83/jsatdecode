package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class GardnerPskTest {
 @Test void tracksSlowClockDriftAcrossBlocks() {
  int count=180000; double actualPeriod=8.008, offset=1.35; int[] bits=new int[23000];var random=new java.util.Random(124);for(int i=0;i<bits.length;i++)bits[i]=random.nextBoolean()?1:-1;
  float[] iq=new float[count*2];for(int n=0;n<count;n++){int index=Math.max(0,(int)Math.floor((n-offset)/actualPeriod));iq[2*n]=bits[index];}
  var trial=new GardnerPskDemodulatorFactory().create(new Configuration(Family.BPSK,8192,1024,0,0,5.35,1,.5));
  int errors=0,scored=0,previous=-1; double timingError=0; long last=-1;
  for(int first=0;first<count;first+=10000){int end=Math.min(count,first+10000);float[] block=java.util.Arrays.copyOfRange(iq,2*first,2*end);
   var out=trial.accept(new ChannelData(block,first,0,1,8192,1,0,0));
   for(var z:out.symbols()){assertTrue(z.inputSampleIndex()>last);last=z.inputSampleIndex();if(z.inputSampleIndex()<16000)continue;
    int idx=(int)Math.floor((z.inputSampleIndex()+z.fractionalInputSamples()-offset)/actualPeriod);if(idx>=0 && idx<bits.length){if(previous>=0)assertEquals(previous+1,idx); previous=idx; timingError+=Math.abs((z.inputSampleIndex()+z.fractionalInputSamples()-offset)/actualPeriod-idx-.5); if((z.soft0()>=0?1:-1)!=bits[idx])errors++;scored++;}}
  }
  assertTrue(scored>20000);assertTrue(timingError/scored<.2,"mean timing error="+timingError/scored);assertTrue(errors<100,"errors="+errors+" scored="+scored);
 }
 @Test void qpskPartitioningIsIdenticalAndGapResets() {
  int count=16000,sps=8;float[] iq=new float[count*2];var rng=new java.util.Random(513);float i=1,q=1;
  for(int n=0;n<count;n++){if(n%sps==0){i=rng.nextBoolean()?1:-1;q=rng.nextBoolean()?1:-1;}iq[2*n]=i;iq[2*n+1]=q;}
  var cfg=new Configuration(Family.QPSK,8192,1024,0,0,4,1,.5);var factory=new GardnerPskDemodulatorFactory();
  var one=factory.create(cfg).accept(new ChannelData(iq,0,0,1,8192,1,0,0)).symbols();
  var trial=factory.create(cfg);var split=new java.util.ArrayList<Symbol>();
  for(int first=0;first<count;first+=1000){var block=java.util.Arrays.copyOfRange(iq,first*2,(first+1000)*2);split.addAll(trial.accept(new ChannelData(block,first,0,1,8192,1,0,0)).symbols());}
  assertEquals(one,split);
  var after=trial.accept(new ChannelData(java.util.Arrays.copyOf(iq,2000),count+500,0,1,8192,1,0,0));assertTrue(after.reset());
 }
}
