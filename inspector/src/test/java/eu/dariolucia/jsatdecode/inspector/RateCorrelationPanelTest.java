package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RateCorrelationPanelTest {
    @Test void paintsCompleteAndMissingCorrelation() throws Exception {
        var values=new ArrayList<SignalFeatureFactory.Measurement>();
        values.add(new SignalFeatureFactory.Measurement("phase_change_autocorrelation.plot.max_lag",511,"samples",1.0,"measured"));
        values.add(new SignalFeatureFactory.Measurement("phase_change_autocorrelation.candidate.1",128,"Hz",1.0,"measured"));
        for(int i=0;i<32;i++)values.add(new SignalFeatureFactory.Measurement("phase_change_autocorrelation.plot.bin."+
                String.format(Locale.ROOT,"%02d",i),Math.cos(i*.2),"ratio",null,"measured"));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.rate","OBSERVED","",values,List.of());
        var snapshot=new SignalFeatureFactory.Snapshot(1,0,0,0,8192,4096,0,63,List.of(result));
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateCorrelationPanel();panel.setSize(300,140);
            var image=new java.awt.image.BufferedImage(300,140,java.awt.image.BufferedImage.TYPE_INT_RGB);
            panel.apply(snapshot);assertEquals(64,panel.candidateLag());panel.paint(image.getGraphics());panel.apply(null);assertNull(panel.candidateLag());panel.paint(image.getGraphics());
        });
    }
    private static SignalFeatureFactory.Snapshot at(long channel,long generation,long index,long revision,SignalFeatureFactory.Result result) {
        return new SignalFeatureFactory.Snapshot(channel,generation,index,0,8192,4096,0,63,
                SignalFeatureFactory.RateSearch.automatic(),revision,List.of(result));
    }
    @Test void heldCorrelationKeepsOriginalProvenanceOnlyForMatchingNewerWindow() throws Exception {
        var values=new ArrayList<SignalFeatureFactory.Measurement>();
        values.add(new SignalFeatureFactory.Measurement("phase_change_autocorrelation.plot.max_lag",511,"samples",1.0,"measured"));
        for(int i=0;i<32;i++)values.add(new SignalFeatureFactory.Measurement("phase_change_autocorrelation.plot.bin."+
                String.format(Locale.ROOT,"%02d",i),Math.cos(i*.2),"ratio",null,"measured"));
        var measured=new SignalFeatureFactory.Result("jsatdecode.rf.rate","OBSERVED","",values,List.of());
        var skipped=new SignalFeatureFactory.Result("jsatdecode.rf.rate","SKIPPED","",List.of(),List.of());
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateCorrelationPanel();
            panel.apply(at(1,2,123,3,measured));panel.apply(at(1,2,456,3,skipped));
            assertTrue(panel.isHeld());assertEquals(123,panel.observedSample());
            panel.apply(at(1,2,300,3,skipped));assertFalse(panel.isHeld());assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(at(1,3,456,3,skipped));assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(at(1,2,456,4,skipped));assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(at(2,2,456,3,skipped));assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(null);assertEquals(-1,panel.observedSample());
        });
    }

    @Test void frequencyTransitionCorrelationUsesProviderProvenance() throws Exception {
        var values=new ArrayList<SignalFeatureFactory.Measurement>();
        values.add(new SignalFeatureFactory.Measurement("frequency_transition_smooth_autocorrelation.plot.max_lag",511,"samples",1.0,"measured"));
        for(int i=0;i<32;i++)values.add(new SignalFeatureFactory.Measurement("frequency_transition_smooth_autocorrelation.plot.bin."+
                String.format(Locale.ROOT,"%02d",i),Math.cos(i*.2),"ratio",null,"measured"));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","CANDIDATE","",values,List.of());
        var skipped=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","SKIPPED","",List.of(),List.of());
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateCorrelationPanel(true);panel.setSize(300,140);panel.apply(at(1,2,123,3,result));
            panel.apply(at(1,2,456,3,skipped));assertTrue(panel.isHeld());assertEquals(123,panel.observedSample());
            panel.apply(at(1,2,789,4,skipped));assertEquals(-1,panel.observedSample());
        });
    }

}
