package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.List;

/** Experimental fractional Gardner timing loop with an assisted fixed carrier. */
public final class GardnerPskDemodulatorFactory implements SignalDemodulatorFactory {
    private static final String ID = "jsatdecode.demod.gardner_psk";
    @Override public Descriptor descriptor() { return new Descriptor(ID, "0.1", SPI_VERSION, List.of(Family.BPSK, Family.QPSK, Family.OQPSK),
            "Gardner fractional timing tracking, fixed assisted carrier; no lock assessment or matched filter"); }
    @Override public Trial create(Configuration c) { return create(c, false); }
    static Trial create(Configuration c, boolean carrierTracking) {
        if (c.family()!=Family.BPSK && c.family()!=Family.QPSK && c.family()!=Family.OQPSK) throw new UnsupportedOperationException("BPSK/QPSK/OQPSK only");
        double p=c.sampleRate()/c.symbolRate();
        if (p<4 || p>64) throw new UnsupportedOperationException("Requires 4–64 channel samples per symbol");
        return new Worker(c,p,carrierTracking);
    }
    private static final class Worker implements Trial {
        private final Configuration c; private final double nominal, step; private final boolean carrierTracking; private final double[] re=new double[256], im=new double[256];
        private long generation=-1,expected,origin,ordinal; private int decimation,delay; private double phase,next,period,fineFrequency;
        Worker(Configuration c,double nominal,boolean carrierTracking){this.c=c;this.nominal=nominal;this.carrierTracking=carrierTracking;step=2*Math.PI*c.carrierOffsetHz()/c.sampleRate();}
        public void reset(){generation=-1;}
        private void initialise(ChannelData d) {
            ordinal=0; origin=d.firstInputIndex()+(long)d.transientSamples()*d.decimation(); phase=c.phaseRadians();
            period=nominal; fineFrequency=0; next=c.timingOffsetSamples(); while(next<nominal/2+1)next+=nominal;
        }
        private double interp(double[] samples,double at){long i=(long)Math.floor(at);double f=at-i;return samples[(int)(i&255)]*(1-f)+samples[(int)((i+1)&255)]*f;}
        private Output result(ChannelData d,String status,String text,boolean reset,List<Symbol> symbols){return new Output(carrierTracking?"jsatdecode.demod.gardner_costas_psk":ID,c.family(),status,text,d.generation(),d.delayInputSamples(),d.decimation(),reset,symbols);}
        public Output accept(ChannelData d) {
            if(d.size()>65536)throw new IllegalArgumentException("At most 65536 samples");
            if(d.sampleRate()!=c.sampleRate()){reset();return result(d,"UNSUPPORTED","Sample rate differs",true,List.of());}
            if(generation==d.generation() && d.decimation()==decimation && d.delayInputSamples()==delay && d.firstInputIndex()<expected)
                return result(d,"OVERLAP","Overlapping samples rejected",false,List.of());
            boolean discontinuity=generation<0 || generation!=d.generation() || d.firstInputIndex()!=expected || d.decimation()!=decimation || d.delayInputSamples()!=delay || d.transientSamples()>0;
            try{expected=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.size(),d.decimation()));}
            catch(ArithmeticException e){reset();return result(d,"INVALID","Input index overflow",true,List.of());}
            if(discontinuity)initialise(d);
            generation=d.generation();decimation=d.decimation();delay=d.delayInputSamples();
            var out=new ArrayList<Symbol>();
            for(int k=d.transientSamples();k<d.size();k++){
                double i=d.i(k),q=d.q(k),co=Math.cos(phase),si=Math.sin(phase);
                double x=(i*co+q*si)/c.amplitude(),y=(q*co-i*si)/c.amplitude();
                if(!Double.isFinite(x)||!Double.isFinite(y)){reset();return result(d,"INVALID","Non-finite IQ",true,List.of());}
                re[(int)(ordinal&255)]=x; im[(int)(ordinal&255)]=y;
                boolean offset=c.family()==Family.OQPSK;
                if(next+(offset?nominal:nominal/2)+1<=ordinal){
                    double xi=interp(re,next),xq=interp(im,next+(offset?nominal/2:0)),ei=interp(re,next-nominal/2),eq=interp(im,next-(offset?0:nominal/2));
                    double li=interp(re,next+nominal/2),lq=interp(im,next+(offset?nominal:nominal/2));
                    double energy=xi*xi+xq*xq+ei*ei+eq*eq+li*li+lq*lq;
                    if(!Double.isFinite(energy)){reset();return result(d,"INVALID","Timing detector energy overflow",true,List.of());}
                    double err=energy>1e-12 ? 3*(xi*(li-ei)+xq*(lq-eq))/energy : 0;
                    err=Math.max(-1,Math.min(1,err));
                    double position=next*decimation; long whole=(long)Math.floor(position);
                    long index=Math.addExact(origin,whole);
                    out.add(new Symbol(index,position-whole,xi,xq,xi,c.family()!=Family.BPSK?xq:null));
                    period=Math.max(nominal*.98,Math.min(nominal*1.02,period+.0001*err));
                    next+=period+.04*err;
                }
                double correction=0;
                if(carrierTracking) {
                    double magnitude=Math.hypot(x,y);
                    if(magnitude>1e-12 && Double.isFinite(magnitude)) {
                        double loopI=x;
                        if(c.family()==Family.OQPSK && ordinal>=nominal/2+1) loopI=interp(re,ordinal-nominal/2);
                        double error=c.family()==Family.BPSK?Math.signum(x)*y/magnitude:
                                (Math.signum(loopI)*y-Math.signum(y)*loopI)/Math.max(1e-12,Math.hypot(loopI,y));
                        error=Math.max(-1,Math.min(1,error));
                        fineFrequency=Math.max(-.05,Math.min(.05,fineFrequency+.000025*error));
                        correction=.01*error;
                    }
                }
                ordinal++;phase=Math.IEEEremainder(phase+step+fineFrequency+correction,2*Math.PI);
            }
            return result(d,out.isEmpty()?"ACQUIRING":"TENTATIVE","Fractional Gardner timing"+(c.family()==Family.OQPSK?" with Q delayed half a symbol":"")+", estimated period "+period+" samples; "+(carrierTracking?"carrier correction "+(fineFrequency*c.sampleRate()/(2*Math.PI))+" Hz":"fixed carrier")+"; no lock assessment",discontinuity,out);
        }
    }
}
