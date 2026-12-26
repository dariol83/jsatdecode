package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Short-window energy activity with a low-quantile local baseline. */
public final class ActivityFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.activity", "Energy activity", "1.0", SPI_VERSION,
            512, 8192, "Activity is sampled within one window, not continuous-time duty cycle"); }
    @Override public Analyser create() { return this::analyse; }
    private Result analyse(Input input) {
        var x=input.samples(); int start=x.transientSamples(), blocks=(x.size()-start)/64;
        if (blocks<8) return new Result(descriptor().id(),"INSUFFICIENT","Need eight 64-sample energy windows",List.of(),List.of());
        double[] energy=new double[blocks];
        for(int b=0;b<blocks;b++) for(int k=0;k<64;k++) { int i=start+b*64+k; energy[b]+=((double)x.i(i)*x.i(i)+(double)x.q(i)*x.q(i))/64; }
        double[] sorted=energy.clone(); Arrays.sort(sorted); double baseline=sorted[blocks/5], max=sorted[blocks-1];
        var m=new ArrayList<Measurement>(); m.add(new Measurement("energy.baseline",baseline,"relative power",null,"20th percentile of 64-sample windows"));
        m.add(new Measurement("energy.maximum",max,"relative power",null,"maximum 64-sample mean power"));
        if (!(max>0) || !(max>baseline*4)) return new Result(descriptor().id(),"INCONCLUSIVE","No contrast sufficient to distinguish bursts from continuous activity",m,List.of());
        double on=Math.max(baseline*4,max*0.1), off=on*0.7; boolean active=false; int occupied=0,events=0,first=-1,last=-1;
        for(int b=0;b<blocks;b++) { if(!active && energy[b]>=on){active=true;events++;if(first<0)first=b;} else if(active && energy[b]<off)active=false;
            if(active){occupied++;last=b;} }
        double resolution=64/x.sampleRate();
        m.add(new Measurement("activity.sampled_fraction",(double)occupied/blocks,"fraction",1.0/blocks,"64-sample energy, hysteresis"));
        m.add(new Measurement("activity.events",events,"events",null,"within this observation only"));
        if(first>=0) { m.add(new Measurement("activity.first_onset",first*resolution,"s",resolution,"relative to first valid sample"));
            m.add(new Measurement("activity.last_active_end",(last+1)*resolution,"s",resolution,"relative to first valid sample")); }
        return new Result(descriptor().id(),"OBSERVED","Thresholds depend on the local observation; events may be partial",m,List.of());
    }
}
