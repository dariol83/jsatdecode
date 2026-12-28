package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;

/** Exploratory moment and phase evidence; no demodulation or validated labels. */
public final class ModulationFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.modulation", "Modulation evidence", "1.2", SPI_VERSION,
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
        var m=new ArrayList<>(List.of(new Measurement("envelope.coefficient_of_variation",cv,"ratio",null,"raw sample magnitudes"),
                new Measurement("moment.abs_m2_normalized",c2,"ratio",null,"|E[z²]|/E[|z|²], CFO sensitive"),
                new Measurement("moment.abs_m4_normalized",c4,"ratio",null,"|E[z⁴]|/E[|z|²]², CFO sensitive"),
                new Measurement("cumulant.abs_c40_normalized",Math.hypot(c40r,c40i)/(power*power),"ratio",null,"|E[z⁴]-3E[z²]²| / E[|z|²]²; assumes zero mean, no finite-sample or noise correction, CFO sensitive"),
                new Measurement("cumulant.c42_normalized",c42,"ratio",null,"(E[|z|⁴]-|E[z²]|²-2E[|z|²]²) / E[|z|²]²; assumes zero mean, no finite-sample or noise correction"),
                new Measurement("phase_increment.coherence",coherence,"ratio",null,"adjacent normalized products")));
        addTransitionMoments(x,start,n,m);
        var h=new ArrayList<Hypothesis>();
        if(cv<.03 && coherence>.9999)h.add(new Hypothesis("CW","CANDIDATE","Nearly constant envelope and phase increment; narrow FM or other signals may also fit"));
        else if(cv<.25 && coherence<.995) {
            h.add(new Hypothesis("PSK or continuous-phase modulation","CANDIDATE","Relatively stable envelope with varying phase; order and modulation type unresolved"));
            h.add(new Hypothesis("FSK/FM/PM","ALTERNATIVE","Phase variation also permits frequency or phase modulation"));
        } else if(cv>.35)h.add(new Hypothesis("Amplitude-varying waveform","CANDIDATE","Envelope varies; ASK, QAM, fading, noise or overlap remain possible"));
        return new Result(descriptor().id(),h.isEmpty()?"INCONCLUSIVE":"CANDIDATE","Heuristic observations only; no posterior probability or validated modulation",m,h);
    }
    private static void addTransitionMoments(eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData x,
                                              int start,int n,List<Measurement> out) {
        double[] amplitude=new double[n];for(int i=0;i<n;i++)amplitude[i]=Math.hypot(x.i(start+i),x.q(start+i));
        double[] sorted=amplitude.clone();java.util.Arrays.sort(sorted);
        double gate=Math.max(1e-10,Math.max(sorted[n/2]*.1,sorted[n*9/10]*.01));
        double[] real=new double[n-1],imag=new double[n-1];boolean[] valid=new boolean[n-1];double sr=0,si=0;int accepted=0;
        for(int i=1;i<n;i++)if(amplitude[i]>=gate && amplitude[i-1]>=gate) {
            double a=x.i(start+i),b=x.q(start+i),c=x.i(start+i-1),d=x.q(start+i-1),den=amplitude[i]*amplitude[i-1];
            double r=(a*c+b*d)/den,q=(b*c-a*d)/den;real[i-1]=r;imag[i-1]=q;valid[i-1]=true;sr+=r;si+=q;accepted++;
        }
        String method="adjacent phase increments with both magnitudes above max(0.1 median, 0.01 p90, 1e-10); CFO centred by circular mean; absolute centred increment at least pi/8; untimed samples, not recovered symbols";
        out.add(new Measurement("transition_phase.accepted_fraction",(double)accepted/(n-1),"fraction",1.0/(n-1),method));
        if(accepted<24 || Math.hypot(sr,si)<accepted*1e-6)return;
        double angle=Math.atan2(si,sr),co=Math.cos(angle),sn=Math.sin(angle);double[] sumsR=new double[3],sumsI=new double[3];int count=0;
        for(int i=0;i<valid.length;i++)if(valid[i]) {
            double r=real[i]*co+imag[i]*sn,q=imag[i]*co-real[i]*sn;
            if(Math.abs(Math.atan2(q,r))<Math.PI/8)continue;
            double r2=r*r-q*q,q2=2*r*q,r4=r2*r2-q2*q2,q4=2*r2*q2,r8=r4*r4-q4*q4,q8=2*r4*q4;
            sumsR[0]+=r2;sumsI[0]+=q2;sumsR[1]+=r4;sumsI[1]+=q4;sumsR[2]+=r8;sumsI[2]+=q8;count++;
        }
        out.add(new Measurement("transition_phase.count",count,"count",null,method));
        out.add(new Measurement("transition_phase.fraction",(double)count/accepted,"fraction",1.0/accepted,method));
        if(count<24)return;
        for(int i=0;i<3;i++)out.add(new Measurement("transition_phase.moment"+(2<<i),Math.hypot(sumsR[i],sumsI[i])/count,
                "ratio",null,method+"; normalised circular moment; noise, FSK, interference and pulse shaping may produce similar values"));
    }

}
