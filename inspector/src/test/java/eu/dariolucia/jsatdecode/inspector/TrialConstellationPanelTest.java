package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class TrialConstellationPanelTest {
    @Test void drawsActualTentativeSymbol() throws Exception {
        var out=new Output("test",Family.BPSK,"TENTATIVE","fixture",0,0,1,true,List.of(new Symbol(123,0,1,0,1,null)));
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new TrialConstellationPanel(out);panel.setSize(300,180);
            var image=new BufferedImage(300,180,BufferedImage.TYPE_INT_RGB);panel.paint(image.getGraphics());
            // Rightmost point at positive I, zero Q.
            assertEquals(new java.awt.Color(0,105,155).getRGB()&0xffffff,image.getRGB(284,94)&0xffffff);
        });
    }
    @Test void updatesAndClearsLiveOutput() throws Exception {
        var out=new Output("test",Family.BPSK,"TENTATIVE","fixture",0,0,1,true,List.of(new Symbol(123,0,1,0,1,null)));
        javax.swing.SwingUtilities.invokeAndWait(()-> {
            var panel=new TrialConstellationPanel(null);panel.setSize(300,180);
            panel.apply(out);var drawn=new BufferedImage(300,180,BufferedImage.TYPE_INT_RGB);panel.paint(drawn.getGraphics());
            assertEquals(new java.awt.Color(0,105,155).getRGB()&0xffffff,drawn.getRGB(284,94)&0xffffff);
            panel.apply(null);var cleared=new BufferedImage(300,180,BufferedImage.TYPE_INT_RGB);panel.paint(cleared.getGraphics());
            assertNotEquals(new java.awt.Color(0,105,155).getRGB()&0xffffff,cleared.getRGB(284,94)&0xffffff);
        });
    }
}
