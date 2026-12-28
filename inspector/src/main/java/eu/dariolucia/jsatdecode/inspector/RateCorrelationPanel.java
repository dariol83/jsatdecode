package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Display of measured, uniformly sampled linear phase-change correlation. */
final class RateCorrelationPanel extends JPanel {
    private double[] values;
    private final boolean frequencyTransitions;
    private final String providerId, feature;
    private double maxLag;
    private Double candidateLag;
    private long channel=-1,generation=-1,revision=-1,observedSample=-1,lastSample=-1;
    private boolean held;
    RateCorrelationPanel() { this(false); }
    RateCorrelationPanel(boolean frequencyTransitions) {
        this.frequencyTransitions=frequencyTransitions;
        providerId=frequencyTransitions?"jsatdecode.rf.frequency_transition_rate":"jsatdecode.rf.rate";
        feature=frequencyTransitions?"frequency_transition_smooth":"phase_change";
        setPreferredSize(new Dimension(275,140));setMinimumSize(new Dimension(240,140));
        setToolTipText("Linear correlation of "+(frequencyTransitions?"smoothed frequency transitions":"phase changes")+"; held plots show their original input sample. Export contains the current window only. The dotted marker is an observed candidate lag; peaks between the 32 displayed samples may be missed.");
    }
    void apply(SignalFeatureFactory.Snapshot snapshot) {
        if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("EDT required");
        boolean skipped=snapshot!=null && snapshot.results().stream().anyMatch(r->r.providerId().equals(providerId) && r.status().equals("SKIPPED"));
        if(skipped && values!=null && snapshot.channelId()==channel && snapshot.generation()==generation
                && snapshot.configurationRevision()==revision && snapshot.firstInputIndex()>lastSample) {
            held=true;lastSample=snapshot.firstInputIndex();repaint();return;
        }
        values=null;maxLag=0;candidateLag=null;
        if(snapshot!=null)for(var result:snapshot.results())if(result.providerId().equals(providerId)) {
            double[] data=new double[32];boolean[] seen=new boolean[32];int count=0;double max=0;
            for(var m:result.measurements()) {
                if(m.id().equals(feature+"_autocorrelation.plot.max_lag"))max=m.value();
                if(m.id().equals(feature+"_autocorrelation.candidate.1") && m.value()>0)candidateLag=snapshot.sampleRate()/m.value();
                String prefix=feature+"_autocorrelation.plot.bin.";
                if(m.id().startsWith(prefix))try {
                    int i=Integer.parseInt(m.id().substring(prefix.length()));
                    if(i>=0&&i<32&&!seen[i]&&Math.abs(m.value())<=1.00001){data[i]=m.value();seen[i]=true;count++;}
                } catch(NumberFormatException ignored) { }
            }
            if(count==32&&max>1){values=data;maxLag=max;}
        }
        held=false;
        if(snapshot!=null && values!=null) {
            channel=snapshot.channelId();generation=snapshot.generation();revision=snapshot.configurationRevision();observedSample=snapshot.firstInputIndex();lastSample=observedSample;
        } else {channel=-1;observedSample=-1;lastSample=-1;}
        repaint();
    }
    boolean isHeld() { return held; }
    long observedSample() { return observedSample; }
    Double candidateLag() { return candidateLag; }
    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);int left=42,top=25,width=getWidth()-56,height=getHeight()-50;
        if(width<=0||height<=0)return;
        g.setColor(Color.DARK_GRAY);g.drawString(held?"Correlation: sample "+observedSample+" (held)":frequencyTransitions?"Frequency-transition correlation":"Phase-change correlation",left,16);
        if(values==null){g.drawString("Waiting for correlation data",left,top+height/2);return;}
        g.setColor(Color.LIGHT_GRAY);g.drawRect(left,top,width,height);g.drawLine(left,top+height/2,left+width,top+height/2);
        g.setColor(new Color(0,105,155));
        for(int i=1;i<32;i++)g.drawLine(left+(i-1)*width/31,top+height/2-(int)(values[i-1]*height/2),
                left+i*width/31,top+height/2-(int)(values[i]*height/2));
        if(candidateLag!=null && candidateLag>=1 && candidateLag<=maxLag) {
            int x=left+(int)Math.round((candidateLag-1)/(maxLag-1)*width);
            g.setColor(new Color(175,70,0));for(int y=top;y<top+height;y+=6)g.drawLine(x,y,x,Math.min(y+2,top+height));
        }
        g.setColor(Color.DARK_GRAY);g.drawString("1",left,top+height+15);
        String end=String.format(java.util.Locale.ROOT,"%.0f samples",maxLag);
        g.drawString(end,left+width-g.getFontMetrics().stringWidth(end),top+height+15);
    }
}
