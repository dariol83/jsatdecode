package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Short-window energy activity with a low-quantile local baseline. */
public final class ActivityFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.activity", "Energy activity", "1.4", SPI_VERSION,
            512, 8192, "Activity is sampled within one window, not continuous-time duty cycle"); }
    @Override public Analyser create() { return new ActivityAnalyser(); }
    private final class ActivityAnalyser implements Analyser {
        private final double[] activeBlocks=new double[8],blockCounts=new double[8],events=new double[8],partial=new double[8];
        private final double[][] durations=new double[4][8],intervals=new double[4][8];
        private final String[] buckets={"1_2","3_4","5_8","9_plus"};
        private int count;private long channel=-1,generation=-1,revision=-1,end,lastSeenIndex,lastSeenTime;
        private double sampleRate;
        private eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelRequest request;
        @Override public void reset() {count=0;channel=-1;}
        @Override public Result analyse(Input input) {
            var result=ActivityFeatureFactory.this.analyse(input);var data=input.samples();
            if(channel!=input.channelId() || generation!=data.generation() || revision!=input.configurationRevision()
                    || sampleRate!=data.sampleRate() || !input.channel().equals(request))reset();
            if(!result.status().equals("OBSERVED"))return result;
            var fraction=result.measurements().stream().filter(m->m.id().equals("activity.sampled_fraction")).findFirst();
            var eventCount=result.measurements().stream().filter(m->m.id().equals("activity.events")).findFirst();
            var partialCount=result.measurements().stream().filter(m->m.id().equals("activity.partial_events")).findFirst();
            if(fraction.isEmpty() || eventCount.isEmpty() || partialCount.isEmpty())return result;
            if(count>0 && (data.firstInputIndex()<=lastSeenIndex || data.timestampNanos()<=lastSeenTime))count=0;
            if(count>0 && data.firstInputIndex()<end) {
                lastSeenIndex=data.firstInputIndex();lastSeenTime=data.timestampNanos();
                return result; // An overlapping snapshot contributes neither counts nor history to this result.
            }
            long nextEnd;
            try {nextEnd=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)data.size(),data.decimation()));}
            catch(ArithmeticException overflow){reset();return result;}
            int blocks=(data.size()-data.transientSamples())/64;if(blocks<1)return result;
            if(count==8){System.arraycopy(activeBlocks,1,activeBlocks,0,7);System.arraycopy(blockCounts,1,blockCounts,0,7);
                System.arraycopy(events,1,events,0,7);System.arraycopy(partial,1,partial,0,7);
                for(int i=0;i<4;i++){System.arraycopy(durations[i],1,durations[i],0,7);System.arraycopy(intervals[i],1,intervals[i],0,7);}count=7;}
            activeBlocks[count]=fraction.get().value()*blocks;blockCounts[count]=blocks;
            events[count]=eventCount.get().value();partial[count]=partialCount.get().value();count++;
            int slot=count-1;
            for(int i=0;i<4;i++) {
                final String durationId="activity.duration_windows."+buckets[i],intervalId="activity.inter_onset_windows."+buckets[i];
                durations[i][slot]=result.measurements().stream().filter(m->m.id().equals(durationId)).findFirst().map(Measurement::value).orElse(0.0);
                intervals[i][slot]=result.measurements().stream().filter(m->m.id().equals(intervalId)).findFirst().map(Measurement::value).orElse(0.0);
            }
            channel=input.channelId();generation=data.generation();revision=input.configurationRevision();sampleRate=data.sampleRate();
            request=input.channel();end=nextEnd;
            lastSeenIndex=data.firstInputIndex();lastSeenTime=data.timestampNanos();
            return withHistory(result);
        }
        private Result withHistory(Result result) {
            if(count<2)return result;
            double active=0,blocks=0,totalEvents=0,totalPartial=0;
            for(int i=0;i<count;i++){active+=activeBlocks[i];blocks+=blockCounts[i];totalEvents+=events[i];totalPartial+=partial[i];}
            var measurements=new ArrayList<>(result.measurements());
            String method="up to eight non-overlapping observed snapshots; overlapping or inconclusive windows excluded; not continuous-time duty cycle";
            measurements.add(new Measurement("activity.history.windows",count,"count",null,method));
            measurements.add(new Measurement("activity.history.sampled_fraction",active/blocks,"fraction",null,method));
            measurements.add(new Measurement("activity.history.events",totalEvents,"events",null,"snapshot event count; boundary events may be partial; "+method));
            measurements.add(new Measurement("activity.history.partial_events",totalPartial,"events",null,"boundary-touching events; do not merge across gaps; "+method));
            for(int i=0;i<4;i++) {
                double durationCount=0,intervalCount=0;
                for(int j=0;j<count;j++){durationCount+=durations[i][j];intervalCount+=intervals[i][j];}
                measurements.add(new Measurement("activity.history.duration_windows."+buckets[i],durationCount,"events",null,
                        "complete events inside individual snapshots, grouped by 64-sample duration windows; "+method));
                measurements.add(new Measurement("activity.history.inter_onset_windows."+buckets[i],intervalCount,"events",null,
                        "onset intervals inside individual snapshots, grouped by 64-sample windows; "+method));
            }
            return new Result(result.providerId(),result.status(),result.explanation(),measurements,result.hypotheses());
        }
    }
    private Result analyse(Input input) {
        var x=input.samples(); int start=x.transientSamples(), blocks=(x.size()-start)/64;
        if (blocks<8) return new Result(descriptor().id(),"INSUFFICIENT","Need eight 64-sample energy windows",List.of(),List.of());
        double[] energy=new double[blocks];
        for(int b=0;b<blocks;b++) for(int k=0;k<64;k++) { int i=start+b*64+k; energy[b]+=((double)x.i(i)*x.i(i)+(double)x.q(i)*x.q(i))/64; }
        double[] sorted=energy.clone(); Arrays.sort(sorted); double baseline=sorted[blocks/5], max=sorted[blocks-1];
        var m=new ArrayList<Measurement>(); m.add(new Measurement("energy.baseline",baseline,"relative power",null,"20th percentile of 64-sample windows"));
        m.add(new Measurement("energy.maximum",max,"relative power",null,"maximum 64-sample mean power"));
        if (!(max>0)) return new Result(descriptor().id(),"INCONCLUSIVE","No measurable energy",m,List.of());
        double upper=sorted[(blocks*4)/5];int lowBlocks=0,fadeCount=0,firstFade=-1,lastFade=-1;
        for(int b=0;b<blocks;b++)if(energy[b]<upper*.25)lowBlocks++;
        if(upper>0 && lowBlocks>0 && lowBlocks<=blocks/4) {
            for(int b=1;b<blocks-1;) {
                if(energy[b]>=upper*.25){b++;continue;}
                int begin=b;while(b<blocks && energy[b]<upper*.25)b++;
                if(b<blocks && b-begin>=2) {fadeCount++;if(firstFade<0)firstFade=begin;lastFade=b;}
            }
        }
        String fadeMethod="interior runs of at least two 64-sample blocks below one quarter of 80th-percentile block power, at most one quarter of blocks low; gaps, gating and noise can also fit";
        m.add(new Measurement("activity.possible_fades",fadeCount,"count",null,fadeMethod));
        if(fadeCount>0) {
            double res=64/x.sampleRate();
            m.add(new Measurement("activity.first_fade_start",firstFade*res,"s",res,fadeMethod));
            m.add(new Measurement("activity.last_fade_end",lastFade*res,"s",res,fadeMethod));
        }
        double pr=0,pi=0,power=0;
        for(int i=start+1;i<x.size();i++){double a=x.i(i),b=x.q(i),c=x.i(i-1),d=x.q(i-1);pr+=a*c+b*d;pi+=b*c-a*d;power+=a*a+b*b;}
        double coherence=power>0?Math.hypot(pr,pi)/power:0;
        boolean steady=max<=baseline*4 && coherence>.6;
        m.add(new Measurement("activity.possible_continuous",steady?1:0,"flag",null,
                "stable block power and adjacent complex-sample coherence above 0.6; narrowband noise, interference and modulation can also fit; sampled window only"));
        if (!(max>baseline*4)) return new Result(descriptor().id(),steady || fadeCount>0?"OBSERVED":"INCONCLUSIVE",
                steady?"Possible continuously present coherent energy; not established occupancy":"No contrast sufficient to distinguish bursts from continuous activity",m,List.of());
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
