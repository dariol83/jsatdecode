package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DecisionAxisQualityTest {
    @Test void perfectAndDistortedAxesProduceDifferentDispersion() {
        var perfect=new DecisionAxisQuality();var distorted=new DecisionAxisQuality();
        for(int i=0;i<100;i++) {
            perfect.add(Family.QPSK,new Symbol(i,0,i%2==0?2:-2,i%3==0?2:-2,0.0,0.0));
            distorted.add(Family.QPSK,new Symbol(i,0,i%2==0?1:3,i%3==0?1:3,0.0,0.0));
        }
        assertEquals(0,perfect.dispersion(),1e-10);assertTrue(distorted.dispersion()>.25);
        assertNull(new DecisionAxisQuality().dispersion());
    }
}
