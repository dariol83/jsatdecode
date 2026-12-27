package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Bounded nonconjugate cyclic delay-product observations, conditional on a fourth-power line. */
public final class ConjugateCyclicRateFactory implements SignalFeatureFactory {
    private static final String ID="jsatdecode.rf.conjugate_cyclic_rate";
    @Override public Descriptor descriptor() {return new Descriptor(ID,"Conjugate cyclic rate","1.0",SPI_VERSION,1024,8192,
            "Assumes a concentrated fourth-power line and a coarse carrier branch; other signals and interference can produce false peaks");}
    @Override public int windowStride() {return 2;}
    @Override public Analyser create() {return this::analyse;}
    private record Peak(int bin,int lag,double ratio) { }
    private Result analyse(Input input) {
        var x=input.samples();int n=Math.min(8192,Integer.highestOneBit(x.size()-x.transientSamples()));
        if(n<1024)return new Result(ID,"INSUFFICIENT","Need 1024 valid samples",List.of(),List.of());
        double limit=Math.min(x.sampleRate()/2,input.channel().bandwidthHz()),min=input.rateSearch().minimumHz();
        double max=input.rateSearch().maximumHz()==0?limit:input.rateSearch().maximumHz();
        if(min>=limit || max>limit)return new Result(ID,"UNSUPPORTED","Rate-search limits exceed channel bandwidth or Nyquist",List.of(),List.of());
        int start=x.size()-n;double power=0,dr=0,di=0;double[] r=new double[n],q=new double[n];
        for(int i=0;i<n;i++) {r[i]=x.i(start+i);q[i]=x.q(start+i);power+=r[i]*r[i]+q[i]*q[i];
            if(i>0){double den=Math.hypot(r[i],q[i])*Math.hypot(r[i-1],q[i-1]);if(den>1e-20){dr+=(r[i]*r[i-1]+q[i]*q[i-1])/den;di+=(q[i]*r[i-1]-r[i]*q[i-1])/den;}}}
        double rms=Math.sqrt(power/n);if(!(rms>1e-10) || Math.hypot(dr,di)<n*.01)return new Result(ID,"INCONCLUSIVE","Power or coarse carrier evidence is insufficient",List.of(),List.of());
        double[] fourthR=new double[n],fourthI=new double[n];
        for(int i=0;i<n;i++){double a=r[i]/rms,b=q[i]/rms,u=a*a-b*b,v=2*a*b;fourthR[i]=u*u-v*v;fourthI[i]=2*u*v;}
        new ComplexFft(n).forward(fourthR,fourthI);int peak=0;double total=0,best=0;
        for(int i=0;i<n;i++){double p=fourthR[i]*fourthR[i]+fourthI[i]*fourthI[i];total+=p;if(p>best){best=p;peak=i;}}
        if(!(total>0) || best/total<.10)return new Result(ID,"INCONCLUSIVE","No sufficiently concentrated fourth-power line for this conditional observation",List.of(),List.of());
        int signed=peak>=n/2?peak-n:peak;double spacing=x.sampleRate()/n;
        double residue=signed*spacing/4,coarse=Math.atan2(di,dr)*x.sampleRate()/(2*Math.PI),period=x.sampleRate()/4;
        double carrier=residue+Math.rint((coarse-residue)/period)*period;
        String method="nonconjugate x[n] x[n-lag], Hann window; fourth-power line branch nearest coarse adjacent-phase frequency; conditional carrier estimate and modulo ambiguity; noise/interference and other waveforms can produce peaks";
        var peaks=new ArrayList<Peak>();
        var spectra=new java.util.HashMap<Integer,double[]>();
        for(int lag:new int[]{2,4,8,16,32}) {
            if(lag>=n/4)continue;double[] re=new double[n],im=new double[n];double mr=0,mi=0;
            for(int i=lag;i<n;i++) {double a=r[i]*r[i-lag]-q[i]*q[i-lag],b=r[i]*q[i-lag]+q[i]*r[i-lag];
                double angle=-4*Math.PI*carrier*i/x.sampleRate(),c=Math.cos(angle),s=Math.sin(angle);
                re[i]=a*c-b*s;im[i]=a*s+b*c;mr+=re[i];mi+=im[i];}
            mr/=(n-lag);mi/=(n-lag);double variance=0;
            for(int i=lag;i<n;i++){re[i]-=mr;im[i]-=mi;variance+=re[i]*re[i]+im[i]*im[i];double w=.5-.5*Math.cos(2*Math.PI*(i-lag)/(n-lag-1));re[i]*=w;im[i]*=w;}
            if(variance<=1e-12*(n-lag)*Math.max(1e-12,mr*mr+mi*mi))continue;
            new ComplexFft(n).forward(re,im);double[] p=new double[n/2];
            for(int i=1;i<n/2;i++)p[i]=re[i]*re[i]+im[i]*im[i]+re[n-i]*re[n-i]+im[n-i]*im[n-i];
            double[] sorted=Arrays.copyOfRange(p,1,n/2);Arrays.sort(sorted);double floor=sorted[sorted.length/2];
            var localPeaks=new ArrayList<Integer>();
            for(int i=2;i<n/2-1 && i*spacing<=max;i++)
                if(i*spacing>=min && p[i]>p[i-1] && p[i]>p[i+1] && p[i]>20*localFloor(p,i,floor))localPeaks.add(i);
            localPeaks.sort(Comparator.comparingDouble((Integer bin)->p[bin]/localFloor(p,bin,floor)).reversed());
            if(floor>0 && !localPeaks.isEmpty()) {
                for(int i=0;i<Math.min(3,localPeaks.size());i++) {int bin=localPeaks.get(i);peaks.add(new Peak(bin,lag,p[bin]/localFloor(p,bin,floor)));}
                spectra.put(lag,p);
            }
        }
        var out=new ArrayList<Measurement>();
        out.add(new Measurement("conjugate_cyclic.window_samples",n,"samples",null,"power-of-two valid tail used by the cyclic estimates"));
        out.add(new Measurement("conjugate_cyclic.discarded_valid_prefix",start-x.transientSamples(),"samples",null,"valid input samples preceding the selected power-of-two tail"));
        out.add(new Measurement("conjugate_cyclic.carrier_assumption",carrier,"Hz",spacing/4,method+"; selected branch may be wrong"));
        out.add(new Measurement("conjugate_cyclic.fourth_peak_fraction",best/total,"fraction",null,"largest fourth-power FFT bin divided by total transformed power; off-bin leakage reduces the fraction"));
        // Nearby lag peaks describe correlated evidence and are not independent votes.
        var groups=new ArrayList<List<Peak>>();
        for(var p:peaks) {List<Peak> selected=null;for(var g:groups)if(Math.abs(g.getFirst().bin()-p.bin())<=1){selected=g;break;}
            if(selected==null){selected=new ArrayList<>();groups.add(selected);}selected.add(p);}
        groups.sort(Comparator.<List<Peak>>comparingInt(List::size).reversed().thenComparing(Comparator.comparingDouble((List<Peak> g)->g.stream().mapToDouble(Peak::ratio).max().orElse(0)).reversed()));
        if(!groups.isEmpty()) {
            var representative=groups.getFirst().stream().max(Comparator.comparingDouble(Peak::ratio)).orElseThrow();
            double[] p=spectra.get(representative.lag()),buckets=new double[32];double lo=Math.max(min,spacing),hi=Math.min(max,(n/2-1)*spacing),sum=0;
            if(hi>lo) {
                for(int bin=1;bin<n/2;bin++){double f=bin*spacing;if(f<lo || f>hi)continue;int bucket=Math.min(31,(int)((f-lo)/(hi-lo)*32));buckets[bucket]+=p[bin];sum+=p[bin];}
                if(sum>0 && Double.isFinite(sum)) {
                    String id="conjugate_cyclic_spectrum.plot.";
                    String plotMethod="sum of positive and negative conjugate-cyclic spectrum power at lag "+representative.lag()+" into 32 search-range buckets; normalised by total";
                    out.add(new Measurement(id+"min",lo,"Hz",spacing,plotMethod));out.add(new Measurement(id+"max",hi,"Hz",spacing,plotMethod));
                    for(int bin=0;bin<32;bin++)out.add(new Measurement(id+"bin."+String.format(java.util.Locale.ROOT,"%02d",bin),buckets[bin]/sum,"fraction",null,plotMethod));
                }
            }
        }
        for(int i=0;i<Math.min(3,groups.size());i++) {var g=groups.get(i);var representative=g.stream().max(Comparator.comparingDouble(Peak::ratio)).orElseThrow();String id="conjugate_cyclic_spectrum.candidate."+(i+1);
            out.add(new Measurement(id,representative.bin()*spacing,"Hz",spacing*2,method+"; conjugate cyclic frequency, not a confirmed symbol rate"));
            out.add(new Measurement(id+".lag",representative.lag(),"samples",1.0,method));
            out.add(new Measurement(id+".lag_count",g.size(),"count",null,"same-window lag observations are correlated; not independent confidence"));
        }
        return new Result(ID,groups.isEmpty()?"INCONCLUSIVE":"CANDIDATE","Conditional cyclic observations are unvalidated and may be carrier, harmonic or unrelated periodicity",out,List.of());
    }
    private static double localFloor(double[] power,int bin,double globalFloor) {
        double[] nearby=new double[64];int count=0;
        for(int i=Math.max(1,bin-34);i<=Math.min(power.length-1,bin+34);i++)
            if(Math.abs(i-bin)>2)nearby[count++]=power[i];
        if(count<8)return globalFloor;
        Arrays.sort(nearby,0,count);
        return Math.max(globalFloor*.25,nearby[count/2]);
    }

}
