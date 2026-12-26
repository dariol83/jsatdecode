package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.util.Locale;

/** EDT-owned visualization of measured wrapped phase-increment histogram bins. */
final class FrequencyDeviationPanel extends JPanel {
    private double[] bins;
    private double sampleRate;

    FrequencyDeviationPanel() {
        setPreferredSize(new Dimension(275, 150));
        setMinimumSize(new Dimension(240, 150));
        setBackground(new Color(246, 248, 250));
        setToolTipText("Relative instantaneous phase-step frequency, wrapped to ±sample rate/2. Not a recovered symbol constellation.");
    }

    void apply(SignalFeatureFactory.Snapshot snapshot) {
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("EDT required");
        bins = histogram(snapshot);
        sampleRate = snapshot == null ? 0 : snapshot.sampleRate();
        repaint();
    }

    /** Returns all 64 supplied bins or null if the observation is incomplete. */
    static double[] histogram(SignalFeatureFactory.Snapshot snapshot) {
        if (snapshot == null) return null;
        double[] values = new double[64]; boolean[] seen = new boolean[64]; int count = 0;
        for (var result : snapshot.results()) {
            if (!result.providerId().equals("jsatdecode.rf.quality")) continue;
            for (var m : result.measurements()) {
                String prefix = "frequency_deviation.bin.";
                if (!m.id().startsWith(prefix)) continue;
                try {
                    int index = Integer.parseInt(m.id().substring(prefix.length()));
                    if (index < 0 || index >= values.length || seen[index] || m.value() < 0 || m.value() > 1) return null;
                    values[index] = m.value(); seen[index] = true; count++;
                } catch (NumberFormatException e) { return null; }
            }
        }
        return count == values.length ? values : null;
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        int left=45, right=15, top=24, bottom=35, width=getWidth()-left-right, height=getHeight()-top-bottom;
        if(width<=0 || height<=0)return;
        g.setColor(Color.DARK_GRAY);g.drawString("Phase-step frequency distribution",left,16);
        if(bins==null) {g.drawString("Waiting for valid phase increments",left,top+height/2);return;}
        double maximum=0;for(double value:bins)maximum=Math.max(maximum,value);
        g.setColor(new Color(215,222,228));g.drawRect(left,top,width,height);
        if(maximum>0)for(int i=0;i<bins.length;i++) {
            int x0=left+i*width/bins.length,x1=left+(i+1)*width/bins.length;
            int bar=(int)Math.round(height*bins[i]/maximum);
            g.setColor(new Color(0,118,160));g.fillRect(x0,top+height-bar,Math.max(1,x1-x0),bar);
        }
        g.setColor(Color.DARK_GRAY);
        g.drawString(String.format(Locale.ROOT,"%.1f%%",maximum*100),4,top+10);
        g.drawString(String.format(Locale.ROOT,"%.0f Hz",-sampleRate/2),left,top+height+15);
        String end=String.format(Locale.ROOT,"+%.0f Hz",sampleRate/2);
        g.drawString(end,left+width-g.getFontMetrics().stringWidth(end),top+height+15);
        g.drawString("relative to circular mean",left+(width-g.getFontMetrics().stringWidth("relative to circular mean"))/2,getHeight()-4);
    }
}
