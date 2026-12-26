package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;

/** Exploratory moment and phase evidence; no demodulation or validated labels. */
public final class ModulationFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.modulation", "Modulation evidence", "1.1", SPI_VERSION,
            512,8192,"Untimed raw-sample moments are sensitive to CFO, pulse shaping and interference; modulation orders cannot be confirmed"); }
    @Override public Analyser create() { return this::analyse; }
    private Result analyse(Input input) {
        var x=input.samples(); int start=x.transientSamples(), n=x.size()-start;
        if(n<512)return new Result(descriptor().id(),"INSUFFICIENT","Need 512 valid samples",List.of(),List.of());
        double power=0,m2r=0,m2i=0,m4r=0,m4i=0,power2=0,a=0,a2=0,dr=0,di=0;int pairs=0;
        for(int k=start;k<x.size();k++){double i=x.i(k),q=x.q(k),p=i*i+q*q,amp=Math.sqrt(p);power+=p;a+=amp;a2+=p;
            double r=i*i-q*q,s=2*i*q;m2r+=r;m2i+=s;m4r+=r*r-s*s;m4i+=2*r*s;power2+=p*p;
            if(k>start){double u=x.i(k-1),v=x.q(k-1),den=Math.hypot(u,v)*amp;if(den>1e-20){dr+=(u*i+v*q)/den;di+=(u*q-v*i)/den;pairs++;}}}
        power/=n;if(!(power>1e-18))return new Result(descriptor().id(),"INCONCLUSIVE","Power too small for normalized moments",List.of(),List.of());
        double mean=a/n,cv=mean>0?Math.sqrt(Math.max(0,a2/n-mean*mean))/mean:0;
        double c2=Math.hypot(m2r,m2i)/(n*power),c4=Math.hypot(m4r,m4i)/(n*power*power),coherence=pairs==0?0:Math.hypot(dr,di)/pairs;
        double m2real=m2r/n,m2imag=m2i/n;
        double c40r=m4r/n-3*(m2real*m2real-m2imag*m2imag), c40i=m4i/n-6*m2real*m2imag;
        double c42=(power2/n-m2real*m2real-m2imag*m2imag-2*power*power)/(power*power);
        var m=List.of(new Measurement("envelope.coefficient_of_variation",cv,"ratio",null,"raw sample magnitudes"),
                new Measurement("moment.abs_m2_normalized",c2,"ratio",null,"|E[z²]|/E[|z|²], CFO sensitive"),
                new Measurement("moment.abs_m4_normalized",c4,"ratio",null,"|E[z⁴]|/E[|z|²]², CFO sensitive"),
                new Measurement("cumulant.abs_c40_normalized",Math.hypot(c40r,c40i)/(power*power),"ratio",null,"|E[z⁴]-3E[z²]²| / E[|z|²]²; assumes zero mean, no finite-sample or noise correction, CFO sensitive"),
                new Measurement("cumulant.c42_normalized",c42,"ratio",null,"(E[|z|⁴]-|E[z²]|²-2E[|z|²]²) / E[|z|²]²; assumes zero mean, no finite-sample or noise correction"),
                new Measurement("phase_increment.coherence",coherence,"ratio",null,"adjacent normalized products"));
        var h=new ArrayList<Hypothesis>();
        if(cv<.03 && coherence>.9999)h.add(new Hypothesis("CW","CANDIDATE","Nearly constant envelope and phase increment; narrow FM or other signals may also fit"));
        else if(cv<.25 && coherence<.995) {
            h.add(new Hypothesis("PSK or continuous-phase modulation","CANDIDATE","Relatively stable envelope with varying phase; order and modulation type unresolved"));
            h.add(new Hypothesis("FSK/FM/PM","ALTERNATIVE","Phase variation also permits frequency or phase modulation"));
        } else if(cv>.35)h.add(new Hypothesis("Amplitude-varying waveform","CANDIDATE","Envelope varies; ASK, QAM, fading, noise or overlap remain possible"));
        return new Result(descriptor().id(),h.isEmpty()?"INCONCLUSIVE":"CANDIDATE","Heuristic observations only; no posterior probability or validated modulation",m,h);
    }
}
