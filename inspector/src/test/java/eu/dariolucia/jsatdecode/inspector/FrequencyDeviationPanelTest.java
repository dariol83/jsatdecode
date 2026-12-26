package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrequencyDeviationPanelTest {
    private static SignalFeatureFactory.Snapshot snapshot(int count) {
        var values=new ArrayList<SignalFeatureFactory.Measurement>();
        for(int i=0;i<count;i++)values.add(new SignalFeatureFactory.Measurement(
                "frequency_deviation.bin."+String.format(java.util.Locale.ROOT,"%02d",i),i==24?.4:0,"fraction",null,"measured"));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.quality","OBSERVED","",values,List.of());
        return new SignalFeatureFactory.Snapshot(1,0,0,0,8192,4096,0,63,List.of(result));
    }
    @Test void onlyCompleteMeasuredHistogramsAreDisplayed() throws Exception {
        assertNull(FrequencyDeviationPanel.histogram(null));
        assertNull(FrequencyDeviationPanel.histogram(snapshot(63)));
        var bins=FrequencyDeviationPanel.histogram(snapshot(64));
        assertNotNull(bins);assertEquals(64,bins.length);assertEquals(.4,bins[24]);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            var panel=new FrequencyDeviationPanel();panel.setSize(300,150);panel.apply(snapshot(64));
            var image=new java.awt.image.BufferedImage(300,150,java.awt.image.BufferedImage.TYPE_INT_RGB);
            panel.paint(image.getGraphics());panel.apply(null);panel.paint(image.getGraphics());
        });
    }
}
