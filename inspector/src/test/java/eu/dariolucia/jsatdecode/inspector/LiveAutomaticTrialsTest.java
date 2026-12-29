package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LiveAutomaticTrialsTest {
 @Test void overlapAndMissingHistoryAreHandledWithoutDuplicates() {
  var blocks=new ArrayList<SignalScannerFactory.ChannelData>();
  var mock=new AutomaticTrialFactory.Session(){public void update(SignalFeatureFactory.Snapshot s){} public boolean offer(SignalScannerFactory.ChannelData d){blocks.add(d);return true;} public String poll(){return null;} public String status(){return "active";} public void close(){}};
  try(var live=new LiveAutomaticTrials(7,mock)){
   var evidence=new SignalFeatureFactory.Snapshot(7,1,100,0,8192,8,0,0,List.of());
   live.advance(new SignalScannerFactory.ChannelData(new float[16],100,0,1,8192,1,0,0),evidence);
   live.advance(new SignalScannerFactory.ChannelData(new float[16],104,0,1,8192,1,0,0),evidence);
   String status=live.advance(new SignalScannerFactory.ChannelData(new float[16],120,0,1,8192,1,0,0),evidence);
   assertEquals(3,blocks.size());assertEquals(100,blocks.get(0).firstInputIndex());assertEquals(108,blocks.get(1).firstInputIndex());assertEquals(4,blocks.get(1).size());assertEquals(120,blocks.get(2).firstInputIndex());assertTrue(status.contains("missed 8"));
  }
 }
 @Test void syntheticLiveEvidenceProducesTentativeOutput() throws Exception {
  var factory=java.util.ServiceLoader.load(AutomaticTrialFactory.class).findFirst().orElseThrow();
  var providers=java.util.ServiceLoader.load(SignalDemodulatorFactory.class).stream().map(java.util.ServiceLoader.Provider::get)
          .filter(p->p.descriptor().id().equals("jsatdecode.demod.assisted_strobe")).toList();
  assertEquals(1,providers.size());var session=factory.create(7,providers);
  try(var live=new LiveAutomaticTrials(7,session)) {
   var m=List.of(new SignalFeatureFactory.Measurement("combined_rate.1.frequency",512,"Hz",1.0,"synthetic"));
   var h=List.of(new SignalFeatureFactory.Hypothesis("BPSK","CANDIDATE","synthetic"));
   var evidence=new SignalFeatureFactory.Snapshot(7,1,0,0,8192,8192,0,0,List.of(new SignalFeatureFactory.Result("test","CANDIDATE","",m,h)));
   float[] iq=new float[16384];var rng=new java.util.Random(25);float b=1;
   for(int n=0;n<8192;n++){if(n%16==0)b=rng.nextBoolean()?1:-1;iq[2*n]=b;}
   var data=new SignalScannerFactory.ChannelData(iq,0,0,1,8192,1,0,0);
   String status=live.advance(data,evidence);long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
   while(!status.contains("TENTATIVE") && System.nanoTime()<until){Thread.sleep(2);status=live.advance(data,evidence);}
   assertTrue(status.contains("TENTATIVE"),status);assertTrue(status.contains("tentative symbols"),status);
   var observation=live.observation();assertNotNull(observation);assertEquals("jsatdecode.demod.assisted_strobe",observation.output().providerId());
   assertEquals(512,observation.output().symbols().size());assertEquals(512,observation.configuration().symbolRate());
   live.advance(new SignalScannerFactory.ChannelData(new float[2],8195,0,1,8192,1,0,0),evidence);
   assertNull(live.observation(),"A gap clears the previously displayed symbol block");
  }
 }
 @Test void assistedLiveTrialWorksWithoutFeatureSnapshotsAndPreservesParameters() throws Exception {
  var factory=java.util.ServiceLoader.load(AutomaticTrialFactory.class).findFirst().orElseThrow();
  var provider=java.util.ServiceLoader.load(SignalDemodulatorFactory.class).stream().map(java.util.ServiceLoader.Provider::get)
          .filter(p->p.descriptor().id().equals("jsatdecode.demod.residual_pm_tracking_bpsk")).findFirst().orElseThrow();
  var cfg=new SignalDemodulatorFactory.Configuration(SignalDemodulatorFactory.Family.RESIDUAL_CARRIER_PM,8192,512,0,0,7.5,1,.5);
  var params=java.util.Map.of("subcarrier_hz",1024.,"subcarrier_phase_radians",0.);
  try(var live=new LiveAutomaticTrials(7,factory.createAssisted(7,provider,cfg,params))){
   int n=8192;float[] iq=new float[2*n];var random=new java.util.Random(218);int bit=1;
   for(int i=0;i<n;i++){if(i%16==0)bit=random.nextBoolean()?1:-1;double p=.2+.8*bit*Math.cos(2*Math.PI*1024*i/8192+.7);iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);}
   var data=new SignalScannerFactory.ChannelData(iq,1000,0,1,8192,1,0,0);String status=live.advance(data,null);
   long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
   while(live.observation()==null && System.nanoTime()<until){Thread.sleep(2);status=live.advance(data,null);}
   assertTrue(status.contains("TENTATIVE"),status);assertTrue(live.assisted());assertEquals(params,live.parameters());
   assertNotNull(live.observation());assertEquals("jsatdecode.demod.residual_pm_tracking_bpsk",live.observation().output().providerId());
   assertTrue(live.observation().output().symbols().getFirst().inputSampleIndex()>=1000);
  }
 }
 @Test void assistedLivePmTimingProviderStreamsWithoutFeatureSnapshots() throws Exception {
  var factory=java.util.ServiceLoader.load(AutomaticTrialFactory.class).findFirst().orElseThrow();
  var provider=java.util.ServiceLoader.load(SignalDemodulatorFactory.class).stream().map(java.util.ServiceLoader.Provider::get)
          .filter(p->p.descriptor().id().equals("jsatdecode.demod.residual_pm_timing_bpsk")).findFirst().orElseThrow();
  var cfg=new SignalDemodulatorFactory.Configuration(SignalDemodulatorFactory.Family.RESIDUAL_CARRIER_PM,8192,512,0,0,8,1,.5);
  var params=java.util.Map.of("subcarrier_hz",1024.,"subcarrier_phase_radians",0.);
  try(var live=new LiveAutomaticTrials(7,factory.createAssisted(7,provider,cfg,params))){
   int n=8192;float[] iq=new float[2*n];var random=new java.util.Random(221);int bit=1;
   for(int i=0;i<n;i++){if(i%16==0)bit=random.nextBoolean()?1:-1;double p=.2+.8*bit*Math.cos(2*Math.PI*1024.4*i/8192+.7);iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);}
   var data=new SignalScannerFactory.ChannelData(iq,1000,0,1,8192,1,0,0);String status=live.advance(data,null);
   long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
   while(live.observation()==null && System.nanoTime()<until){Thread.sleep(2);status=live.advance(data,null);}
   assertTrue(status.contains("TENTATIVE"),status);assertTrue(live.assisted());assertEquals(params,live.parameters());
   assertNotNull(live.observation());assertEquals("jsatdecode.demod.residual_pm_timing_bpsk",live.observation().output().providerId());
   assertTrue(live.observation().output().explanation().contains("fractional timing tracking"));
  }
 }
}
