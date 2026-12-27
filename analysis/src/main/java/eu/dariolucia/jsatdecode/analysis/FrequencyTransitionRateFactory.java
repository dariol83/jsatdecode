package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Observes timing periodicity in changes of adjacent phase increments. */
public final class FrequencyTransitionRateFactory implements SignalFeatureFactory {
    private static final String ID="jsatdecode.rf.frequency_transition_rate";
    @Override public Descriptor descriptor() {return new Descriptor(ID,"Frequency transition rate","1.1",SPI_VERSION,1024,8192,
            "Untimed frequency transitions may vanish, double, or follow unrelated interference; results are not validated symbol rates");}
    @Override public int windowStride() {return 2;}
    @Override public Analyser create() {return new Worker();}
    private static final class Worker implements FusionAnalyser {
        private double minimum,maximum,sampleRate;
        private int windowSamples;
        private record RatePoint(double frequency,double resolution) { }
        private final java.util.ArrayDeque<List<RatePoint>> history=new java.util.ArrayDeque<>();
        private long previousChannel=-1,previousGeneration,previousRevision,previousEnd,previousTime;
        private double previousSampleRate;
        private SignalScannerFactory.ChannelRequest previousRequest;
        private boolean historyPrepared;
        @Override public void reset() {
            minimum=maximum=sampleRate=0;windowSamples=0;history.clear();historyPrepared=false;previousChannel=-1;
        }
        private void prepareHistory(Input input,int n) {
            var x=input.samples();historyPrepared=false;
            try {
                long start=Math.addExact(x.firstInputIndex(),Math.multiplyExact((long)(x.size()-n),x.decimation()));
                long end=Math.addExact(x.firstInputIndex(),Math.multiplyExact((long)x.size(),x.decimation()));
                if(previousChannel!=input.channelId() || previousGeneration!=x.generation()
                        || previousRevision!=input.configurationRevision() || previousSampleRate!=x.sampleRate()
                        || !input.channel().equals(previousRequest) || start<previousEnd || x.timestampNanos()<previousTime)history.clear();
                previousChannel=input.channelId();previousGeneration=x.generation();previousRevision=input.configurationRevision();
                previousSampleRate=x.sampleRate();previousRequest=input.channel();previousEnd=end;previousTime=x.timestampNanos();historyPrepared=true;
            } catch(ArithmeticException overflow) {history.clear();previousChannel=-1;}
        }
        @Override public Result analyse(Input input) {
            minimum=maximum=sampleRate=0;windowSamples=0;historyPrepared=false;
            var x=input.samples();int n=Math.min(8192,Integer.highestOneBit(x.size()-x.transientSamples()));
            if(n<1024){reset();return new Result(ID,"INSUFFICIENT","Need 1024 valid samples",List.of(),List.of());}
            double limit=Math.min(x.sampleRate()/2,input.channel().bandwidthHz());
            minimum=input.rateSearch().minimumHz();
            maximum=input.rateSearch().maximumHz()==0?limit:input.rateSearch().maximumHz();
            sampleRate=x.sampleRate();
            if(minimum>=limit || maximum>limit){reset();return new Result(ID,"UNSUPPORTED","Rate-search limits exceed channel bandwidth or Nyquist",List.of(),List.of());}
            windowSamples=n;prepareHistory(input,n);
            int start=x.size()-n;double[] magnitudes=new double[n],sorted;
            for(int i=0;i<n;i++)magnitudes[i]=Math.hypot(x.i(start+i),x.q(start+i));
            sorted=magnitudes.clone();Arrays.sort(sorted);
            double gate=Math.max(1e-10,Math.max(sorted[n/2]*.1,sorted[n*9/10]*.01));
            double[] pr=new double[n+1],pi=new double[n+1];int[] invalid=new int[n+1];
            for(int i=1;i<n;i++) {
                boolean valid=magnitudes[i]>=gate && magnitudes[i-1]>=gate;
                double r=0,q=0;
                if(valid) {
                    double a=x.i(start+i),b=x.q(start+i),c=x.i(start+i-1),d=x.q(start+i-1),den=magnitudes[i]*magnitudes[i-1];
                    r=(a*c+b*d)/den;q=(b*c-a*d)/den;
                }
                pr[i+1]=pr[i]+r;pi[i+1]=pi[i]+q;invalid[i+1]=invalid[i]+(valid?0:1);
            }
            var out=new ArrayList<Measurement>();
            out.add(new Measurement("frequency_transition.window_samples",n,"samples",null,"power-of-two valid tail used by transition estimates"));
            out.add(new Measurement("frequency_transition.discarded_valid_prefix",start-x.transientSamples(),"samples",null,"valid input samples preceding the selected power-of-two tail"));
            var strengths=new ArrayList<Measurement>();var widths=new ArrayList<Measurement>();
            int[] halfWindows={1,4};int eligibleFeatures=0;
            for(int half:halfWindows) {
                String feature=half==1?"frequency_transition":"frequency_transition_smooth";
                double[] transition=new double[n];int count=0;
                for(int i=2*half;i<n;i++) {
                    int begin=i-2*half+1,mid=i-half+1,end=i+1;
                    if(invalid[end]-invalid[begin]!=0)continue;
                    double dr=pr[end]-2*pr[mid]+pr[begin],di=pi[end]-2*pi[mid]+pi[begin];
                    transition[i]=Math.hypot(dr,di)/half;count++;
                }
                out.add(new Measurement(feature+".accepted_fraction",(double)count/(n-2*half),"fraction",1.0/(n-2*half),
                        "all magnitudes in two adjacent "+half+"-increment windows exceed max(0.1 median, 0.01 p90, 1e-10); invalid positions contribute zero"));
                if(count<(n-2*half)*.75 || Arrays.stream(transition).average().orElse(0)<1e-6)continue;
                eligibleFeatures++;
                RateFeatureFactory.analyseSeries(transition,x.sampleRate(),minimum,maximum,feature,out,strengths,widths);
            }
            if(eligibleFeatures==0)return new Result(ID,"INCONCLUSIVE","Too few energetic adjacent samples or nearly constant phase increments; no frequency-transition rate inferred",out,List.of());
            for(var m:strengths)if(out.size()<192)out.add(m);
            for(var m:widths)if(out.size()<192)out.add(m);
            boolean candidates=out.stream().anyMatch(m->m.id().matches("frequency_transition(_smooth)?_(spectrum|autocorrelation)\\.candidate\\.[123]"));
            return new Result(ID,candidates?"CANDIDATE":"INCONCLUSIVE",
                    "Difference of adjacent 1- or 4-increment averages is CFO invariant for a constant offset; noise, gating, harmonics and interference remain possible; not a validated symbol rate",out,List.of());
        }
        @Override public Result combine(List<Result> evidence) {
            var gathered=new ArrayList<Measurement>();
            for(var result:evidence)if((result.providerId().equals(ID) || result.providerId().equals("jsatdecode.rf.rate") || result.providerId().equals("jsatdecode.rf.conjugate_cyclic_rate"))
                    && !result.status().equals("SKIPPED") && !result.status().equals("UNAVAILABLE"))gathered.addAll(result.measurements());
            int original=gathered.size();
            RateCandidateReconciler.append(gathered,"combined_rate",Integer.MAX_VALUE-4,true);
            var groups=new ArrayList<>(gathered.subList(original,gathered.size()));
            for(int rank=1;rank<=3;rank++) {
                String id="combined_rate."+rank;Measurement frequency=null;
                for(var m:List.copyOf(groups))if(m.id().equals(id+".frequency")){frequency=m;break;}
                if(frequency==null)continue;
                double f=frequency.value(),resolution=frequency.uncertainty();
                String method="unconfirmed arithmetic interpretation of an observed periodicity, not a separately measured spectral or correlation peak; symbol, chip, subcarrier and interference periodicities remain possible";
                if(f/2>=minimum)groups.add(new Measurement(id+".half_interpretation",f/2,"Hz",resolution/2,method));
                if(f*2<=maximum)groups.add(new Measurement(id+".double_interpretation",f*2,"Hz",resolution*2,method));
                groups.add(new Measurement(id+".samples_per_period",sampleRate/f,"samples",null,
                        "channel sample rate divided by observed periodicity; does not establish samples per symbol"));
                groups.add(new Measurement(id+".near_nyquist",f>sampleRate/4?1:0,"flag",null,
                        "observed periodicity has fewer than four samples per period; estimator and alias ambiguity may increase"));
                double cycles=windowSamples*f/sampleRate;
                groups.add(new Measurement(id+".observed_cycles",cycles,"cycles",null,
                        "window duration multiplied by observed periodicity; does not establish a symbol rate"));
                groups.add(new Measurement(id+".few_cycles",cycles<8?1:0,"flag",null,
                        "fewer than eight periods in the analysis window; observations can be unreliable"));
            }
            if(historyPrepared) {
                var current=new ArrayList<RatePoint>();
                for(int rank=1;rank<=3;rank++) {
                    String id="combined_rate."+rank;Measurement frequency=null;
                    for(var m:groups)if(m.id().equals(id+".frequency")){frequency=m;break;}
                    if(frequency==null)continue;
                    var point=new RatePoint(frequency.value(),frequency.uncertainty());current.add(point);
                    int matches=1;
                    for(var old:history)if(old.stream().anyMatch(p->Math.abs(p.frequency()-point.frequency())<=Math.max(p.resolution(),point.resolution())))matches++;
                    groups.add(new Measurement(id+".repeat_windows",matches,"count",null,
                            "observed non-overlapping same-configuration windows with a candidate within the larger reported resolution, including this window; correlated signals and harmonics remain possible"));
                    groups.add(new Measurement(id+".observed_windows",history.size()+1,"count",null,
                            "up to eight analysed non-overlapping windows, including windows with no candidate; gaps are not continuous observation"));
                }
                if(history.size()==7)history.removeFirst();
                history.addLast(List.copyOf(current));historyPrepared=false;
            }
            return new Result(ID,groups.isEmpty()?"INCONCLUSIVE":"CANDIDATE",
                    "Same-window rate alternatives from available providers; a distinct conditional cyclic alternative is retained when available. Shared IQ and derived features are correlated, not independent evidence or validated rates",groups,List.of());
        }
    }
}
