package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Bounded nonlinear spectral, autocorrelation and targeted cyclic observations. */
public final class RateFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.rate", "Rate candidates", "1.1", SPI_VERSION,
            1024,8192,"Nonlinear features can vanish or peak at harmonics; candidates are not confirmed symbol rates"); }
    @Override public Analyser create() { return this::analyse; }
    private Result analyse(Input input) {
        var x=input.samples(); int n=Math.min(8192,Integer.highestOneBit(x.size()-x.transientSamples()));
        if(n<1024)return new Result(descriptor().id(),"INSUFFICIENT","Need 1024 valid samples",List.of(),List.of());
        int start=x.size()-n; double[] envelope=new double[n], phaseChange=new double[n]; double pr=0,pi=0;
        for(int i=0;i<n;i++) { double a=x.i(start+i),b=x.q(start+i);envelope[i]=a*a+b*b;
            if(i>0){double c=x.i(start+i-1),d=x.q(start+i-1),den=Math.hypot(a,b)*Math.hypot(c,d);
                if(den>1e-20){pr+=(a*c+b*d)/den;pi+=(b*c-a*d)/den;}} }
        double theta=Math.atan2(pi,pr), co=Math.cos(theta), sn=Math.sin(theta);
        for(int i=1;i<n;i++) {double a=x.i(start+i),b=x.q(start+i),c=x.i(start+i-1),d=x.q(start+i-1),den=Math.hypot(a,b)*Math.hypot(c,d);
            if(den>1e-20)phaseChange[i]=1-((a*c+b*d)*co+(b*c-a*d)*sn)/den;}
        var out=new ArrayList<Measurement>();
        double alpha=analyseSeries(envelope,x.sampleRate(),input.channel().bandwidthHz(),"envelope",out);
        double phaseAlpha=analyseSeries(phaseChange,x.sampleRate(),input.channel().bandwidthHz(),"phase_change",out);
        if(alpha<=0)alpha=phaseAlpha;
        if(alpha>0) {
            double cr=0,ci=0,norm=0;
            for(int i=1;i<n;i++){double a=x.i(start+i),b=x.q(start+i),c=x.i(start+i-1),d=x.q(start+i-1);
                double r=a*c+b*d,q=b*c-a*d,phase=-2*Math.PI*alpha*i/x.sampleRate(),c0=Math.cos(phase),s0=Math.sin(phase);
                cr+=r*c0-q*s0;ci+=r*s0+q*c0;norm+=Math.hypot(r,q);}
            if(norm>0)out.add(new Measurement("cyclic.delay_product.normalized",Math.hypot(cr,ci)/norm,"ratio",null,
                    "one-sample conjugate product at " + alpha + " Hz; targeted, not independent evidence"));
        }
        return new Result(descriptor().id(),out.isEmpty()?"INCONCLUSIVE":"CANDIDATE","Peaks and lags are alternatives, not validated symbol or bit rates",out,List.of());
    }
    private static double analyseSeries(double[] series,double rate,double bandwidth,String name,List<Measurement> out) {
        int n=series.length;double mean=Arrays.stream(series).average().orElse(0),variance=0;double[] re=new double[n],im=new double[n];
        for(int i=0;i<n;i++){re[i]=series[i]-mean;variance+=re[i]*re[i];}
        if(variance<=1e-18*Math.max(1,mean*mean*n))return 0;
        var fft=new ComplexFft(n);fft.forward(re,im);double[] power=new double[n];
        for(int i=0;i<n;i++)power[i]=re[i]*re[i]+im[i]*im[i];
        double[] sorted=Arrays.copyOfRange(power,1,n/2);Arrays.sort(sorted);double floor=sorted[sorted.length/2];
        double resolution=rate/n; var peaks=new ArrayList<Integer>();
        for(int i=2;i<n/2-1 && i*resolution<=bandwidth;i++)if(power[i]>power[i-1]&&power[i]>power[i+1]&&power[i]>Math.max(1e-20,floor*12))peaks.add(i);
        peaks.sort(Comparator.comparingDouble((Integer i)->power[i]).reversed());
        for(int k=0;k<Math.min(3,peaks.size());k++){int bin=peaks.get(k);out.add(new Measurement(name+"_spectrum.candidate."+(k+1),bin*resolution,"Hz",resolution,
                "nonlinear spectral peak; fundamental, harmonic or unrelated periodic component"));}
        for(int i=0;i<n;i++){re[i]=power[i];im[i]=0;}fft.inverse(re,im);
        if(re[0]>0){var lags=new ArrayList<Integer>();for(int lag=2;lag<Math.min(n/4,2048)-1;lag++)
                if(rate/lag<=bandwidth&&re[lag]>re[lag-1]&&re[lag]>re[lag+1]&&re[lag]/re[0]>.2)lags.add(lag);
            lags.sort(Comparator.comparingDouble((Integer i)->re[i]).reversed());
            for(int k=0;k<Math.min(3,lags.size());k++){int lag=lags.get(k);out.add(new Measurement(name+"_autocorrelation.candidate."+(k+1),rate/lag,"Hz",rate/(lag*(lag+1.0)),
                    "circular autocorrelation lag="+lag+"; multiples and submultiples remain possible"));}}
        return peaks.isEmpty()?0:peaks.getFirst()*resolution;
    }
}
