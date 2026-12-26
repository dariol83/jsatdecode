package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.ArrayList;
import java.util.List;
import static eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Measurement;

/** A bounded, explicitly model-conditional fit; it does not identify a transmitter. */
final class SinusoidalPhaseModel {
    private SinusoidalPhaseModel() { }

    static List<Measurement> fit(SignalScannerFactory.ChannelData x, int start, int n, double candidateHz, double binHz) {
        double fs=x.sampleRate();
        if (candidateHz < 8*binHz || candidateHz >= .4*fs) return List.of();
        double[] d=new double[n-1]; double sumAmplitude=0, sumAmplitude2=0;
        for (int i=0;i<n;i++) {
            double a=Math.hypot(x.i(start+i),x.q(start+i));
            sumAmplitude+=a; sumAmplitude2+=a*a;
        }
        double meanAmplitude=sumAmplitude/n;
        if (meanAmplitude<1e-10 || Math.sqrt(Math.max(0,sumAmplitude2/n-meanAmplitude*meanAmplitude))/meanAmplitude>.10)
            return List.of();
        for (int i=1;i<n;i++) {
            double a=x.i(start+i), b=x.q(start+i), c=x.i(start+i-1), q=x.q(start+i-1);
            if (Math.hypot(a,b)<meanAmplitude*.1 || Math.hypot(c,q)<meanAmplitude*.1) return List.of();
            double phase=Math.atan2(c*b-q*a,c*a+q*b);
            // A wrapped increment cannot safely be treated as a linear phase difference.
            if (Math.abs(phase)>.8*Math.PI) return List.of();
            d[i-1]=phase;
        }
        Fit best=null;
        for(int step=-4;step<=4;step++) {
            double frequency=candidateHz+step*binHz/4;
            if(frequency<=0 || frequency>=.4*fs) continue;
            Fit fit=fitAt(d,frequency,fs);
            if(fit!=null && (best==null || fit.residual<best.residual)) best=fit;
        }
        if(best==null || best.amplitude<1e-4 || best.residual>best.amplitude*.1) return List.of();
        double sine=Math.sin(Math.PI*best.frequency/fs);
        double beta=best.amplitude/(2*sine);
        if(!Double.isFinite(beta) || beta>3) return List.of();
        // Resolution includes one FFT bin of model-frequency uncertainty and the
        // fit residual; it is deliberately not a calibrated confidence interval.
        double uncertainty=beta*(best.residual/best.amplitude + (Math.PI/fs)/Math.tan(Math.PI*best.frequency/fs)*binHz);
        if(!Double.isFinite(uncertainty)) return List.of();
        var out=new ArrayList<Measurement>();
        out.add(new Measurement("sinusoidal_phase.model_frequency",best.frequency,"Hz",binHz,
                "bounded phase-increment sinusoid fit near symmetric FFT peaks; one-bin resolution"));
        out.add(new Measurement("sinusoidal_phase.modulation_index",beta,"rad",uncertainty,
                "conditional on a single-tone constant-envelope phase model; not identification of arbitrary PM"));
        out.add(new Measurement("sinusoidal_phase.relative_residual",best.residual/best.amplitude,"ratio",null,
                "RMS phase-increment fit residual divided by sinusoid amplitude"));
        return List.copyOf(out);
    }

    private static Fit fitAt(double[] values,double frequency,double rate) {
        int n=values.length; double sy=0,sc=0,ss=0,scc=0,sss=0,scs=0,syc=0,sys=0;
        double w=2*Math.PI*frequency/rate;
        for(int i=0;i<n;i++) {
            double c=Math.cos(w*(i+.5)),s=Math.sin(w*(i+.5)),y=values[i];
            sy+=y;sc+=c;ss+=s;scc+=c*c;sss+=s*s;scs+=c*s;syc+=y*c;sys+=y*s;
        }
        double cc=scc-sc*sc/n,st=sss-ss*ss/n,cs=scs-sc*ss/n;
        double determinant=cc*st-cs*cs;
        if(determinant<=1e-12) return null;
        double yc=syc-sy*sc/n,ys=sys-sy*ss/n;
        double a=(yc*st-ys*cs)/determinant,b=(ys*cc-yc*cs)/determinant;
        double offset=(sy-a*sc-b*ss)/n, error=0;
        for(int i=0;i<n;i++) {
            double e=values[i]-offset-a*Math.cos(w*(i+.5))-b*Math.sin(w*(i+.5));error+=e*e;
        }
        return new Fit(frequency,Math.hypot(a,b),Math.sqrt(error/n));
    }
    private record Fit(double frequency,double amplitude,double residual) { }
}
