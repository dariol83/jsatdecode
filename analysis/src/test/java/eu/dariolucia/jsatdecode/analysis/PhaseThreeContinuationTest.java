package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PhaseThreeContinuationTest {
 @Test void psk8GrayMappingProducesCorrectBits() {
  var c=new Configuration(Family.PSK8,8192,512,0,0,8,1,.5);var t=new AssistedDemodulatorFactory().create(c);float[] iq=new float[8*16*2];
  for(int k=0;k<8;k++)for(int j=0;j<16;j++){int i=k*16+j;iq[2*i]=(float)Math.cos(2*Math.PI*k/8);iq[2*i+1]=(float)Math.sin(2*Math.PI*k/8);}
  var o=t.accept(new ChannelData(iq,0,0,1,8192,1,0,0));assertEquals(8,o.symbols().size());
  for(int k=0;k<8;k++){int gray=k^(k>>1);var z=o.symbols().get(k);for(int b=0;b<3;b++)assertEquals((gray>>(2-b))&1,z.softMetrics().get(b)>=0?0:1);}
 }
 @Test void plannerUsesObservedCandidatesAndBoundedFamilies() {
  var m=List.of(new SignalFeatureFactory.Measurement("combined_rate.1.frequency",512,"Hz",1.0,"fixture"),new SignalFeatureFactory.Measurement("peak.offset",64,"Hz",1.0,"fixture"));
  var hs=List.of(new SignalFeatureFactory.Hypothesis("BPSK","CANDIDATE","fixture"),new SignalFeatureFactory.Hypothesis("QPSK/OQPSK","ALTERNATIVE","fixture"));
  var r=new SignalFeatureFactory.Result("fixture","CANDIDATE","",m,hs);var snap=new SignalFeatureFactory.Snapshot(1,1,0,0,8192,8192,0,0,List.of(r));
  var plans=DemodulationTrialPlanner.plan(snap,List.of(new TimingPskDemodulatorFactory(),new AssistedDemodulatorFactory()));
  assertEquals(3,plans.size());assertEquals("jsatdecode.demod.timing_psk",plans.getFirst().providerId());assertEquals(512,plans.getFirst().configuration().symbolRate());assertEquals(64,plans.getFirst().configuration().carrierOffsetHz());
 }
 @Test void deadlineDoesNotBlockOtherProvider() throws Exception {
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
  SignalDemodulatorFactory hung=new SignalDemodulatorFactory(){public Descriptor descriptor(){return new Descriptor("hung","1",1,List.of(Family.BPSK),"fixture");}
   public Trial create(Configuration c){return new Trial(){public Output accept(ChannelData d){entered.countDown();while(release.getCount()>0)try{release.await();}catch(InterruptedException ignored){}return new Output("hung",Family.BPSK,"TENTATIVE","fixture",d.generation(),0,1,false,List.of());}public void reset(){}};}};
  try(var r=new DemodulationTrialRunner(100)) {var cfg=new Configuration(Family.BPSK,8192,512,0,0,8,1,.5);long a=r.add(hung,cfg),b=r.add(new AssistedDemodulatorFactory(),cfg);float[] iq=new float[2048];for(int i=0;i<1024;i++)iq[2*i]=1;assertTrue(r.offer(new ChannelData(iq,0,0,1,8192,1,0,0)));assertTrue(entered.await(2,TimeUnit.SECONDS));
   long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);DemodulationTrialRunner.Event x=null,y=null;while(System.nanoTime()<until && (x==null||y==null)){var e=r.poll();if(e!=null){if(e.trialId()==a)x=e;if(e.trialId()==b)y=e;}Thread.sleep(2);}assertNotNull(x);assertTrue(x.failure().contains("deadline"));assertNotNull(y);assertNotNull(y.output());assertTrue(r.cancel(a));assertThrows(IllegalStateException.class,()->r.add(new AssistedDemodulatorFactory(),cfg));
  }finally{release.countDown();}
 }
 @Test void carrierLoopTracksResidualOffsetOnSyntheticBpsk() {
  int n=65536;float[] iq=new float[n*2];int[] bits=new int[n/16];var rng=new java.util.Random(811);
  for(int i=0;i<n;i++){int j=i/16;if(i%16==0)bits[j]=rng.nextBoolean()?1:0;double p=2*Math.PI*2*i/8192+.2,a=bits[j]==0?1:-1;iq[2*i]=(float)(a*Math.cos(p));iq[2*i+1]=(float)(a*Math.sin(p));}
  var cfg=new Configuration(Family.BPSK,8192,512,0,0,8,1,.5);var out=new TrackingPskDemodulatorFactory().create(cfg).accept(new ChannelData(iq,0,0,1,8192,1,0,0));
  assertEquals(4096,out.symbols().size());int errors=0;for(int i=512;i<bits.length;i++)if((out.symbols().get(i).soft0()>0?0:1)!=bits[i])errors++;
  assertTrue(Math.min(errors,bits.length-512-errors)<35,"errors="+errors);
 }

 @Test void carrierLoopTracksResidualOffsetOnSyntheticQpsk() {
  int n=65536;float[] iq=new float[n*2];int[] a=new int[n/16],b=new int[n/16];var rng=new java.util.Random(812);
  for(int i=0;i<n;i++){int j=i/16;if(i%16==0){a[j]=rng.nextBoolean()?1:-1;b[j]=rng.nextBoolean()?1:-1;}double p=2*Math.PI*2*i/8192+.2,c=Math.cos(p),d=Math.sin(p);iq[2*i]=(float)((a[j]*c-b[j]*d)/Math.sqrt(2));iq[2*i+1]=(float)((a[j]*d+b[j]*c)/Math.sqrt(2));}
  var cfg=new Configuration(Family.QPSK,8192,512,0,0,8,1,.5);var out=new TrackingPskDemodulatorFactory().create(cfg).accept(new ChannelData(iq,0,0,1,8192,1,0,0));
  int best=Integer.MAX_VALUE;for(int rot=0;rot<4;rot++){int errors=0;for(int i=512;i<a.length;i++){var z=out.symbols().get(i);double x=z.i(),y=z.q();for(int k=0;k<rot;k++){double tmp=x;x=-y;y=tmp;}if((x>0?1:-1)!=a[i])errors++;if((y>0?1:-1)!=b[i])errors++;}best=Math.min(best,errors);}assertTrue(best<72,"errors="+best);
 }

}
