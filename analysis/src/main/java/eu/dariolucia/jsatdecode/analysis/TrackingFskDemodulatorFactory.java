package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Noncoherent binary/4-level FSK and Gaussian CPFSK with fractional timing and frequency tracking. */
public final class TrackingFskDemodulatorFactory implements SignalDemodulatorFactory {
    private static final String ID = "jsatdecode.demod.tracking_fsk";
    private static final List<Family> FAMILIES = List.of(Family.FSK2, Family.FSK4, Family.MSK, Family.GMSK);

    @Override public Descriptor descriptor() {
        return new Descriptor(ID, "0.1", SPI_VERSION, FAMILIES,
                "Noncoherent phase discriminator, optional Gaussian receive filter, fractional Gardner timing, decision-directed frequency tracking and Gaussian sequence detection; no calibrated lock or optimal CPM sequence detector");
    }
    @Override public List<Parameter> parameters(Family family) {
        if (!FAMILIES.contains(family)) return List.of();
        double bt = family == Family.GMSK ? .3 : 0;
        return List.of(new Parameter("deviation_hz", "Frequency deviation (0 = symbol rate / 4)", "Hz", 0, 0, 200_000_000),
                new Parameter("gaussian_bt", "Gaussian BT (0 = rectangular)", "", bt, 0, 2),
                new Parameter("timing_gain", "Timing phase gain", "", .12, 0, .5),
                new Parameter("timing_rate_gain", "Timing rate gain", "", .002, 0, .02),
                new Parameter("frequency_gain", "Frequency tracking gain", "", .002, 0, .1));
    }
    @Override public Trial create(Configuration c) { return create(c, Map.of()); }
    @Override public Trial create(Configuration c, Map<String, Double> parameters) {
        Objects.requireNonNull(c); Objects.requireNonNull(parameters);
        if (!FAMILIES.contains(c.family())) throw new UnsupportedOperationException("Binary/4-level FSK, MSK and GMSK only");
        for (String key : parameters.keySet()) if (!key.equals("deviation_hz") && !key.equals("gaussian_bt") && !key.equals("timing_gain") && !key.equals("timing_rate_gain") && !key.equals("frequency_gain"))
            throw new IllegalArgumentException("Unknown FSK parameter: " + key);
        double period = c.sampleRate()/c.symbolRate();
        if (period < 4 || period > 64) throw new UnsupportedOperationException("Requires 4–64 channel samples per symbol");
        double deviation = parameters.getOrDefault("deviation_hz", 0.0);
        double bt = parameters.getOrDefault("gaussian_bt", c.family() == Family.GMSK ? .3 : 0.0);
        double timingGain=parameters.getOrDefault("timing_gain",.12), rateGain=parameters.getOrDefault("timing_rate_gain",.002), frequencyGain=parameters.getOrDefault("frequency_gain",.002);
        if(!Double.isFinite(timingGain) || timingGain<0 || timingGain>.5 || !Double.isFinite(rateGain) || rateGain<0 || rateGain>.02 || !Double.isFinite(frequencyGain) || frequencyGain<0 || frequencyGain>.1)
            throw new IllegalArgumentException("Invalid tracking gain");
        if (deviation == 0) deviation = c.symbolRate()/4;
        if (!Double.isFinite(deviation) || deviation < c.symbolRate()*1e-6 || Math.abs(c.carrierOffsetHz()) + deviation*(c.family()==Family.FSK4 ? 3 : 1) >= c.sampleRate()/2)
            throw new IllegalArgumentException("Invalid deviation or frequency range");
        if (!Double.isFinite(bt) || bt < 0 || bt > 2 || bt > 0 && bt < .2)
            throw new UnsupportedOperationException("Gaussian BT must be 0 (rectangular) or between 0.2 and 2");
        if (c.family() == Family.FSK4 && bt != 0) throw new UnsupportedOperationException("Gaussian 4-FSK sequence detection is not supported");
        if (c.family() == Family.GMSK && bt == 0 || c.family() == Family.MSK && bt != 0)
            throw new UnsupportedOperationException("GMSK requires Gaussian shaping; MSK requires rectangular shaping");
        if ((c.family() == Family.MSK || c.family() == Family.GMSK) && Math.abs(deviation-c.symbolRate()/4) > c.symbolRate()*1e-6)
            throw new UnsupportedOperationException("MSK/GMSK require modulation index 0.5");
        return new Worker(c, period, deviation, bt, timingGain, rateGain, frequencyGain);
    }
    private static final class Worker implements Trial {
        private final Configuration c; private final double nominal, deviation, bt, filterDelay, timingGain, rateGain, frequencyGain;
        private final double[] taps, discriminator, filtered = new double[1024], timing = new double[1024], weights=new double[5], decisions=new double[4];
        private long generation = -1, expected, origin, ordinal; private int decimation, delay;
        private boolean previous; private double pi, pq, next, period, centre, positiveEvidence, negativeEvidence;
        private GaussianDetector detector;
        Worker(Configuration c, double nominal, double deviation, double bt, double timingGain, double rateGain, double frequencyGain) {
            this.c=c; this.nominal=nominal; this.deviation=deviation; this.bt=bt;this.timingGain=timingGain;this.rateGain=rateGain;this.frequencyGain=frequencyGain;
            if (bt == 0) taps=new double[]{1};
            else {
                // Gaussian filter with 3-sigma tails; sigma is in symbol periods.
                double sigma=Math.sqrt(Math.log(2))/(2*Math.PI*bt)*nominal;
                int half=(int)Math.ceil(3*sigma);taps=new double[2*half+1];double sum=0;
                for(int k=-half;k<=half;k++){double x=k/sigma;taps[k+half]=Math.exp(-x*x/2);sum+=taps[k+half];}
                for(int k=0;k<taps.length;k++)taps[k]/=sum;
            }
            filterDelay=(taps.length-1)/2.0;discriminator=new double[taps.length];
            // Response at symbol centres of a Gaussian transmit pulse convolved
            // with this Gaussian filter; past-symbol ISI is removed from the
            // frequency residual used by the slowly adapting centre estimator.
            if(bt==0)weights[0]=1;
            else {
                double sigma=Math.sqrt(2)*Math.sqrt(Math.log(2))/(2*Math.PI*bt);
                for(int k=0;k<weights.length;k++)for(int j=0;j<100;j++) {
                    double t=k-.5+(j+.5)/100.0;
                    weights[k]+=Math.exp(-t*t/(2*sigma*sigma))/(Math.sqrt(2*Math.PI)*sigma*100);
                }
            }
        }
        @Override public void reset() { generation=-1; }
        private void initialise(ChannelData d) {
            java.util.Arrays.fill(discriminator,0);java.util.Arrays.fill(filtered,0);java.util.Arrays.fill(timing,0);
            ordinal=0;previous=false;origin=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.transientSamples(),d.decimation()));
            period=nominal;next=filterDelay+c.timingOffsetSamples();
            while(next<2*filterDelay+nominal/2+2) next+=nominal;
            java.util.Arrays.fill(decisions,0);centre=c.carrierOffsetHz();positiveEvidence=0;negativeEvidence=0;
            detector=bt>0?new GaussianDetector(weights):null;
        }
        private double interp(double[] samples,double position) {
            long index=(long)Math.floor(position);double fraction=position-index;
            return samples[(int)(index&1023)]*(1-fraction)+samples[(int)((index+1)&1023)]*fraction;
        }
        private Output result(ChannelData d,String status,String text,boolean reset,List<Symbol> symbols) {
            return new Output(ID,c.family(),status,text,d.generation(),d.delayInputSamples(),d.decimation(),reset,symbols);
        }
        @Override public Output accept(ChannelData d) {
            if(d.size()>65536)throw new IllegalArgumentException("At most 65536 samples");
            if(d.sampleRate()!=c.sampleRate()){reset();return result(d,"UNSUPPORTED","Sample rate differs",true,List.of());}
            if(generation==d.generation() && d.decimation()==decimation && d.delayInputSamples()==delay && d.firstInputIndex()<expected)
                return result(d,"OVERLAP","Overlapping samples rejected",false,List.of());
            boolean gap=generation<0 || generation!=d.generation() || d.firstInputIndex()!=expected || d.decimation()!=decimation || d.delayInputSamples()!=delay || d.transientSamples()>0;
            try {
                expected=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.size(),d.decimation()));
                if(gap)initialise(d);
            } catch(ArithmeticException ex) { reset();return result(d,"INVALID","Input index overflow",true,List.of()); }
            generation=d.generation();decimation=d.decimation();delay=d.delayInputSamples();var out=new ArrayList<Symbol>();
            for(int k=d.transientSamples();k<d.size();k++) {
                double i=d.i(k),q=d.q(k);
                if(!Double.isFinite(i)||!Double.isFinite(q)){reset();return result(d,"INVALID","Non-finite IQ",true,List.of());}
                if(Math.hypot(i,q)<c.amplitude()*1e-9){reset();return result(d,"INSUFFICIENT","Near-zero input; frequency is not observable and recovery was reset",true,List.of());}
                double v=previous ? Math.atan2(q*pi-i*pq,i*pi+q*pq)*c.sampleRate()/(2*Math.PI) : c.carrierOffsetHz();
                pi=i;pq=q;previous=true;
                discriminator[(int)(ordinal%taps.length)]=v;
                double f=0;for(int j=0;j<taps.length;j++) {
                    long index=ordinal-j;if(index>=0) f+=taps[j]*discriminator[(int)(index%taps.length)];
                }
                filtered[(int)(ordinal&1023)]=f;
                // For narrow Gaussian pulses, timing on the doubly smoothed
                // decoder signal can be too weak. Use a short discriminator
                // average aligned to the matched-filter group delay instead.
                if(bt>0 && bt<.3 && ordinal>=(long)filterDelay+2) {
                    long j=ordinal-(long)filterDelay;double average=0;
                    for(int t=-2;t<=2;t++)average+=discriminator[(int)((j+t)%taps.length)];
                    timing[(int)(ordinal&1023)]=average/5;
                } else timing[(int)(ordinal&1023)]=f;
                if(next+nominal/2+1<=ordinal) {
                    double sample=interp(filtered,next)-centre;
                    double mid=interp(timing,next)-centre;
                    double early=interp(timing,next-nominal/2)-centre,late=interp(timing,next+nominal/2)-centre;
                    double error=mid*(late-early)/(deviation*deviation);
                    error=Math.max(-1,Math.min(1,error));
                    double offset=(next-filterDelay-.5)*decimation;
                    if(offset>=0 && Double.isFinite(offset)) {
                        long whole=(long)Math.floor(offset);long source;
                        try{source=Math.addExact(origin,whole);}catch(ArithmeticException ex){reset();return result(d,"INVALID","Output index overflow",true,List.of());}
                        double metric=Math.max(-8,Math.min(8,sample/deviation));
                        positiveEvidence=.999*positiveEvidence+(metric>.15?1:0);
                        negativeEvidence=.999*negativeEvidence+(metric<-.15?1:0);
                        boolean varying=positiveEvidence>=2 && negativeEvidence>=2;
                        Double second=c.family()==Family.FSK4?Math.abs(metric)-2:null;
                        if(detector==null) { if(varying)out.add(new Symbol(source,offset-whole,metric,0,-metric,second)); }
                        else { Symbol decoded=detector.accept(source,offset-whole,metric);if(decoded!=null && varying)out.add(decoded); }
                    }
                    double decision=c.family()==Family.FSK4 ? (sample>=0?1:-1)*(Math.abs(sample)>2*deviation?3:1) : Math.signum(sample);
                    double predicted=weights[0]*decision;
                    for(int j=0;j<decisions.length;j++)predicted+=weights[j+1]*decisions[j];
                    if(Math.abs(sample)>.1*deviation) {
                        centre+=frequencyGain*(sample-deviation*predicted);
                        double bound=deviation*.75;
                        centre=Math.max(c.carrierOffsetHz()-bound,Math.min(c.carrierOffsetHz()+bound,centre));
                    }
                    System.arraycopy(decisions,0,decisions,1,decisions.length-1);decisions[0]=decision;
                    period=Math.max(nominal*.98,Math.min(nominal*1.02,period+rateGain*error));
                    next+=period+timingGain*error;
                }
                ordinal++;
            }
            return result(d,out.isEmpty()?(ordinal>=32*nominal && (positiveEvidence<2 || negativeEvidence<2)?"INSUFFICIENT":"ACQUIRING"):"TENTATIVE","Noncoherent FSK; Gaussian BT "+bt+", deviation "+deviation+" Hz; estimated period "+period+" samples, frequency centre "+centre+" Hz; I is normalized discriminator frequency, Q is zero; no lock assertion; positive uncalibrated soft metric favours zero",gap,out);
        }
    }

    /** Bounded 16-state max-log sequence detector for the symmetric five-symbol
     * Gaussian discriminator response. The traceback delay is in addition to
     * receive-filter latency; returned positions still refer to the original
     * centre of the detected symbol, not the later decision instant. */
    private static final class GaussianDetector {
        private static final int DEPTH=32, RING=64;
        private final double[] weights, costs=new double[16], next=new double[16], values=new double[RING], fractions=new double[RING];
        private final long[] positions=new long[RING];
        private final byte[][] predecessor=new byte[RING][16];
        private long ordinal;
        GaussianDetector(double[] weights){this.weights=weights;}
        private static double level(int bit){return bit==0?-1:1;}
        Symbol accept(long position,double fraction,double value) {
            int slot=(int)(ordinal%RING);values[slot]=value;positions[slot]=position;fractions[slot]=fraction;
            if(ordinal>=4) {
                java.util.Arrays.fill(next,Double.POSITIVE_INFINITY);
                double observed=values[(int)((ordinal-2)%RING)], minimum=Double.POSITIVE_INFINITY;
                for(int state=0;state<16;state++)for(int bit=0;bit<2;bit++) {
                    int target=((state<<1)|bit)&15;
                    double estimate=weights[0]*level((state>>1)&1)+weights[1]*(level((state>>2)&1)+level(state&1))
                            +weights[2]*(level((state>>3)&1)+level(bit));
                    double error=observed-estimate, candidate=costs[state]+error*error;
                    if(candidate<next[target]){next[target]=candidate;predecessor[slot][target]=(byte)state;}
                }
                for(double cost:next)minimum=Math.min(minimum,cost);
                for(int state=0;state<16;state++)costs[state]=next[state]-minimum;
            }
            Symbol result=null;
            if(ordinal>=DEPTH+4) {
                double zero=Double.POSITIVE_INFINITY,one=Double.POSITIVE_INFINITY;
                for(int state=0;state<16;state++) {
                    int trace=state;
                    for(int step=0;step<DEPTH;step++)trace=predecessor[(int)((ordinal-step)%RING)][trace]&0xff;
                    if((trace&1)==0)zero=Math.min(zero,costs[state]);else one=Math.min(one,costs[state]);
                }
                double soft;
                if(!Double.isFinite(zero))soft=-1;else if(!Double.isFinite(one))soft=1;
                else soft=Math.max(-8,Math.min(8,one-zero));
                int output=(int)((ordinal-DEPTH)%RING);
                result=new Symbol(positions[output],fractions[output],values[output],0,soft,null);
            }
            ordinal++;return result;
        }
    }
}
