package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StandardAutomaticTrialFactoryTest {
    @Test void providerResetWithoutSymbolsClearsPreviousObservation() throws Exception {
        SignalDemodulatorFactory factory=new SignalDemodulatorFactory(){
            public Descriptor descriptor(){return new Descriptor("reset-fixture","1",SPI_VERSION,List.of(Family.BPSK),"fixture");}
            public Trial create(Configuration configuration){return new Trial(){
                int calls;
                public Output accept(ChannelData data){
                    calls++;
                    return new Output("reset-fixture",Family.BPSK,calls==1?"TENTATIVE":"ACQUIRING","fixture",data.generation(),0,1,true,
                            calls==1?List.of(new Symbol(data.firstInputIndex(),0,1,0,1,null)):List.of());
                }
                public void reset() { }
            };}
        };
        var measurement=List.of(new SignalFeatureFactory.Measurement("combined_rate.1.frequency",512,"Hz",1.0,"fixture"));
        var hypotheses=List.of(new SignalFeatureFactory.Hypothesis("BPSK","CANDIDATE","fixture"));
        var evidence=new SignalFeatureFactory.Snapshot(1,1,0,0,8192,1024,0,0,List.of(new SignalFeatureFactory.Result("test","CANDIDATE","",measurement,hypotheses)));
        try(var session=new StandardAutomaticTrialFactory().create(1,List.of(factory))){
            session.update(evidence);assertTrue(session.offer(new ChannelData(new float[2048],0,0,1,8192,1,0,0)));
            assertNotNull(poll(session));assertNotNull(session.latestObservation());
            assertTrue(session.offer(new ChannelData(new float[2048],1024,0,1,8192,1,0,0)));
            assertNotNull(poll(session));assertNull(session.latestObservation());
        }
    }
    private static String poll(eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Session session)throws Exception{
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);String event;
        while((event=session.poll())==null && System.nanoTime()<until)Thread.sleep(2);
        return event;
    }
}
