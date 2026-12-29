package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Assisted residual-carrier PM with a sinusoidal BPSK subcarrier and rectangular symbols. */
public final class ResidualCarrierPmDemodulatorFactory implements SignalDemodulatorFactory {
    private static final String ID = "jsatdecode.demod.residual_pm_bpsk";
    static final String TRACKING_ID = "jsatdecode.demod.residual_pm_tracking_bpsk";
    static final String TIMING_ID = "jsatdecode.demod.residual_pm_timing_bpsk";
    private static final String SUBCARRIER = "subcarrier_hz", SUBCARRIER_PHASE = "subcarrier_phase_radians";
    @Override public Descriptor descriptor() {
        return new Descriptor(ID,"0.1",SPI_VERSION,List.of(Family.RESIDUAL_CARRIER_PM),
                "Assisted carrier, sinusoidal BPSK subcarrier and integer symbol timing; narrow carrier PLL, no subcarrier/timing acquisition or lock assessment");
    }
    @Override public List<Parameter> parameters(Family family) {
        Objects.requireNonNull(family);
        return family==Family.RESIDUAL_CARRIER_PM ? List.of(
                new Parameter(SUBCARRIER,"Subcarrier frequency","Hz",1024,0,1e9),
                new Parameter(SUBCARRIER_PHASE,"Subcarrier initial phase","radians",0,-1e9,1e9)) : List.of();
    }
    @Override public Trial create(Configuration configuration) {
        throw new UnsupportedOperationException("Subcarrier frequency and phase are required");
    }
    @Override public Trial create(Configuration c,Map<String,Double> parameters) { return create(c,parameters,false); }
    static Trial create(Configuration c,Map<String,Double> parameters,boolean trackSubcarrier) {
        return create(c,parameters,trackSubcarrier,false);
    }
    static Trial create(Configuration c,Map<String,Double> parameters,boolean trackSubcarrier,boolean trackTiming) {
        Objects.requireNonNull(c); Objects.requireNonNull(parameters);
        if(c.family()!=Family.RESIDUAL_CARRIER_PM)throw new UnsupportedOperationException("Residual-carrier PM only");
        if(parameters.size()!=2 || !parameters.containsKey(SUBCARRIER) || !parameters.containsKey(SUBCARRIER_PHASE))
            throw new IllegalArgumentException("Specify subcarrier_hz and subcarrier_phase_radians only");
        Double f=parameters.get(SUBCARRIER),phase=parameters.get(SUBCARRIER_PHASE);
        if(f==null || phase==null || !Double.isFinite(f) || !Double.isFinite(phase) || Math.abs(phase)>1e9)
            throw new IllegalArgumentException("Invalid subcarrier parameters");
        double period=c.sampleRate()/c.symbolRate(); int samples=(int)Math.rint(period);
        if(samples<8 || samples>64 || Math.abs(samples-period)>1e-8)
            throw new UnsupportedOperationException("Requires an integer 8–64 samples per symbol");
        if(f<1.25*c.symbolRate() || Math.abs(c.carrierOffsetHz())+f+c.symbolRate()/2>=c.sampleRate()/2)
            throw new UnsupportedOperationException("Subcarrier and both sidebands must fit the channel with separation from DC");
        return new Worker(c,f,phase,samples,trackSubcarrier,trackTiming);
    }
    private static final class Worker implements Trial {
        private final Configuration c; private final double subcarrierHz,subcarrierInitial,carrierStep,subcarrierStep;
        private final int samples; private final boolean trackSubcarrier,trackTiming;
        private final double[] baseband=new double[256], quadrature=new double[256];
        private long generation=-1,expected,origin,ordinal; private int decimation,delay;
        private double carrierPhase,subcarrierPhase,fineFrequency,subcarrierCorrection,nextSymbol,timingPeriod,lastTimingError;
        Worker(Configuration c,double subcarrierHz,double subcarrierInitial,int samples,boolean trackSubcarrier,boolean trackTiming){
            this.c=c;this.subcarrierHz=subcarrierHz;this.subcarrierInitial=subcarrierInitial;this.samples=samples;this.trackSubcarrier=trackSubcarrier;this.trackTiming=trackTiming;
            carrierStep=2*Math.PI*c.carrierOffsetHz()/c.sampleRate();subcarrierStep=2*Math.PI*subcarrierHz/c.sampleRate();
        }
        @Override public void reset(){generation=-1;}
        private void initialise(ChannelData d){
            origin=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.transientSamples(),d.decimation()));
            ordinal=0;carrierPhase=c.phaseRadians();subcarrierPhase=subcarrierInitial;fineFrequency=0;subcarrierCorrection=0;timingPeriod=samples;lastTimingError=0;nextSymbol=c.timingOffsetSamples();
            double earlySpan=(samples-1)/2.0+(trackTiming?samples/2.0:0);
            while(nextSymbol-earlySpan<0)nextSymbol+=samples;
        }
        private double interpolate(double[] data,double at){
            long index=(long)Math.floor(at);double fraction=at-index;
            return data[(int)(index&255)]*(1-fraction)+data[(int)((index+1)&255)]*fraction;
        }
        private Output result(ChannelData d,String status,String text,boolean reset,List<Symbol> symbols){
            return new Output(trackTiming?TIMING_ID:trackSubcarrier?TRACKING_ID:ID,Family.RESIDUAL_CARRIER_PM,status,text,d.generation(),d.delayInputSamples(),d.decimation(),reset,symbols);
        }
        @Override public Output accept(ChannelData d){
            if(d.size()>65536)throw new IllegalArgumentException("At most 65536 samples");
            if(d.sampleRate()!=c.sampleRate()){reset();return result(d,"UNSUPPORTED","Configured sample rate differs",true,List.of());}
            if(generation==d.generation() && d.decimation()==decimation && d.delayInputSamples()==delay && d.firstInputIndex()<expected)
                return result(d,"OVERLAP","Overlapping input rejected",false,List.of());
            boolean discontinuity=generation<0 || generation!=d.generation() || d.firstInputIndex()!=expected || d.decimation()!=decimation || d.delayInputSamples()!=delay || d.transientSamples()>0;
            try {
                expected=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.size(),d.decimation()));
                if(discontinuity)initialise(d);
            } catch(ArithmeticException e){reset();return result(d,"INVALID","Source index overflow",true,List.of());}
            generation=d.generation();decimation=d.decimation();delay=d.delayInputSamples();
            var symbols=new ArrayList<Symbol>();double absoluteMetric=0;boolean nonzeroInput=false;
            for(int k=d.transientSamples();k<d.size();k++){
                double i=d.i(k),q=d.q(k);
                if(!Double.isFinite(i)||!Double.isFinite(q)){reset();return result(d,"INVALID","Non-finite IQ",true,List.of());}
                if(i!=0 || q!=0)nonzeroInput=true;
                double co=Math.cos(carrierPhase),si=Math.sin(carrierPhase);
                double real=i*co+q*si,imag=q*co-i*si;
                double phaseError=(real==0 && imag==0)?0:Math.atan2(imag,real);
                // The narrow PLL follows the residual carrier, not the subcarrier. It is not a lock detector.
                fineFrequency=Math.max(-.02,Math.min(.02,fineFrequency+.000001*phaseError));
                carrierPhase=Math.IEEEremainder(carrierPhase+carrierStep+fineFrequency+.002*phaseError,2*Math.PI);
                baseband[(int)(ordinal&255)]=2*phaseError*Math.cos(subcarrierPhase);
                if(trackSubcarrier)quadrature[(int)(ordinal&255)]=-2*phaseError*Math.sin(subcarrierPhase);
                subcarrierPhase=Math.IEEEremainder(subcarrierPhase+subcarrierStep+subcarrierCorrection,2*Math.PI);
                double lateSpan=(samples-1)/2.0+(trackTiming?samples/2.0:0);
                if(nextSymbol+lateSpan+1<=ordinal){
                    double sum=0,sumQ=0,earlyI=0,earlyQ=0,lateI=0,lateQ=0,start=nextSymbol-(samples-1)/2.0;
                    for(int j=0;j<samples;j++){
                        double pos=start+j;sum+=interpolate(baseband,pos);if(trackSubcarrier)sumQ+=interpolate(quadrature,pos);
                        if(trackTiming){earlyI+=interpolate(baseband,pos-samples/2.0);lateI+=interpolate(baseband,pos+samples/2.0);
                            earlyQ+=interpolate(quadrature,pos-samples/2.0);lateQ+=interpolate(quadrature,pos+samples/2.0);}
                    }
                    double metric=sum/samples,metricQ=sumQ/samples;
                    if(trackTiming){
                        earlyI/=samples;earlyQ/=samples;lateI/=samples;lateQ/=samples;
                        double energy=metric*metric+metricQ*metricQ+earlyI*earlyI+earlyQ*earlyQ+lateI*lateI+lateQ*lateQ;
                        lastTimingError=energy>1e-12?3*(metric*(lateI-earlyI)+metricQ*(lateQ-earlyQ))/energy:0;
                        lastTimingError=Math.max(-1,Math.min(1,lastTimingError));
                        timingPeriod=Math.max(samples*.98,Math.min(samples*1.02,timingPeriod+.0001*lastTimingError));
                    }
                    if(trackSubcarrier){
                        double magnitude=Math.hypot(metric,metricQ);
                        if(magnitude>1e-12){
                            double error=Math.max(-1,Math.min(1,Math.signum(metric)*metricQ/magnitude));
                            subcarrierCorrection=Math.max(-.02,Math.min(.02,subcarrierCorrection+.00004*error));
                            subcarrierPhase=Math.IEEEremainder(subcarrierPhase+.08*error,2*Math.PI);
                        }
                    }
                    double position=nextSymbol*decimation;long whole=(long)Math.floor(position),index;
                    try{index=Math.addExact(origin,whole);}catch(ArithmeticException e){reset();return result(d,"INVALID","Symbol index overflow",true,List.of());}
                    symbols.add(new Symbol(index,position-whole,metric,metricQ,metric,null));absoluteMetric+=Math.abs(metric);
                    nextSymbol+=trackTiming?timingPeriod+.04*lastTimingError:samples;
                }
                ordinal++;
            }
            if(!nonzeroInput){reset();return result(d,"ACQUIRING","No nonzero valid input; carrier and symbol state reset",true,List.of());}
            String explanation="Assisted sinusoidal subcarrier "+subcarrierHz+" Hz; carrier correction "+(fineFrequency*c.sampleRate()/(2*Math.PI))
                    +" Hz; rectangular integrate-and-dump; symbol-centre source positions; positive uncalibrated phase metric favours bit 0; "
                    +"mean |symbol phase| "+(symbols.isEmpty()?0:absoluteMetric/symbols.size())+" rad (conditional, not validated modulation index); "
                    +(trackSubcarrier?"subcarrier decision-directed tracking, correction "+(subcarrierCorrection*c.sampleRate()/(2*Math.PI))+" Hz, 180-degree ambiguity; ":"fixed subcarrier; ")
                    +(trackTiming?"fractional timing tracking, period "+timingPeriod+" samples, error "+lastTimingError+"; ":"assisted timing; ")
                    +"no lock assessment";
            return result(d,symbols.isEmpty()?"ACQUIRING":"TENTATIVE",explanation,discontinuity,symbols);
        }
    }
}
