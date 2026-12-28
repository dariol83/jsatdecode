package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.List;

/** Initial fixed-parameter, symbol-strobe trials. All outputs remain tentative. */
public final class AssistedDemodulatorFactory implements SignalDemodulatorFactory {
    private static final String ID="jsatdecode.demod.assisted_strobe";
    private static final List<Family> SUPPORTED=List.of(Family.BPSK,Family.QPSK,Family.OQPSK,Family.OOK,Family.FSK2,Family.QAM16);
    @Override public Descriptor descriptor(){return new Descriptor(ID,"0.1",SPI_VERSION,SUPPORTED,
            "Assisted fixed CFO, phase and timing; no carrier/timing tracking, filtering, lock validation or calibrated LLR");}
    @Override public Trial create(Configuration c) {
        if(!SUPPORTED.contains(c.family()))throw new UnsupportedOperationException("Unsupported assisted waveform: "+c.family());
        return new Worker(c);
    }
    private static final class Worker implements Trial {
        private final Configuration c;private final double period,step;
        private long generation=-1,expected,ordinal,previousSource;private int decimation,delay;
        private double phase,nextSymbol,previousI,previousQ,previousFrequency,pendingI,pendingFraction;private long pendingSource;
        private boolean previous,pendingOqpsk;
        Worker(Configuration c){this.c=c;period=c.sampleRate()/c.symbolRate();step=2*Math.PI*(c.carrierOffsetHz()/c.sampleRate());clear();}
        private void clear(){ordinal=0;phase=c.phaseRadians();nextSymbol=c.timingOffsetSamples();previous=false;previousFrequency=0;pendingOqpsk=false;}
        @Override public void reset(){generation=-1;clear();}
        private static String mapping(Family family) {
            return switch(family) {
                case BPSK -> "bit 0 positive I";
                case QPSK -> "I sign then Q sign; positive is 0";
                case OQPSK -> "I sign then Q sign; Q sampled half a symbol after the reported I source position";
                case QAM16 -> "I sign, I inner/outer, Q sign, Q inner/outer; positive and inner are 0";
                case OOK -> "off is 0, on is 1";
                case FSK2 -> "negative discriminator frequency is 0, positive is 1";
                default -> "unsupported mapping";
            };
        }
        @Override public Output accept(ChannelData data) {
            if(data.size()>65536)throw new IllegalArgumentException("At most 65536 samples per trial block");
            if(data.sampleRate()!=c.sampleRate()){reset();return new Output(ID,c.family(),"UNSUPPORTED","Configured sample rate differs from input; trial reset",data.generation(),data.delayInputSamples(),data.decimation(),true,List.of());}
            if(generation==data.generation() && data.decimation()==decimation && data.delayInputSamples()==delay && data.firstInputIndex()<expected)
                return new Output(ID,c.family(),"OVERLAP","Overlapping input rejected without advancing trial",data.generation(),data.delayInputSamples(),data.decimation(),false,List.of());
            boolean discontinuity=generation<0 || generation!=data.generation() || data.firstInputIndex()!=expected || data.decimation()!=decimation || data.delayInputSamples()!=delay || data.transientSamples()>0;
            if(discontinuity)clear();
            try{expected=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)data.size(),data.decimation()));}
            catch(ArithmeticException ex){reset();return new Output(ID,c.family(),"INVALID","Input index overflow",data.generation(),data.delayInputSamples(),data.decimation(),true,List.of());}
            generation=data.generation();decimation=data.decimation();delay=data.delayInputSamples();
            var symbols=new ArrayList<Symbol>();
            for(int k=data.transientSamples();k<data.size();k++) {
                double i=data.i(k),q=data.q(k);
                if(!Double.isFinite(i)||!Double.isFinite(q)){reset();return new Output(ID,c.family(),"INVALID","Non-finite IQ; trial reset",data.generation(),data.delayInputSamples(),data.decimation(),true,List.of());}
                double cos=Math.cos(phase),sin=Math.sin(phase),ri=(i*cos+q*sin)/c.amplitude(),rq=(q*cos-i*sin)/c.amplitude();
                if(!Double.isFinite(ri)||!Double.isFinite(rq)){reset();return new Output(ID,c.family(),"INVALID","Normalised IQ overflow; trial reset",data.generation(),data.delayInputSamples(),data.decimation(),true,List.of());}
                long source=data.firstInputIndex()+(long)k*data.decimation();
                if(previous) {
                    double frequency=Math.atan2(rq*previousI-ri*previousQ,ri*previousI+rq*previousQ);
                    if(nextSymbol<=ordinal) {
                        double fraction=nextSymbol-(ordinal-1),si=previousI+(ri-previousI)*fraction,sq=previousQ+(rq-previousQ)*fraction;
                        double sourceStep=fraction*data.decimation();long whole=(long)Math.floor(sourceStep);
                        long position=previousSource+whole;double sourceFraction=sourceStep-whole;
                        if(c.family()==Family.OQPSK) {
                            if(!pendingOqpsk) {pendingI=si;pendingSource=position;pendingFraction=sourceFraction;pendingOqpsk=true;}
                            else {symbols.add(new Symbol(pendingSource,pendingFraction,pendingI,sq,pendingI,sq));pendingOqpsk=false;}
                            nextSymbol+=period/2;
                        } else {
                            double soft0;Double soft1=null,soft2=null,soft3=null;
                            switch(c.family()) {
                                case BPSK -> soft0=si;
                                case QPSK -> {soft0=si;soft1=sq;}
                                case QAM16 -> {soft0=si;soft1=2-Math.abs(si);soft2=sq;soft3=2-Math.abs(sq);}
                                case OOK -> soft0=c.ookThreshold()-Math.hypot(si,sq);
                                case FSK2 -> soft0=-(previousFrequency+(frequency-previousFrequency)*fraction);
                                default -> throw new IllegalStateException("Unsupported family");
                            }
                            symbols.add(new Symbol(position,sourceFraction,si,sq,soft0,soft1,soft2,soft3));nextSymbol+=period;
                        }
                    }
                    previousFrequency=frequency;
                } else if(nextSymbol==0) nextSymbol+=period;
                previousI=ri;previousQ=rq;previousSource=source;previous=true;ordinal++;
                phase=Math.IEEEremainder(phase+step,2*Math.PI);
            }
            return new Output(ID,c.family(),symbols.isEmpty()?"ACQUIRING":"TENTATIVE",
                    "Assisted fixed strobe/CFO/phase; positive soft metric favours zero; timing and carrier lock not assessed; "+mapping(c.family()),
                    generation,delay,decimation,discontinuity,symbols);
        }
    }
}
