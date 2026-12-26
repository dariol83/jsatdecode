package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;

/** Relative IQ and instantaneous-frequency observations; no calibration assumed. */
public final class QualityFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.quality", "IQ statistics", "1.0", SPI_VERSION,
            128, 8192, "Relative IQ units; component-level warning is not an ADC clipping measurement"); }
    @Override public Analyser create() { return new QualityAnalyser(); }
    private final class QualityAnalyser implements Analyser {
        private long previousId=-1, previousGeneration=-1, previousEnd, previousTime;
        private double previousFrequency, previousPower, previousRate;
        private boolean previousValid;
        @Override public void reset() { previousValid=false; }
        @Override public Result analyse(Input input) {
            Result result=measure(input);
            var frequency=result.measurements().stream().filter(m->m.id().equals("frequency.circular_mean")).findFirst();
            var power=result.measurements().stream().filter(m->m.id().equals("power.mean")).findFirst();
            var data=input.samples();
            if(frequency.isEmpty() || power.isEmpty()) { previousValid=false; return result; }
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
                if(seconds>0 && previousPower>0 && power.get().value()>0)measurements.add(new Measurement("power.window_change",10*Math.log10(power.get().value()/previousPower),"dB",null,
                        "relative change between non-overlapping observation windows"));
            }
            try {
                previousEnd=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)data.size(),data.decimation()));
                previousId=input.channelId(); previousGeneration=data.generation(); previousTime=data.timestampNanos();
                previousFrequency=frequency.get().value();previousPower=power.get().value();previousRate=data.sampleRate();previousValid=true;
            } catch(ArithmeticException overflow) { previousValid=false; }
            return new Result(result.providerId(),result.status(),result.explanation(),measurements,result.hypotheses());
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
            if (k>start) { double a0=x.i(k-1), b0=x.q(k-1); double mag=Math.hypot(a0,b0)*a;
                if (mag>1e-20) { double r=(a0*i+b0*q)/mag, t=(a0*q-b0*i)/mag;
                    di+=r; dq+=t; increments[pairs++]=Math.atan2(t,r); } }
        }
        double power=(pi+pq)/n, mean=env/n, variance=Math.max(0,env2/n-mean*mean);
        var m=new ArrayList<Measurement>();
        m.add(new Measurement("power.mean",power,"relative power",null,"mean I²+Q²"));
        m.add(new Measurement("iq.mean_i",si/n,"relative amplitude",null,"arithmetic mean"));
        m.add(new Measurement("iq.mean_q",sq/n,"relative amplitude",null,"arithmetic mean"));
        m.add(new Measurement("envelope.mean",mean,"relative amplitude",null,"mean magnitude"));
        m.add(new Measurement("envelope.std",Math.sqrt(variance),"relative amplitude",null,"population standard deviation"));
        java.util.Arrays.sort(amplitudes);
        m.add(new Measurement("envelope.p10",amplitudes[n/10],"relative amplitude",null,"sample 10th percentile"));
        m.add(new Measurement("envelope.p50",amplitudes[n/2],"relative amplitude",null,"sample median"));
        m.add(new Measurement("envelope.p90",amplitudes[(n*9)/10],"relative amplitude",null,"sample 90th percentile"));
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
            for (int j=0;j<pairs;j++) increments[j]=Math.IEEEremainder(increments[j]-centre,2*Math.PI)*x.sampleRate()/(2*Math.PI);
            java.util.Arrays.sort(increments,0,pairs);
            m.add(new Measurement("frequency_deviation.p10",increments[pairs/10],"Hz",null,"wrapped phase increment relative to circular mean"));
            m.add(new Measurement("frequency_deviation.p50",increments[pairs/2],"Hz",null,"wrapped phase increment relative to circular mean"));
            m.add(new Measurement("frequency_deviation.p90",increments[(pairs*9)/10],"Hz",null,"wrapped phase increment relative to circular mean"));
        }
        return new Result(descriptor().id(),"OBSERVED","No absolute RF calibration or signal-independent IQ imbalance implied",m,List.of());
    }
}
