package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import javax.swing.JPanel;

/** Bounded display of the actual tentative normalised symbol values. */
final class TrialConstellationPanel extends JPanel {
    private Output output;
    TrialConstellationPanel(Output output) {
        this.output=output;setPreferredSize(new Dimension(560,180));
        setToolTipText("Tentative symbol coordinates use provider-defined units; a real demodulator may report Q=0. OQPSK I and Q were sampled half a symbol apart. At most 4096 points are drawn.");
    }
    void apply(Output output) { this.output=output; repaint(); }
    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);int left=40,top=24,w=getWidth()-56,h=getHeight()-40;
        if(w<=0||h<=0)return;
        g.setColor(Color.DARK_GRAY);g.drawString("Tentative symbols (provider units)",left,16);
        g.setColor(Color.LIGHT_GRAY);g.drawRect(left,top,w,h);g.drawLine(left+w/2,top,left+w/2,top+h);g.drawLine(left,top+h/2,left+w,top+h/2);
        if(output==null || output.symbols().isEmpty())return;
        int stride=Math.max(1,(output.symbols().size()+4095)/4096);double max=1;
        for(int i=0;i<output.symbols().size();i+=stride){var s=output.symbols().get(i);max=Math.max(max,Math.max(Math.abs(s.i()),Math.abs(s.q())));}
        g.setColor(new Color(0,105,155));
        for(int i=0;i<output.symbols().size();i+=stride){var s=output.symbols().get(i);int x=left+(int)Math.round((s.i()/max+1)*w/2),y=top+(int)Math.round((1-s.q()/max)*h/2);g.fillRect(x-1,y-1,3,3);}
    }
}
