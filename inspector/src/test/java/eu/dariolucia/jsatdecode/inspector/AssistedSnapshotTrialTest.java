package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AssistedSnapshotTrialTest {
    @Test void boundedTailPreservesCoordinatesAndTransientAndClosesTrial() {
        final ChannelData[] seen={null};final boolean[] closed={false};
        SignalDemodulatorFactory factory=new SignalDemodulatorFactory(){
            public Descriptor descriptor(){return new Descriptor("fixture","1",1,List.of(Family.BPSK),"fixture");}
            public Trial create(Configuration c){return new Trial(){
                public Output accept(ChannelData d){seen[0]=d;return new Output("fixture",Family.BPSK,"ACQUIRING","fixture",d.generation(),d.delayInputSamples(),d.decimation(),true,List.of());}
                public void reset(){}public void close(){closed[0]=true;}
            };}
        };
        var cfg=new Configuration(Family.BPSK,10000,500,0,0,10,1,.5);
        var input=new ChannelData(new float[140000],100,1000000000L,7,10000,4,12,5000);
        AssistedSnapshotTrial.run(factory,cfg,input);
        assertEquals(65536,seen[0].size());assertEquals(100+4464*4,seen[0].firstInputIndex());
        assertEquals(1000000000L+4464*100000L,seen[0].timestampNanos());assertEquals(536,seen[0].transientSamples());assertTrue(closed[0]);
    }
}
