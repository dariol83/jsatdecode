package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.util.Locale;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Displays only actual aggregated nonlinear feature spectrum observations. */
final class RateEvidencePanel extends JPanel {
    private static final Color PHASE=new Color(0,105,155), ENVELOPE=new Color(185,100,0);
    private Curve phase, envelope;
    private final boolean frequencyTransitions;
    private final boolean conjugateCyclic;
    private final String providerId;
    private long channel=-1,generation=-1,revision=-1,observedSample=-1,lastSample=-1;
    private boolean held;
    RateEvidencePanel() { this(false); }
    RateEvidencePanel(boolean frequencyTransitions) { this(frequencyTransitions?1:0); }
    RateEvidencePanel(int mode) {
        this.frequencyTransitions=mode==1;this.conjugateCyclic=mode==2;
        this.providerId=conjugateCyclic?"jsatdecode.rf.conjugate_cyclic_rate":frequencyTransitions?"jsatdecode.rf.frequency_transition_rate":"jsatdecode.rf.rate";
        setPreferredSize(new Dimension(275,170));setMinimumSize(new Dimension(240,170));
        setBackground(new Color(246,248,250));
        setToolTipText("Measured feature FFT power in 32 search-range buckets; held plots show their original input sample. Export contains the current window only.");
    }
    void apply(SignalFeatureFactory.Snapshot snapshot) {
        if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("EDT required");
        boolean skipped=snapshot!=null && snapshot.results().stream().anyMatch(r->r.providerId().equals(providerId) && r.status().equals("SKIPPED"));
        if(skipped && (phase!=null || envelope!=null) && snapshot.channelId()==channel && snapshot.generation()==generation
                && snapshot.configurationRevision()==revision && snapshot.firstInputIndex()>lastSample) {
            held=true;lastSample=snapshot.firstInputIndex();repaint();return;
        }
        phase=curve(snapshot,conjugateCyclic?"conjugate_cyclic":frequencyTransitions?"frequency_transition":"phase_change");
        envelope=conjugateCyclic?null:curve(snapshot,frequencyTransitions?"frequency_transition_smooth":"envelope_change");repaint();
        held=false;
        if(snapshot!=null && (phase!=null || envelope!=null)) {
            channel=snapshot.channelId();generation=snapshot.generation();revision=snapshot.configurationRevision();observedSample=snapshot.firstInputIndex();lastSample=observedSample;
        } else {channel=-1;observedSample=-1;lastSample=-1;}
    }
    record Curve(double minimum,double maximum,double[] bins,Double candidate) { }
    static Curve curve(SignalFeatureFactory.Snapshot snapshot,String name) {
        if(snapshot==null)return null;
        String prefix=name+"_spectrum.plot.";double[] bins=new double[32];boolean[] seen=new boolean[32];
        int count=0;Double min=null,max=null,candidate=null;
        for(var result:snapshot.results()) if(result.providerId().equals(name.startsWith("conjugate_cyclic")?"jsatdecode.rf.conjugate_cyclic_rate":name.startsWith("frequency_transition")?"jsatdecode.rf.frequency_transition_rate":"jsatdecode.rf.rate")) {
            for(var m:result.measurements()) {
                if(m.id().equals(prefix+"min")) {if(min!=null)return null;min=m.value();}
                else if(m.id().equals(prefix+"max")) {if(max!=null)return null;max=m.value();}
                else if(m.id().equals(name+"_spectrum.candidate.1"))candidate=m.value();
                else if(m.id().startsWith(prefix+"bin.")) {
                    try {int i=Integer.parseInt(m.id().substring((prefix+"bin.").length()));
                        if(i<0||i>=32||seen[i]||m.value()<0||m.value()>1)return null;
                        bins[i]=m.value();seen[i]=true;count++;
                    } catch(NumberFormatException e) {return null;}
                }
            }
        }
        if(count!=32||min==null||max==null||max<=min)return null;
        return new Curve(min,max,bins,candidate);
    }
    boolean isHeld() { return held; }
    long observedSample() { return observedSample; }
    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        int left=46,right=14,top=38,bottom=30,width=getWidth()-left-right,height=getHeight()-top-bottom;
        if(width<=0||height<=0)return;
        g.setColor(Color.DARK_GRAY);g.drawString(held?"Rate spectra: sample "+observedSample+" (held)":conjugateCyclic?"Conjugate-cyclic spectrum":frequencyTransitions?"Frequency-transition spectra":"Rate-feature spectra (relative)",left,15);
        g.setColor(PHASE);g.drawString(conjugateCyclic?"Conditional cyclic":frequencyTransitions?"Immediate":"Phase changes",left,30);
        if(!conjugateCyclic){g.setColor(ENVELOPE);g.drawString(frequencyTransitions?"Smoothed":"Envelope changes",left+105,30);}
        Curve reference=phase!=null?phase:envelope;
        if(reference==null){g.setColor(Color.DARK_GRAY);g.drawString("Waiting for rate-feature data",left,top+height/2);return;}
        double maxValue=0;
        for(Curve c:new Curve[]{phase,envelope})if(c!=null)for(double v:c.bins())maxValue=Math.max(maxValue,v);
        g.setColor(new Color(215,222,228));g.drawRect(left,top,width,height);
        if(maxValue>0) {
            drawCurve(g,phase,PHASE,reference,maxValue,left,top,width,height);
            drawCurve(g,envelope,ENVELOPE,reference,maxValue,left,top,width,height);
        }
        g.setColor(Color.DARK_GRAY);g.drawString(String.format(Locale.ROOT,"%.0f%%",maxValue*100),4,top+10);
        g.drawString(String.format(Locale.ROOT,"%.0f Hz",reference.minimum()),left,top+height+15);
        String end=String.format(Locale.ROOT,"%.0f Hz",reference.maximum());
        g.drawString(end,left+width-g.getFontMetrics().stringWidth(end),top+height+15);
    }
    private static void drawCurve(Graphics g,Curve curve,Color color,Curve reference,double maxValue,int left,int top,int width,int height) {
        if(curve==null || curve.minimum()!=reference.minimum() || curve.maximum()!=reference.maximum())return;
        g.setColor(color);
        for(int i=1;i<curve.bins().length;i++) {
            int x0=left+(2*i-1)*width/64,x1=left+(2*i+1)*width/64;
            int y0=top+height-(int)Math.round(height*curve.bins()[i-1]/maxValue);
            int y1=top+height-(int)Math.round(height*curve.bins()[i]/maxValue);
            g.drawLine(x0,y0,x1,y1);
        }
        if(curve.candidate()!=null && curve.candidate()>=curve.minimum() && curve.candidate()<=curve.maximum()) {
            int x=left+(int)Math.round((curve.candidate()-curve.minimum())/(curve.maximum()-curve.minimum())*width);
            for(int y=top;y<top+height;y+=6)g.drawLine(x,y,x,Math.min(y+2,top+height));
        }
    }
}
