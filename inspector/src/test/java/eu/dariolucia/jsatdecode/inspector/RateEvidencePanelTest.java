package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RateEvidencePanelTest {
    private static SignalFeatureFactory.Snapshot sample(int count) {
        var measurements=new ArrayList<SignalFeatureFactory.Measurement>();
        measurements.add(new SignalFeatureFactory.Measurement("phase_change_spectrum.plot.min",100,"Hz",1.0,"measured"));
        measurements.add(new SignalFeatureFactory.Measurement("phase_change_spectrum.plot.max",1100,"Hz",1.0,"measured"));
        measurements.add(new SignalFeatureFactory.Measurement("phase_change_spectrum.candidate.1",512,"Hz",1.0,"measured"));
        for(int i=0;i<count;i++)measurements.add(new SignalFeatureFactory.Measurement(
                "phase_change_spectrum.plot.bin."+String.format(Locale.ROOT,"%02d",i),i==12?1:0,"fraction",null,"measured"));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.rate","CANDIDATE","",measurements,List.of());
        return new SignalFeatureFactory.Snapshot(1,0,0,0,8192,4096,0,63,List.of(result));
    }
    @Test void drawsOnlyCompleteMeasuredSpectra() throws Exception {
        assertNull(RateEvidencePanel.curve(null,"phase_change"));
        assertNull(RateEvidencePanel.curve(sample(31),"phase_change"));
        var curve=RateEvidencePanel.curve(sample(32),"phase_change");
        assertNotNull(curve);assertEquals(1,curve.bins()[12]);assertEquals(512,curve.candidate());
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateEvidencePanel();panel.setSize(300,170);panel.apply(sample(32));
            var image=new java.awt.image.BufferedImage(300,170,java.awt.image.BufferedImage.TYPE_INT_RGB);
            panel.paint(image.getGraphics());panel.apply(null);panel.paint(image.getGraphics());
        });
    }
    private static SignalFeatureFactory.Snapshot at(long channel,long generation,long index,long revision,SignalFeatureFactory.Result result) {
        return new SignalFeatureFactory.Snapshot(channel,generation,index,0,8192,4096,0,63,
                SignalFeatureFactory.RateSearch.automatic(),revision,List.of(result));
    }
    @Test void heldSpectrumKeepsOriginalProvenanceOnlyForMatchingNewerWindow() throws Exception {
        var measured=sample(32).results().get(0);
        var skipped=new SignalFeatureFactory.Result("jsatdecode.rf.rate","SKIPPED","",List.of(),List.of());
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateEvidencePanel();
            panel.apply(at(1,2,123,3,measured));
            panel.apply(at(1,2,456,3,skipped));
            assertTrue(panel.isHeld());assertEquals(123,panel.observedSample());
            panel.apply(at(1,2,300,3,skipped));assertFalse(panel.isHeld());assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(at(1,3,456,3,skipped));assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(at(1,2,456,4,skipped));assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(at(2,2,456,3,skipped));assertEquals(-1,panel.observedSample());
            panel.apply(at(1,2,123,3,measured));panel.apply(null);assertEquals(-1,panel.observedSample());
        });
    }

    @Test void frequencyTransitionPlotKeepsOnlyItsOwnProviderHistory() throws Exception {
        var m=new ArrayList<SignalFeatureFactory.Measurement>();
        m.add(new SignalFeatureFactory.Measurement("frequency_transition_spectrum.plot.min",100,"Hz",1.0,"measured"));
        m.add(new SignalFeatureFactory.Measurement("frequency_transition_spectrum.plot.max",1100,"Hz",1.0,"measured"));
        for(int i=0;i<32;i++)m.add(new SignalFeatureFactory.Measurement("frequency_transition_spectrum.plot.bin."+
                String.format(Locale.ROOT,"%02d",i),i==12?1:0,"fraction",null,"measured"));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","CANDIDATE","",m,List.of());
        var skipped=new SignalFeatureFactory.Result("jsatdecode.rf.frequency_transition_rate","SKIPPED","",List.of(),List.of());
        assertNotNull(RateEvidencePanel.curve(at(1,2,123,3,result),"frequency_transition"));
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateEvidencePanel(true);panel.setSize(300,170);panel.apply(at(1,2,123,3,result));
            panel.apply(at(1,2,456,3,skipped));assertTrue(panel.isHeld());assertEquals(123,panel.observedSample());
            panel.apply(at(1,3,789,3,skipped));assertEquals(-1,panel.observedSample());
        });
    }

    @Test void conjugateCyclicPlotUsesItsOwnProvider() throws Exception {
        var m=new ArrayList<SignalFeatureFactory.Measurement>();
        m.add(new SignalFeatureFactory.Measurement("conjugate_cyclic_spectrum.plot.min",100,"Hz",1.0,"measured"));
        m.add(new SignalFeatureFactory.Measurement("conjugate_cyclic_spectrum.plot.max",1100,"Hz",1.0,"measured"));
        for(int i=0;i<32;i++)m.add(new SignalFeatureFactory.Measurement("conjugate_cyclic_spectrum.plot.bin."+
                String.format(Locale.ROOT,"%02d",i),i==12?1:0,"fraction",null,"measured"));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.conjugate_cyclic_rate","CANDIDATE","",m,List.of());
        var skipped=new SignalFeatureFactory.Result("jsatdecode.rf.conjugate_cyclic_rate","SKIPPED","",List.of(),List.of());
        assertNotNull(RateEvidencePanel.curve(at(1,2,123,3,result),"conjugate_cyclic"));
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateEvidencePanel(2);panel.setSize(300,170);panel.apply(at(1,2,123,3,result));
            panel.apply(at(1,2,456,3,skipped));assertTrue(panel.isHeld());assertEquals(123,panel.observedSample());
            panel.apply(at(2,2,789,3,skipped));assertEquals(-1,panel.observedSample());
        });
    }

}
