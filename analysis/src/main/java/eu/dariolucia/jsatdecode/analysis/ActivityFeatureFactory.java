package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Short-window energy activity with a low-quantile local baseline. */
public final class ActivityFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.activity", "Energy activity", "1.2", SPI_VERSION,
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
        double on=Math.max(baseline*4,max*0.1), off=on*0.7; boolean active=false;
        int occupied=0,events=0,first=-1,last=-1,startBlock=-1,previousOnset=-1,partial=0;
        int[] durationHistogram=new int[4];
        var completeDurations=new ArrayList<Integer>();
        var onsetPeriods=new ArrayList<Integer>();
        for(int b=0;b<blocks;b++) {
            if(!active && energy[b]>=on) {
                active=true; events++; startBlock=b;
                if(first<0)first=b;
                if(previousOnset>0 && b>0)onsetPeriods.add(b-previousOnset);
                previousOnset=b;
            } else if(active && energy[b]<off) {
                active=false;
                if(startBlock==0)partial++;
                else {
                    int duration=b-startBlock; completeDurations.add(duration);
                    durationHistogram[duration<=2?0:duration<=4?1:duration<=8?2:3]++;
                }
            }
            if(active){occupied++;last=b;}
        }
        if(active)partial++;
        double resolution=64/x.sampleRate();
        m.add(new Measurement("activity.sampled_fraction",(double)occupied/blocks,"fraction",1.0/blocks,"64-sample energy, hysteresis"));
        m.add(new Measurement("activity.events",events,"events",null,"within this observation only"));
        m.add(new Measurement("activity.partial_events",partial,"events",null,"touching the beginning or end of this window"));
        if(first>=0) { m.add(new Measurement("activity.first_onset",first*resolution,"s",resolution,"relative to first valid sample"));
            m.add(new Measurement("activity.last_active_end",(last+1)*resolution,"s",resolution,"relative to first valid sample")); }
        if(!completeDurations.isEmpty()) {
            double sum=0; for(int duration:completeDurations)sum+=duration;
            m.add(new Measurement("activity.complete_duration.mean",sum/completeDurations.size()*resolution,"s",2*resolution,"complete events in this observation; onset and end each resolved to one energy window"));
            String[] buckets={"1_2","3_4","5_8","9_plus"};
            for(int i=0;i<buckets.length;i++)m.add(new Measurement("activity.duration_windows."+buckets[i],durationHistogram[i],"events",null,"complete-event duration histogram in 64-sample energy windows"));
        }
        if(!onsetPeriods.isEmpty()) {
            double sum=0; int[] histogram=new int[4];
            for(int period:onsetPeriods) {sum+=period;histogram[period<=2?0:period<=4?1:period<=8?2:3]++;}
            m.add(new Measurement("activity.inter_onset.mean",sum/onsetPeriods.size()*resolution,"s",2*resolution,"onsets observed inside this window; no cross-gap inference"));
            String[] buckets={"1_2","3_4","5_8","9_plus"};
            for(int i=0;i<buckets.length;i++)m.add(new Measurement("activity.inter_onset_windows."+buckets[i],histogram[i],"events",null,
                    "inter-onset histogram in 64-sample windows; only onsets observed inside this window"));
        }
        return new Result(descriptor().id(),"OBSERVED","Thresholds depend on the local observation; partial events are excluded from duration statistics",m,List.of());
    }
}
