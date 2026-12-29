package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import static org.junit.jupiter.api.Assertions.*;

class ManagedLiveTrialsTest {
    private static ChannelData block(long index,long generation,int count,int transientSamples) {
        float[] iq=new float[count*2];for(int i=0;i<count;i++){iq[2*i]=index+i*4;iq[2*i+1]=-iq[2*i];}
        return new ChannelData(iq,index,index*1000,generation,2000,4,63,transientSamples);
    }
    @Test void workerFeedsActualScannerBlocksAndReleasesSubscription() {
        var factory=java.util.ServiceLoader.load(SignalScannerFactory.class).findFirst().orElseThrow();
        var received=new java.util.concurrent.CopyOnWriteArrayList<ChannelData>();
        var closed=new java.util.concurrent.atomic.AtomicBoolean();
        var session=new AutomaticTrialFactory.Session() {
            public void update(SignalFeatureFactory.Snapshot evidence) { }
            public boolean requiresEvidence(){return false;}
            public boolean offer(ChannelData data){received.add(data);return true;}
            public String poll(){return null;}
            public String status(){return "active";}
            public void close(){closed.set(true);}
        };
        try(var scanner=factory.open(8192)) {
            scanner.setScanning(false);long id=scanner.openChannel(new SignalScannerFactory.ChannelRequest(1000,600,4,127,1024));
            try(var managed=new ManagedLiveTrials(scanner,new LiveAutomaticTrials(id,session))) {
                for(int block=0;block<4;block++) {
                    long first=(long)block*4096;float[] iq=new float[8192];
                    for(int i=0;i<4096;i++)iq[2*i]=1;
                    assertTrue(scanner.offer(new ComplexSampleBlock(iq,4096,first,Math.round(first*1e9/8192),8192)));
                    int expected=block+1;
                    assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(scanner.load().processedBlocks()<expected && scanner.failure()==null)Thread.sleep(2);});
                }
                assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(received.stream().mapToInt(ChannelData::size).sum()<4096)Thread.sleep(2);});
                assertEquals(0,received.getFirst().firstInputIndex());
                long cursor=0;for(var block:received){assertEquals(cursor,block.firstInputIndex());cursor+=4L*block.size();}
                assertEquals(16384,cursor);
            }
            assertTrue(closed.get());
            try(var replacement=scanner.subscribeChannel(id)){assertFalse(replacement.isClosed());}
        }
    }
    @Test void batchingPreservesSamplesAndNeverBridgesGapsOrGenerations() {
        var batch=new ManagedLiveTrials.Batch();var first=block(100,2,3,2);var second=block(112,2,2,0);
        assertTrue(batch.canAdd(first));batch.add(first);assertTrue(batch.canAdd(second));batch.add(second);
        assertFalse(batch.canAdd(block(124,2,1,0)));assertFalse(batch.canAdd(block(120,3,1,0)));
        assertFalse(batch.canAdd(block(120,2,1,1)));
        var out=batch.take();assertEquals(5,out.size());assertEquals(100,out.firstInputIndex());
        assertEquals(2,out.transientSamples());assertEquals(116,out.i(4));assertEquals(-116,out.q(4));
        assertTrue(batch.canAdd(block(124,2,1,0)));
    }
}
