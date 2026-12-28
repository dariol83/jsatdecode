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
  var factory=new eu.dariolucia.jsatdecode.analysis.StandardAutomaticTrialFactory();
  var session=factory.create(7,List.of(new eu.dariolucia.jsatdecode.analysis.AssistedDemodulatorFactory()));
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
  }
 }
}
