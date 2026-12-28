package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import java.util.List;

/** Bounded power-spectrum carrier acquisition followed by a fixed assisted strobe. */
public final class CoarsePskDemodulatorFactory implements SignalDemodulatorFactory {
    private static final String ID="jsatdecode.demod.coarse_psk";
    private final boolean autoTiming;
    public CoarsePskDemodulatorFactory(){this(false);}
    CoarsePskDemodulatorFactory(boolean autoTiming){this.autoTiming=autoTiming;}
    @Override public Descriptor descriptor(){return new Descriptor(ID,"0.2",SPI_VERSION,List.of(Family.BPSK,Family.QPSK),
            "Coarse Mth-power carrier acquisition; assisted symbol rate and timing; phase ambiguity; no tracking or lock claim");}
    @Override public Trial create(Configuration c){if(c.family()!=Family.BPSK && c.family()!=Family.QPSK)throw new UnsupportedOperationException("Only BPSK/QPSK");return new Worker(c,autoTiming);}
    private static final class Worker implements Trial {
        final Configuration config;final boolean autoTiming;Trial delegate;long generation=-1,expected;int decimation,delay;
        Worker(Configuration c,boolean autoTiming){config=c;this.autoTiming=autoTiming;}
        public void reset(){if(delegate!=null)delegate.close();delegate=null;generation=-1;}
        public Output accept(ChannelData d){
            if(d.size()>65536)throw new IllegalArgumentException("At most 65536 samples");
            if(d.sampleRate()!=config.sampleRate()){reset();return result(d,"UNSUPPORTED","Sample rate differs",true,List.of());}
            if(generation==d.generation() && d.decimation()==decimation && d.delayInputSamples()==delay && d.firstInputIndex()<expected)
                return result(d,"OVERLAP","Overlapping samples rejected",false,List.of());
            boolean reset=generation<0 || generation!=d.generation() || d.firstInputIndex()!=expected || d.decimation()!=decimation || d.delayInputSamples()!=delay || d.transientSamples()>0;
            if(reset){if(delegate!=null)delegate.close();delegate=null;}
            try{expected=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.size(),d.decimation()));}catch(ArithmeticException e){reset();return result(d,"INVALID","Input index overflow",true,List.of());}
            generation=d.generation();decimation=d.decimation();delay=d.delayInputSamples();
            if(delegate==null){
                int n=Integer.highestOneBit(d.size()-d.transientSamples());n=Math.min(n,8192);
                if(n<1024)return result(d,"ACQUIRING","Need 1024 contiguous samples in one block; no symbols emitted",reset,List.of());
                int order=config.family()==Family.BPSK?2:4,start=d.transientSamples();double[] re=new double[n],im=new double[n];
                for(int i=0;i<n;i++) {double a=d.i(start+i),b=d.q(start+i);if(!Double.isFinite(a)||!Double.isFinite(b)){reset();return result(d,"INVALID","Invalid IQ",true,List.of());}
                    double u=a,v=b;for(int k=1;k<order;k++){double x=u*a-v*b;v=u*b+v*a;u=x;}re[i]=u;im[i]=v;}
                new ComplexFft(n).forward(re,im);double best=0,total=0;int peak=0;
                for(int i=0;i<n;i++){double p=re[i]*re[i]+im[i]*im[i];total+=p;if(p>best){best=p;peak=i;}}
                if(!(total>0) || best/total<.02)return result(d,"ACQUIRING","No concentrated power spectral line; no lock claimed",reset,List.of());
                int signed=peak>=n/2?peak-n:peak;double spacing=d.sampleRate()/n,branch=d.sampleRate()/order;
                double f=signed*spacing/order;f+=Math.rint((config.carrierOffsetHz()-f)/branch)*branch;
                if(Math.abs(f)>=d.sampleRate()/2)return result(d,"ACQUIRING","Carrier branch outside Nyquist",reset,List.of());
                // Refine the FFT-bin estimate from the relative phase of two
                // non-overlapping power moments. The residual is limited to
                // the coarse bin; this does not remove M-fold alias ambiguity.
                double r1=0,i1=0,r2=0,i2=0;
                for(int i=0;i<n;i++) {
                    double a=d.i(start+i),b=d.q(start+i),angle=-2*Math.PI*f*i/d.sampleRate(),co=Math.cos(angle),sn=Math.sin(angle);
                    double x=a*co-b*sn,y=a*sn+b*co,u=x,v=y;
                    for(int k=1;k<order;k++){double t=u*x-v*y;v=u*y+v*x;u=t;}
                    if(i<n/2){r1+=u;i1+=v;}else{r2+=u;i2+=v;}
                }
                if(Math.hypot(r1,i1)>0 && Math.hypot(r2,i2)>0) {
                    double residual=Math.atan2(i2*r1-r2*i1,r2*r1+i2*i1)*d.sampleRate()/(2*Math.PI*order*(n/2));
                    if(Double.isFinite(residual) && Math.abs(residual)<=spacing/(2*order))f+=residual;
                }
                if(Math.abs(f)>=d.sampleRate()/2)return result(d,"ACQUIRING","Refined carrier outside Nyquist",reset,List.of());
                double rr=0,ii=0;for(int i=0;i<n;i++){double a=d.i(start+i),b=d.q(start+i),angle=-2*Math.PI*f*i/d.sampleRate(),co=Math.cos(angle),si=Math.sin(angle);double x=a*co-b*si,y=a*si+b*co,u=x,v=y;
                    for(int k=1;k<order;k++){double t=u*x-v*y;v=u*y+v*x;u=t;}rr+=u;ii+=v;}
                double phase=Math.atan2(ii,rr)/order;
                if(order==4)phase-=Math.PI/4; // QPSK reference lies on diagonal.
                double timing=config.timingOffsetSamples();
                if(autoTiming) {
                    double period=d.sampleRate()/config.symbolRate();int samples=(int)Math.rint(period);
                    if(samples<2 || samples>64 || Math.abs(period-samples)>1e-8)return result(d,"UNSUPPORTED","Automatic timing requires an integer 2–64 samples/symbol",reset,List.of());
                    double bestScore=-1;int bestStart=0;
                    for(int offset=0;offset<samples;offset++) {
                        double score=0;int blocks=0;
                        for(int j=offset;j+samples<=n;j+=samples){double ar=0,ai=0;for(int k=0;k<samples;k++){
                            int t=j+k;double angle=-2*Math.PI*f*t/d.sampleRate(),co=Math.cos(angle),sn=Math.sin(angle),a=d.i(start+t),b=d.q(start+t);
                            ar+=a*co-b*sn;ai+=a*sn+b*co;
                        }score+=ar*ar+ai*ai;blocks++;}
                        if(blocks>0 && score/blocks>bestScore){bestScore=score/blocks;bestStart=offset;}
                    }
                    timing=(bestStart+samples/2.0)%samples;
                }
                var c=new Configuration(config.family(),config.sampleRate(),config.symbolRate(),f,phase,timing,config.amplitude(),config.ookThreshold());
                delegate=new AssistedDemodulatorFactory().create(c);
                var o=delegate.accept(d);
                return result(d,o.status(),"Coarse carrier "+f+" Hz, phase "+phase+" rad; timing "+timing+" samples; Mth-power ambiguity remains; no tracking or lock",true,o.symbols());
            }
            var o=delegate.accept(d);if(o.status().equals("INVALID")){reset();return result(d,"INVALID","Invalid input; carrier acquisition reset",true,List.of());}
            return result(d,o.status(),"Fixed acquired carrier; phase ambiguity remains; no tracking or lock",reset,o.symbols());
        }
        private Output result(ChannelData d,String status,String text,boolean reset,List<Symbol> symbols){return new Output(autoTiming?"jsatdecode.demod.timing_psk":ID,config.family(),status,text,d.generation(),d.delayInputSamples(),d.decimation(),reset,symbols);}
    }
}
