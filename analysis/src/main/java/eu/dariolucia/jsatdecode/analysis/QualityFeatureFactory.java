package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;

/** Relative IQ and instantaneous-frequency observations; no calibration assumed. */
public final class QualityFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.quality", "IQ statistics", "1.6", SPI_VERSION,
            128, 8192, "Relative IQ units; component-level warning is not an ADC clipping measurement"); }
    @Override public Analyser create() { return new QualityAnalyser(); }
    private final class QualityAnalyser implements Analyser {
        private long previousId=-1, previousGeneration=-1, previousEnd, previousTime;
        private double previousFrequency, previousPower, previousRate;
        private boolean previousValid;
        private final long[] times=new long[8];
        private final double[] frequencies=new double[8], powers=new double[8];
        private int historySize;
        @Override public void reset() { previousValid=false; historySize=0; }
        @Override public Result analyse(Input input) {
            Result result=measure(input);
            var frequency=result.measurements().stream().filter(m->m.id().equals("frequency.circular_mean")).findFirst();
            var power=result.measurements().stream().filter(m->m.id().equals("power.mean")).findFirst();
            var data=input.samples();
            if(frequency.isEmpty() || power.isEmpty()) { reset(); return result; }
            var measurements=new ArrayList<>(result.measurements());
            if(previousValid && previousId==input.channelId() && previousGeneration==data.generation()
                    && data.sampleRate()==previousRate && data.firstInputIndex()>=previousEnd && data.timestampNanos()>previousTime) {
                long elapsed;
                try { elapsed=Math.subtractExact(data.timestampNanos(),previousTime); }
                catch(ArithmeticException overflow) { elapsed=0; }
                double seconds=elapsed/1e9;
                double delta=Math.IEEEremainder(frequency.get().value()-previousFrequency,data.sampleRate());
                double drift=delta/seconds;
                if(seconds>0 && Double.isFinite(drift))measurements.add(new Measurement("frequency.window_change_rate",drift,"Hz/s",null,
                        "difference of non-overlapping circular mean phase increments; modulation and aliases may bias it"));
                if(seconds>0 && previousPower>0 && power.get().value()>0) {
                    double change=10*Math.log10(power.get().value()/previousPower);
                    measurements.add(new Measurement("power.window_change",change,"dB",null,
                            "relative change between non-overlapping observation windows"));
                    measurements.add(new Measurement("power.possible_transient",Math.abs(change)>=6?1:0,"flag",null,
                            "absolute change at least 6 dB between sampled windows; fading, AGC, bursts or interference are possible; not a continuous-time event"));
                }
            }
            if (!previousValid || previousId!=input.channelId() || previousGeneration!=data.generation()
                    || data.sampleRate()!=previousRate || data.firstInputIndex()<previousEnd
                    || data.timestampNanos()<=previousTime) historySize=0;
            if (historySize==8) {
                System.arraycopy(times,1,times,0,7); System.arraycopy(frequencies,1,frequencies,0,7);
                System.arraycopy(powers,1,powers,0,7); historySize=7;
            }
            double unwrapped=historySize==0 ? frequency.get().value()
                    : frequencies[historySize-1]+Math.IEEEremainder(frequency.get().value()-previousFrequency,data.sampleRate());
            times[historySize]=data.timestampNanos(); frequencies[historySize]=unwrapped;
            powers[historySize]=power.get().value(); historySize++;
            addHistoryMeasurements(measurements);
            try {
                previousEnd=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)data.size(),data.decimation()));
                previousId=input.channelId(); previousGeneration=data.generation(); previousTime=data.timestampNanos();
                previousFrequency=frequency.get().value();previousPower=power.get().value();previousRate=data.sampleRate();previousValid=true;
            } catch(ArithmeticException overflow) { reset(); }
            return new Result(result.providerId(),result.status(),result.explanation(),measurements,result.hypotheses());
        }
        private void addHistoryMeasurements(List<Measurement> measurements) {
            if(historySize<3) return;
            double meanT=0,meanF=0,minPower=Double.POSITIVE_INFINITY,maxPower=0;
            double[] t=new double[historySize];
            for(int i=0;i<historySize;i++) {
                long elapsed;
                try { elapsed=Math.subtractExact(times[i],times[0]); }
                catch(ArithmeticException overflow) { historySize=0; return; }
                t[i]=elapsed/1e9; meanT+=t[i]; meanF+=frequencies[i];
                minPower=Math.min(minPower,powers[i]); maxPower=Math.max(maxPower,powers[i]);
            }
            meanT/=historySize; meanF/=historySize;
            double tt=0,tf=0;
            for(int i=0;i<historySize;i++){double d=t[i]-meanT;tt+=d*d;tf+=d*(frequencies[i]-meanF);}
            if(!(tt>0)) return;
            double slope=tf/tt,residual=0;
            for(int i=0;i<historySize;i++){double d=frequencies[i]-meanF-slope*(t[i]-meanT);residual+=d*d;}
            if (!Double.isFinite(slope) || !Double.isFinite(residual)) return;
            measurements.add(new Measurement("frequency.history_windows",historySize,"count",null,"up to eight non-overlapping windows; same channel generation and sample rate"));
            measurements.add(new Measurement("frequency.history_slope",slope,"Hz/s",null,"least-squares fit of circular mean frequencies, unwrapped to nearest preceding window; aliases and modulation can bias it"));
            measurements.add(new Measurement("frequency.history_fit_rms",Math.sqrt(residual/historySize),"Hz",null,"RMS residual around window-frequency trend; not a confidence interval"));
            if(minPower>0 && maxPower>0) measurements.add(new Measurement("power.history_range",10*Math.log10(maxPower/minPower),"dB",null,"relative power range over the same sampled windows"));
        }
    }
    private Result measure(Input input) {
        var x = input.samples(); int start = x.transientSamples(), n = x.size() - start;
        if (n < 128) return new Result(descriptor().id(), "INSUFFICIENT", "Need 128 valid samples", List.of(), List.of());
        double si=0,sq=0,pi=0,pq=0,iq=0,env=0,env2=0,di=0,dq=0; int pairs=0, high=0;
        double[] amplitudes = new double[n], increments = new double[n];
        for (int k=start;k<x.size();k++) {
            double i=x.i(k), q=x.q(k), a=Math.hypot(i,q);
            amplitudes[k-start] = a;
            si+=i; sq+=q; pi+=i*i; pq+=q*q; iq+=i*q; env+=a; env2+=a*a;
            if (Math.abs(i)>=1 || Math.abs(q)>=1) high++;
        }
        double power=(pi+pq)/n, mean=env/n, variance=Math.max(0,env2/n-mean*mean);
        var m=new ArrayList<Measurement>();
        m.add(new Measurement("power.mean",power,"relative power",null,"mean I²+Q²"));
        m.add(new Measurement("iq.mean_i",si/n,"relative amplitude",null,"arithmetic mean"));
        m.add(new Measurement("iq.mean_q",sq/n,"relative amplitude",null,"arithmetic mean"));
        m.add(new Measurement("envelope.mean",mean,"relative amplitude",null,"mean magnitude"));
        m.add(new Measurement("envelope.std",Math.sqrt(variance),"relative amplitude",null,"population standard deviation"));
        java.util.Arrays.sort(amplitudes);
        // Phase at a deep fade is dominated by numerical/noise fluctuations.  Use
        // a documented relative amplitude gate, not a purported SNR estimate.
        double phaseGate=Math.max(1e-10, Math.max(amplitudes[n/2]*.1, amplitudes[(n*9)/10]*.01));
        for (int k=start+1;k<x.size();k++) {
            double a=x.i(k), b=x.q(k), c=x.i(k-1), d=x.q(k-1);
            double current=Math.hypot(a,b), previous=Math.hypot(c,d);
            if (current>=phaseGate && previous>=phaseGate) {
                double mag=current*previous, r=(c*a+d*b)/mag, t=(c*b-d*a)/mag;
                di+=r; dq+=t; increments[pairs++]=Math.atan2(t,r);
            }
        }
        m.add(new Measurement("phase_increment.minimum_amplitude",phaseGate,"relative amplitude",null,
                "both samples must exceed max(0.1 median, 0.01 p90, 1e-10); not an SNR estimate"));
        m.add(new Measurement("phase_increment.accepted_pairs",(double)pairs/(n-1),"fraction",1.0/(n-1),
                "adjacent pairs retained by the relative amplitude gate"));
        m.add(new Measurement("envelope.p10",amplitudes[n/10],"relative amplitude",null,"sample 10th percentile"));
        m.add(new Measurement("envelope.p50",amplitudes[n/2],"relative amplitude",null,"sample median"));
        m.add(new Measurement("envelope.p90",amplitudes[(n*9)/10],"relative amplitude",null,"sample 90th percentile"));
        double p90=amplitudes[(n*9)/10];
        if(p90>1e-10) {
            int low=0;while(low<n && amplitudes[low]<.25*p90)low++;
            m.add(new Measurement("envelope.low_fraction_relative_p90",(double)low/n,"fraction",1.0/n,
                    "fraction of raw sample magnitudes below one quarter of their 90th percentile; noise, fading and gating also cause low samples"));
            // Fixed raw-sample histogram, relative to p90; the final bin includes the upper tail.
            int[] bins=new int[32];
            for(double amplitude:amplitudes)bins[Math.min(31,(int)(amplitude/p90*(32/1.5)))]++;
            double[] smoothed=new double[32];
            for(int i=0;i<32;i++) {
                int count=bins[i]+(i>0?bins[i-1]:0)+(i<31?bins[i+1]:0);
                smoothed[i]=(double)count/n;
                m.add(new Measurement("envelope.relative_histogram.bin."+String.format(java.util.Locale.ROOT,"%02d",i),
                        (double)bins[i]/n,"fraction",1.0/n,"32 equal bins on [0,1.5*p90], final bin includes upper tail; raw untimed magnitudes"));
            }
            int modes=0,last=-3;
            for(int i=0;i<32;i++) {
                double left=i>0?smoothed[i-1]:-1,right=i<31?smoothed[i+1]:-1;
                if(smoothed[i]>=.12 && smoothed[i]>left && smoothed[i]>=right && i-last>=3){modes++;last=i;}
            }
            m.add(new Measurement("envelope.relative_histogram.concentrations",modes,"count",null,
                    "local maxima in a three-bin-smoothed 32-bin raw magnitude histogram; threshold 12%, separation 3 bins; not timed symbol or constellation clusters"));

        }

        m.add(new Measurement("input.component_at_least_one",(double)high/n,"fraction",1.0/n,"relative component threshold; not ADC clipping"));
        if (pi>0 && pq>0) {
            m.add(new Measurement("iq.power_ratio",10*Math.log10(pi/pq),"dB",null,"uncorrected I/Q power ratio; signal dependent"));
            m.add(new Measurement("iq.cross_correlation",iq/Math.sqrt(pi*pq),"ratio",null,"uncorrected; signal dependent"));
        }
        if (pairs>0 && Math.hypot(di,dq)/pairs>1e-6) {
            m.add(new Measurement("frequency.circular_mean",Math.atan2(dq,di)*x.sampleRate()/(2*Math.PI),"Hz",null,
                    "circular mean phase increment; modulation can bias frequency"));
            m.add(new Measurement("phase_increment.coherence",Math.hypot(di,dq)/pairs,"ratio",null,"mean normalized adjacent-sample product"));
            double centre = Math.atan2(dq,di);
            int[] histogram = new int[64];
            for (int j=0;j<pairs;j++) {
                increments[j]=Math.IEEEremainder(increments[j]-centre,2*Math.PI)*x.sampleRate()/(2*Math.PI);
                int bin = Math.max(0, Math.min(63, (int) Math.floor((increments[j] / x.sampleRate() + .5) * 64)));
                histogram[bin]++;
            }
            for (int bin=0;bin<histogram.length;bin++) m.add(new Measurement(
                    "frequency_deviation.bin." + String.format(java.util.Locale.ROOT,"%02d",bin),
                    (double)histogram[bin]/pairs,"fraction",1.0/pairs,
                    "64 equal bins over wrapped ±channel sample rate/2, relative to circular mean"));
            java.util.Arrays.sort(increments,0,pairs);
            m.add(new Measurement("frequency_deviation.p10",increments[pairs/10],"Hz",null,"wrapped phase increment relative to circular mean"));
            m.add(new Measurement("frequency_deviation.p50",increments[pairs/2],"Hz",null,"wrapped phase increment relative to circular mean"));
            m.add(new Measurement("frequency_deviation.p90",increments[(pairs*9)/10],"Hz",null,"wrapped phase increment relative to circular mean"));
        }
        return new Result(descriptor().id(),"OBSERVED","No absolute RF calibration or signal-independent IQ imbalance implied",m,List.of());
    }
}
