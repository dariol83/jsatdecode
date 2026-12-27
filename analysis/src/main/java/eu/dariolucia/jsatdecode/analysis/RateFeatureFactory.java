package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Bounded nonlinear spectral, autocorrelation and targeted cyclic observations. */
public final class RateFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.rate", "Rate candidates", "1.7", SPI_VERSION,
            1024,8192,"Nonlinear features can vanish or peak at harmonics; candidates are not confirmed symbol rates"); }
    @Override public int windowStride() { return 2; }
    @Override public Analyser create() { return new RateAnalyser(); }
    private final class RateAnalyser implements Analyser {
        private final double[] recent=new double[8];
        private int count;
        private long channel=-1,generation=-1,revision=-1,end,time;
        private double sampleRate;
        private eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelRequest request;
        @Override public void reset() {count=0;channel=-1;}
        @Override public Result analyse(Input input) {
            var result=RateFeatureFactory.this.analyse(input);var data=input.samples();
            var peak=result.measurements().stream().filter(m->m.id().equals("phase_change_spectrum.candidate.1")).findFirst();
            if(peak.isEmpty()){reset();return result;}
            if(channel!=input.channelId() || generation!=data.generation() || revision!=input.configurationRevision()
                    || sampleRate!=data.sampleRate() || !input.channel().equals(request)
                    || data.firstInputIndex()<end || data.timestampNanos()<=time)count=0;
            try {end=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)data.size(),data.decimation()));}
            catch(ArithmeticException overflow){reset();return result;}
            channel=input.channelId();generation=data.generation();revision=input.configurationRevision();sampleRate=data.sampleRate();request=input.channel();time=data.timestampNanos();
            if(count==recent.length){System.arraycopy(recent,1,recent,0,recent.length-1);count--;}
            recent[count++]=peak.get().value();
            if(count<3)return result;
            double mean=0;for(int i=0;i<count;i++)mean+=recent[i];mean/=count;
            double variance=0,min=Double.POSITIVE_INFINITY,max=0;
            for(int i=0;i<count;i++){double d=recent[i]-mean;variance+=d*d;min=Math.min(min,recent[i]);max=Math.max(max,recent[i]);}
            var measurements=new ArrayList<>(result.measurements());
            String method="rank-one phase-change spectral candidates from non-overlapping same-generation windows; harmonics and unrelated periodic signals remain possible";
            measurements.add(new Measurement("phase_change_spectrum.repeatability.windows",count,"count",null,method));
            measurements.add(new Measurement("phase_change_spectrum.repeatability.mean",mean,"Hz",null,method));
            measurements.add(new Measurement("phase_change_spectrum.repeatability.std",Math.sqrt(variance/count),"Hz",null,"population standard deviation; not a confidence interval; "+method));
            measurements.add(new Measurement("phase_change_spectrum.repeatability.range",max-min,"Hz",null,method));
            return new Result(result.providerId(),result.status(),result.explanation(),measurements,result.hypotheses());
        }
    }
    private Result analyse(Input input) {
        var x=input.samples(); int n=Math.min(8192,Integer.highestOneBit(x.size()-x.transientSamples()));
        if(n<1024)return new Result(descriptor().id(),"INSUFFICIENT","Need 1024 valid samples",List.of(),List.of());
        double physicalLimit=Math.min(x.sampleRate()/2, input.channel().bandwidthHz());
        double minimum=input.rateSearch().minimumHz();
        double maximum=input.rateSearch().maximumHz()==0 ? physicalLimit : input.rateSearch().maximumHz();
        if (minimum>=physicalLimit || maximum>physicalLimit)
            return new Result(descriptor().id(),"UNSUPPORTED","Rate-search limits exceed channel bandwidth or Nyquist",List.of(),List.of());
        int start=x.size()-n; double[] envelope=new double[n], envelopeChange=new double[n], phaseChange=new double[n]; double pr=0,pi=0;
        for(int i=0;i<n;i++) { double a=x.i(start+i),b=x.q(start+i);envelope[i]=a*a+b*b;
            if(i>0){double c=x.i(start+i-1),d=x.q(start+i-1),den=Math.hypot(a,b)*Math.hypot(c,d);
                if(den>1e-20){pr+=(a*c+b*d)/den;pi+=(b*c-a*d)/den;}} }
        double theta=Math.atan2(pi,pr), co=Math.cos(theta), sn=Math.sin(theta);
        for(int i=1;i<n;i++) {double a=x.i(start+i),b=x.q(start+i),c=x.i(start+i-1),d=x.q(start+i-1),den=Math.hypot(a,b)*Math.hypot(c,d);
            envelopeChange[i]=Math.abs(envelope[i]-envelope[i-1]);
            if(den>1e-20)phaseChange[i]=1-((a*c+b*d)*co+(b*c-a*d)*sn)/den;}
        var out=new ArrayList<Measurement>();
        out.add(new Measurement("rate_window.samples",n,"samples",null,"power-of-two valid tail used by rate estimates"));
        out.add(new Measurement("rate_window.discarded_valid_prefix",start-x.transientSamples(),"samples",null,"valid input samples preceding the selected power-of-two tail"));
        var peakStrengths=new ArrayList<Measurement>();
        var peakWidths=new ArrayList<Measurement>();
        var cyclicRefinements=new ArrayList<Measurement>();
        analyseSeries(envelope,x.sampleRate(),minimum,maximum,"envelope",out,peakStrengths,peakWidths);
        // Differencing otherwise magnifies float quantisation on a pure carrier.
        if(Arrays.stream(envelopeChange).average().orElse(0) > Arrays.stream(envelope).average().orElse(0)*1e-6)
            analyseSeries(envelopeChange,x.sampleRate(),minimum,maximum,"envelope_change",out,peakStrengths,peakWidths);
        analyseSeries(phaseChange,x.sampleRate(),minimum,maximum,"phase_change",out,peakStrengths,peakWidths);
        var candidates=new ArrayList<Double>();
        for(int rank=1;rank<=3 && candidates.size()<3;rank++) {
            for(var m:List.copyOf(out)) if(m.id().matches("(envelope|envelope_change|phase_change)_spectrum\\.candidate\\."+rank)) {
                if(candidates.stream().noneMatch(f->Math.abs(f-m.value())<x.sampleRate()/n)) candidates.add(m.value());
                if(candidates.size()==3)break;
            }
        }
        for(int i=0;i<candidates.size();i++) cyclicObservation(x,start,n,candidates.get(i),i+1,minimum,maximum,out,cyclicRefinements);
        // Rank only candidates actually tested by the dependent cyclic method.
        var cyclic=new ArrayList<double[]>();
        for(int i=0;i<candidates.size();i++) {
            String id="cyclic.delay_product.candidate."+(i+1)+".strength";
            double frequency=candidates.get(i);
            out.stream().filter(m->m.id().equals(id)).findFirst().ifPresent(m->cyclic.add(new double[]{frequency,m.value()}));
        }
        cyclic.sort(Comparator.comparingDouble((double[] c)->c[1]).reversed());
        for(int i=0;i<cyclic.size();i++) {
            String id="cyclic.delay_product.rank."+(i+1);
            out.add(new Measurement(id+".frequency",cyclic.get(i)[0],"Hz",x.sampleRate()/n,"observed spectral candidate ordered by dependent cyclic strength; not a validated symbol rate"));
            out.add(new Measurement(id+".strength",cyclic.get(i)[1],"ratio",null,"mean normalised cyclic window magnitude; correlated evidence, not confidence"));
        }
        RateCandidateReconciler.append(out);
        // Reserve four measurement slots for the stateful repeatability report.
        for(int i=0;i+3<cyclicRefinements.size() && out.size()<=184;i+=4)
            out.addAll(cyclicRefinements.subList(i,i+4));
        for(var extra:peakStrengths)if(out.size()<188)out.add(extra);
        for(var extra:peakWidths)if(out.size()<188)out.add(extra);
        boolean hasCandidate=out.stream().anyMatch(m->m.id().contains("candidate."));
        return new Result(descriptor().id(),hasCandidate?"CANDIDATE":"INCONCLUSIVE","Peaks and lags are alternatives, not validated symbol or bit rates",out,List.of());
    }
    private record CyclicStats(double mean,double standardDeviation,int windows) { }
    private static CyclicStats cyclicStats(eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData x,
                                           int start,int n,double alpha,int length,int hop) {
        int count=0;double sum=0,squares=0;
        for(int first=1;first+length<=n;first+=hop) {
            double cr=0,ci=0,norm=0;
            for(int i=first;i<first+length;i++) {
                double a=x.i(start+i),b=x.q(start+i),c=x.i(start+i-1),d=x.q(start+i-1);
                double r=a*c+b*d,q=b*c-a*d,phase=-2*Math.PI*alpha*i/x.sampleRate();
                double co=Math.cos(phase),sn=Math.sin(phase);cr+=r*co-q*sn;ci+=r*sn+q*co;norm+=Math.hypot(r,q);
            }
            if(norm>0) {double v=Math.hypot(cr,ci)/norm;sum+=v;squares+=v*v;count++;}
        }
        if(count==0)return null;
        double mean=sum/count;
        return new CyclicStats(mean,Math.sqrt(Math.max(0,squares/count-mean*mean)),count);
    }
    private static void cyclicObservation(eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData x,
                                          int start,int n,double alpha,int rank,double minimum,double maximum,
                                          List<Measurement> out,List<Measurement> refinements) {
        int length=Math.min(1024,n/4),hop=length/2;double step=x.sampleRate()/n;
        CyclicStats centre=cyclicStats(x,start,n,alpha,length,hop);
        if(centre==null)return;
        String id="cyclic.delay_product.candidate."+rank;
        String method="x[n] conjugate(x[n-1]), rectangular length="+length+", hop="+hop+
                "; mean magnitude of per-window cyclic sums, dependent on the selected spectral peak";
        out.add(new Measurement(id+".frequency",alpha,"Hz",step,method+"; frequency is the input spectral candidate"));
        out.add(new Measurement(id+".strength",centre.mean(),"ratio",null,method));
        out.add(new Measurement(id+".window_std",centre.standardDeviation(),"ratio",null,"population standard deviation of overlapping window strengths; not independent confidence"));
        out.add(new Measurement(id+".windows",centre.windows(),"count",null,method));
        double bestFrequency=alpha,bestStrength=centre.mean();int trials=1;
        for(int direction:new int[]{-1,1}) {
            double frequency=alpha+direction*step;
            if(frequency<minimum || frequency>maximum)continue;
            var candidate=cyclicStats(x,start,n,frequency,length,hop);
            if(candidate==null)continue;
            trials++;
            if(candidate.mean()>bestStrength){bestStrength=candidate.mean();bestFrequency=frequency;}
        }
        String refinedMethod=method+"; strongest of up to three grid points at the selected spectral bin and adjacent bins; grid step="+step+
                " Hz; not independent evidence or a validated symbol rate";
        refinements.add(new Measurement(id+".local_grid.frequency",bestFrequency,"Hz",x.sampleRate()/length,refinedMethod+
                "; uncertainty is the cyclic window's nominal frequency resolution, not the smaller grid step"));
        refinements.add(new Measurement(id+".local_grid.strength",bestStrength,"ratio",null,refinedMethod));
        refinements.add(new Measurement(id+".local_grid.trials",trials,"count",null,refinedMethod));
        refinements.add(new Measurement(id+".local_grid.edge",trials==3 && bestFrequency==alpha?0:1,"flag",null,
                "one indicates the best tested value lies at a local-grid edge; maximum may lie outside the tested grid"));
    }
    static double analyseSeries(double[] series,double rate,double minimum,double maximum,String name,List<Measurement> out,
                                        List<Measurement> peakStrengths,List<Measurement> peakWidths) {
        int n=series.length;double mean=Arrays.stream(series).average().orElse(0),variance=0;double[] re=new double[n],im=new double[n];
        for(int i=0;i<n;i++){re[i]=series[i]-mean;variance+=re[i]*re[i];}
        // Float IQ quantisation of a constant-amplitude carrier is not a rate feature.
        if(variance<=1e-12*n*Math.max(mean*mean,1e-12))return 0;
        var fft=new ComplexFft(n);fft.forward(re,im);double[] power=new double[n];
        for(int i=0;i<n;i++)power[i]=re[i]*re[i]+im[i]*im[i];
        double[] sorted=Arrays.copyOfRange(power,1,n/2);Arrays.sort(sorted);double floor=sorted[sorted.length/2];
        double resolution=rate/n; var peaks=new ArrayList<Integer>();
        if(name.equals("phase_change") || name.equals("envelope_change") || name.equals("frequency_transition") || name.equals("frequency_transition_smooth"))
            addSpectrumPlot(power,resolution,minimum,maximum,name,out);
        for(int i=2;i<n/2-1 && i*resolution<=maximum;i++)
            if(i*resolution>=minimum && power[i]>power[i-1] && power[i]>power[i+1]
                    && power[i]>Math.max(1e-20,localFloor(power,i,floor)*20))peaks.add(i);
        // A transition train often has equally strong harmonics; retain only
        // observed peaks and use their harmonic support for ordering.
        peaks.sort(Comparator.comparingDouble((Integer i)->harmonicScore(power,floor,i)).reversed());
        for(int k=0;k<Math.min(3,peaks.size());k++){
            int bin=peaks.get(k); double value=bin*resolution; String id=name+"_spectrum.candidate."+(k+1);
            out.add(new Measurement(id,value,"Hz",resolution,"observed nonlinear peak ordered by harmonic support; fundamental or unrelated periodic component"));
            double reference=localFloor(power,bin,floor);
            if(reference>0)out.add(new Measurement(id+".local_strength",10*Math.log10(power[bin]/reference),"dB",null,
                    "FFT peak power relative to local median; not a calibrated SNR"));
            int left=bin,right=bin;
            while(left>1 && power[left-1]>=power[bin]/2)left--;
            while(right<n/2-1 && power[right+1]>=power[bin]/2)right++;
            out.add(new Measurement(id+".half_power_width",(right-left+1)*resolution,"Hz",resolution,
                    "contiguous FFT bins at or above half peak power; window and resolution dependent"));
            if(value/2>=minimum)out.add(new Measurement(id+".half_interpretation",value/2,"Hz",resolution/2,"unconfirmed half-rate interpretation, not a separately observed peak"));
            if(value*2<=maximum)out.add(new Measurement(id+".double_interpretation",value*2,"Hz",resolution*2,"unconfirmed double-rate interpretation, not a separately observed peak"));
        }
        // Zero-padding before correlation prevents end-to-start wraparound.
        double[] linearRe=new double[2*n],linearIm=new double[2*n];
        for(int i=0;i<n;i++)linearRe[i]=series[i]-mean;
        var linearFft=new ComplexFft(2*n);linearFft.forward(linearRe,linearIm);
        for(int i=0;i<2*n;i++){linearRe[i]=linearRe[i]*linearRe[i]+linearIm[i]*linearIm[i];linearIm[i]=0;}
        linearFft.inverse(linearRe,linearIm);
        final double[] correlation=linearRe;
        if((name.equals("phase_change") || name.equals("frequency_transition") || name.equals("frequency_transition_smooth")) && correlation[0]>0) {
            int maxLag=Math.min(n/4,2048)-2;
            out.add(new Measurement(name+"_autocorrelation.plot.max_lag",maxLag,"samples",1.0,"linear correlation, zero padded; uniformly sampled lags"));
            for(int i=0;i<32;i++) {int lag=1+(maxLag-1)*i/31;
                out.add(new Measurement(name+"_autocorrelation.plot.bin."+String.format(java.util.Locale.ROOT,"%02d",i),
                        correlation[lag]/correlation[0],"ratio",null,"linear correlation at lag "+lag+" samples, normalised by lag-zero energy"));}
        }
        if(correlation[0]>0){var lags=new ArrayList<Integer>();for(int lag=2;lag<Math.min(n/4,2048)-1;lag++)
                if(rate/lag>=minimum && rate/lag<=maximum&&correlation[lag]>correlation[lag-1]&&correlation[lag]>correlation[lag+1]&&correlation[lag]/correlation[0]>.2)lags.add(lag);
            lags.sort(Comparator.comparingDouble((Integer i)->correlation[i]).reversed());
            for(int k=0;k<Math.min(3,lags.size());k++) {
                int lag=lags.get(k);String id=name+"_autocorrelation.candidate."+(k+1);
                out.add(new Measurement(id,rate/lag,"Hz",rate/(lag*(lag-1.0)),
                        "linear autocorrelation lag="+lag+"; uncertainty is the larger adjacent-lag frequency step; multiples and submultiples remain possible"));
                peakStrengths.add(new Measurement(id+".relative_strength",correlation[lag]/correlation[0],"ratio",null,
                        "linear autocorrelation at candidate lag divided by lag-zero energy; not a confidence or SNR"));
                int left=lag,right=lag,last=Math.min(n/4,2048)-2;double half=correlation[lag]/2;
                while(left>1 && correlation[left-1]>=half)left--;
                while(right<last && correlation[right+1]>=half)right++;
                peakWidths.add(new Measurement(id+".half_peak_lag_width",right-left+1,"samples",1.0,
                        "contiguous lags at least half the candidate correlation peak; clipped at the analysed lag limits"));
            }}
        return peaks.isEmpty()?0:peaks.getFirst()*resolution;
    }
    private static double harmonicScore(double[] power,double floor,int bin) {
        double score=0;
        for(int harmonic=1;harmonic<=6 && harmonic*bin<power.length/2;harmonic++)
            score+=Math.max(0,power[harmonic*bin]-floor)/harmonic;
        return score;
    }
    private static double localFloor(double[] power,int bin,double globalFloor) {
        double[] nearby=new double[64];int count=0;
        for(int i=Math.max(1,bin-34);i<=Math.min(power.length/2-1,bin+34);i++)
            if(Math.abs(i-bin)>2)nearby[count++]=power[i];
        if(count<8)return globalFloor;
        Arrays.sort(nearby,0,count);
        return Math.max(globalFloor*.25,nearby[count/2]);
    }
    private static void addSpectrumPlot(double[] power,double resolution,double minimum,double maximum,String name,List<Measurement> out) {
        double lo=Math.max(minimum,resolution),hi=Math.min(maximum,(power.length/2-1)*resolution);
        if(!(hi>lo))return;
        double[] buckets=new double[32];double total=0;
        for(int i=1;i<power.length/2;i++) {
            double frequency=i*resolution;if(frequency<lo || frequency>hi)continue;
            int bucket=Math.min(31,(int)((frequency-lo)/(hi-lo)*32));
            buckets[bucket]+=power[i];total+=power[i];
        }
        if(!(total>0) || !Double.isFinite(total))return;
        String prefix=name+"_spectrum.plot.";
        String method="measured centred-feature FFT power summed into 32 frequency buckets, normalised within the plotted search interval";
        out.add(new Measurement(prefix+"min",lo,"Hz",resolution,method));
        out.add(new Measurement(prefix+"max",hi,"Hz",resolution,method));
        for(int i=0;i<buckets.length;i++)out.add(new Measurement(prefix+"bin."+
                String.format(java.util.Locale.ROOT,"%02d",i),buckets[i]/total,"fraction",null,method));
    }
}
