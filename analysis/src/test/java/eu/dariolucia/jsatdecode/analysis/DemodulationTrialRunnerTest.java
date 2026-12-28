package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DemodulationTrialRunnerTest {
 private static Configuration cfg(){return new Configuration(Family.BPSK,8192,512,0,0,8,1,.5);}
 private static ChannelData block(long index,long generation){float[] iq=new float[2048];for(int i=0;i<1024;i++)iq[2*i]=(i/16)%2==0?1:-1;return new ChannelData(iq,index,index*1000,generation,8192,1,0,0);}
 private static DemodulationTrialRunner.Event await(DemodulationTrialRunner r) throws Exception {long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(System.nanoTime()<end){var e=r.poll();if(e!=null)return e;Thread.sleep(5);}fail("Missing result");return null;}
 @Test void streamsIndependentSyntheticTrialsAndCancellation() throws Exception {
  try(var r=new DemodulationTrialRunner()){
   long a=r.add(new AssistedDemodulatorFactory(),cfg()),b=r.add(new AssistedDemodulatorFactory(),cfg());assertTrue(r.offer(block(0,1)));
   var x=await(r);var y=await(r);assertEquals(a,x.trialId());assertEquals(b,y.trialId());assertEquals(64,x.output().symbols().size());assertEquals(x.output().symbols(),y.output().symbols());
   assertTrue(r.cancel(a));assertTrue(r.offer(block(1024,1)));var z=await(r);assertEquals(b,z.trialId());assertEquals(1032,z.output().symbols().getFirst().inputSampleIndex());
   assertTrue(r.offer(block(4096,2)));var reset=await(r);assertEquals(2,reset.generation());assertTrue(reset.output().reset());assertFalse(r.offer(block(5120,1)));
  }
 }
 @Test void overloadIsBoundedAndProviderFailuresAreIsolated() throws Exception {
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
  SignalDemodulatorFactory bad=new SignalDemodulatorFactory(){public Descriptor descriptor(){return new Descriptor("fixture","1",1,List.of(Family.BPSK),"fixture");}
   public Trial create(Configuration c){return new Trial(){public Output accept(ChannelData d){entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}throw new IllegalStateException("fixture failure");}public void reset(){}};}};
  try(var r=new DemodulationTrialRunner()){
   long fail=r.add(bad,cfg()),good=r.add(new AssistedDemodulatorFactory(),cfg());assertTrue(r.offer(block(0,1)));assertTrue(entered.await(5,TimeUnit.SECONDS));
   assertTrue(r.offer(block(1024,1)));assertTrue(r.offer(block(2048,1)));assertFalse(r.offer(block(3072,1)));assertEquals(1,r.droppedInputBlocks());release.countDown();
   var a=await(r);var b=await(r);assertEquals(fail,a.trialId());assertNotNull(a.failure());assertEquals(good,b.trialId());assertNotNull(b.output());
  }finally{release.countDown();}
 }
 @Test void newGenerationSuppressesInFlightStaleOutputAndResetsProvider() throws Exception {
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var resets=new java.util.concurrent.atomic.AtomicInteger();
  SignalDemodulatorFactory slow=new SignalDemodulatorFactory(){public Descriptor descriptor(){return new Descriptor("slow","1",1,List.of(Family.BPSK),"fixture");}
   public Trial create(Configuration c){return new Trial(){public Output accept(ChannelData d){if(d.generation()==1){entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}}
    return new Output("slow",Family.BPSK,"TENTATIVE","fixture",d.generation(),0,1,false,List.of());}public void reset(){resets.incrementAndGet();}};}};
  try(var r=new DemodulationTrialRunner()){
   r.add(slow,cfg());assertTrue(r.offer(block(0,1)));assertTrue(entered.await(5,TimeUnit.SECONDS));assertTrue(r.offer(block(0,2)));release.countDown();
   var event=await(r);assertEquals(2,event.generation());assertEquals(1,resets.get());assertNull(r.poll());
  }finally{release.countDown();}
 }
 @Test void runnerResetsOnGapAndRejectsDuplicateBlock() throws Exception {
  var resets=new java.util.concurrent.atomic.AtomicInteger();
  SignalDemodulatorFactory spy=new SignalDemodulatorFactory(){public Descriptor descriptor(){return new Descriptor("spy","1",1,List.of(Family.BPSK),"fixture");}
   public Trial create(Configuration c){return new Trial(){public Output accept(ChannelData d){return new Output("spy",Family.BPSK,"TENTATIVE","fixture",d.generation(),0,1,false,List.of());}public void reset(){resets.incrementAndGet();}};}};
  try(var r=new DemodulationTrialRunner()){
   r.add(spy,cfg());assertTrue(r.offer(block(0,1)));await(r);assertTrue(r.offer(block(0,1)));assertEquals("OVERLAP",await(r).output().status());
   assertTrue(r.offer(block(2048,1)));await(r);assertEquals(1,resets.get());
  }
 }

}
