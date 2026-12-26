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
}
