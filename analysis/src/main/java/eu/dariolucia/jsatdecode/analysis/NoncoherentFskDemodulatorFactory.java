package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Exploratory binary CPFSK discriminator with integer-grid timing acquisition. */
public final class NoncoherentFskDemodulatorFactory implements SignalDemodulatorFactory {
    private static final String ID="jsatdecode.demod.noncoherent_fsk";
    @Override public Descriptor descriptor() { return new Descriptor(ID,"0.1",SPI_VERSION,List.of(Family.FSK2,Family.MSK,Family.GMSK),
            "Noncoherent discriminator, integer-grid timing acquisition and fixed CFO; Gaussian pulse/BT is not estimated; no timing tracking, lock assessment or optimal CPM detector"); }
    @Override public List<Parameter> parameters(Family family) {
        return List.of(new Parameter("deviation_hz","Nominal frequency deviation (0 = symbol rate / 4)","Hz",0,0,200_000_000));
    }
    @Override public Trial create(Configuration c) { return create(c,Map.of()); }
    @Override public Trial create(Configuration c,Map<String,Double> parameters) {
        if(c.family()!=Family.FSK2 && c.family()!=Family.MSK && c.family()!=Family.GMSK)throw new UnsupportedOperationException("Binary FSK, MSK and GMSK only");
        if(parameters.keySet().stream().anyMatch(k->!k.equals("deviation_hz")))throw new IllegalArgumentException("Unknown FSK parameter");
        double period=c.sampleRate()/c.symbolRate();int sps=(int)Math.rint(period);
        if(sps<8 || sps>64 || Math.abs(period-sps)>1e-8)throw new UnsupportedOperationException("Integer 8–64 samples per symbol required");
        double deviation=parameters.getOrDefault("deviation_hz",0.0);if(deviation==0)deviation=c.symbolRate()/4;
        if(!Double.isFinite(deviation) || deviation<=0 || Math.abs(c.carrierOffsetHz())+deviation>=c.sampleRate()/2)throw new IllegalArgumentException("Invalid deviation");
        if((c.family()==Family.MSK || c.family()==Family.GMSK) && Math.abs(deviation-c.symbolRate()/4)>c.symbolRate()*1e-6)
            throw new UnsupportedOperationException("MSK/GMSK require modulation index 0.5 and nominal deviation symbol rate / 4");
        return new Worker(c,sps,deviation);
    }
    private static final class Worker implements Trial {
        private final Configuration c;private final int sps;private final double deviation;
        private final double[] ring,energy;private final int[] counts;
        private long generation=-1,expected,origin,ordinal;private int decimation,delay,phase=-1;private boolean previous;
        private double pi,pq,sum;
        Worker(Configuration c,int sps,double deviation){this.c=c;this.sps=sps;this.deviation=deviation;ring=new double[sps];energy=new double[sps];counts=new int[sps];}
        public void reset(){generation=-1;}
        private void initialise(ChannelData d) {
            java.util.Arrays.fill(ring,0);java.util.Arrays.fill(energy,0);java.util.Arrays.fill(counts,0);
            sum=0;ordinal=0;phase=-1;previous=false;origin=d.firstInputIndex()+(long)d.transientSamples()*d.decimation();
        }
        private Output result(ChannelData d,String status,String text,boolean discontinuity,List<Symbol> symbols) {
            return new Output(ID,c.family(),status,text,d.generation(),d.delayInputSamples(),d.decimation(),discontinuity,symbols);
        }
        @Override public Output accept(ChannelData d) {
            if(d.size()>65536)throw new IllegalArgumentException("At most 65536 samples");
            if(d.sampleRate()!=c.sampleRate()){reset();return result(d,"UNSUPPORTED","Sample rate differs",true,List.of());}
            if(generation==d.generation() && d.decimation()==decimation && d.delayInputSamples()==delay && d.firstInputIndex()<expected)
                return result(d,"OVERLAP","Overlapping samples rejected",false,List.of());
            boolean gap=generation<0 || generation!=d.generation() || d.firstInputIndex()!=expected || d.decimation()!=decimation || d.delayInputSamples()!=delay || d.transientSamples()>0;
            try{expected=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.size(),d.decimation()));}
            catch(ArithmeticException ex){reset();return result(d,"INVALID","Input index overflow",true,List.of());}
            if(gap)initialise(d);generation=d.generation();decimation=d.decimation();delay=d.delayInputSamples();
            var out=new ArrayList<Symbol>();
            for(int k=d.transientSamples();k<d.size();k++) {
                double i=d.i(k),q=d.q(k);
                if(!Double.isFinite(i)||!Double.isFinite(q)){reset();return result(d,"INVALID","Non-finite IQ",true,List.of());}
                if(previous) {
                    double v=Math.atan2(q*pi-i*pq,i*pi+q*pq)*c.sampleRate()/(2*Math.PI)-c.carrierOffsetHz();
                    int slot=(int)(ordinal%sps);sum+=v-ring[slot];ring[slot]=v;
                    if(ordinal>=sps) {
                        double avg=sum/sps;int bin=(int)(ordinal%sps);
                        if(phase<0) {
                            energy[bin]+=avg*avg;counts[bin]++;
                            if(ordinal>=129L*sps) {
                                phase=0;for(int x=1;x<sps;x++)if(energy[x]/Math.max(1,counts[x])>energy[phase]/Math.max(1,counts[phase]))phase=x;
                            }
                        }
                        if(phase==bin) {
                            double position=(ordinal-(sps-1)/2.0)*decimation;long whole=(long)Math.floor(position);
                            double metric=Math.max(-8,Math.min(8,avg/deviation));
                            out.add(new Symbol(Math.addExact(origin,whole),position-whole,metric,0,-metric,null));
                        }
                    }
                }
                pi=i;pq=q;previous=true;ordinal++;
            }
            return result(d,out.isEmpty()?"ACQUIRING":"TENTATIVE","Noncoherent frequency discriminator; nominal deviation "+deviation+" Hz; fixed CFO and integer-grid timing, no lock assessment; positive metric favours zero",gap,out);
        }
    }
}
