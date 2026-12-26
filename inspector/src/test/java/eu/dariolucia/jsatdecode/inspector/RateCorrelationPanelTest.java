package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class RateCorrelationPanelTest {
    @Test void paintsCompleteAndMissingCorrelation() throws Exception {
        var values=new ArrayList<SignalFeatureFactory.Measurement>();
        values.add(new SignalFeatureFactory.Measurement("phase_change_autocorrelation.plot.max_lag",511,"samples",1.0,"measured"));
        for(int i=0;i<32;i++)values.add(new SignalFeatureFactory.Measurement("phase_change_autocorrelation.plot.bin."+
                String.format(Locale.ROOT,"%02d",i),Math.cos(i*.2),"ratio",null,"measured"));
        var result=new SignalFeatureFactory.Result("jsatdecode.rf.rate","OBSERVED","",values,List.of());
        var snapshot=new SignalFeatureFactory.Snapshot(1,0,0,0,8192,4096,0,63,List.of(result));
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new RateCorrelationPanel();panel.setSize(300,140);
            var image=new java.awt.image.BufferedImage(300,140,java.awt.image.BufferedImage.TYPE_INT_RGB);
            panel.apply(snapshot);panel.paint(image.getGraphics());panel.apply(null);panel.paint(image.getGraphics());
        });
    }
}
