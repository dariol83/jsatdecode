package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RateBoundaryTest {
    @Test void driftAndThreeSamplesPerSymbol() {
        for(int variant=0;variant<2;variant++) {
            int n=8192,rate=variant==0?512:2730;float[] iq=new float[n*2];var rng=new Random(9401+variant);
            int previous=-1,bit=1;
            for(int i=0;i<n;i++) {
                int symbol=(int)((long)i*rate/8192);if(symbol!=previous){bit=rng.nextBoolean()?1:-1;previous=symbol;}
                double seconds=(double)i/8192,phase=2*Math.PI*(50*seconds+(variant==0?30*seconds*seconds:0));
                iq[2*i]=(float)(bit*Math.cos(phase)+.01*rng.nextGaussian());iq[2*i+1]=(float)(bit*Math.sin(phase)+.01*rng.nextGaussian());
            }
            var req=new SignalScannerFactory.ChannelRequest(0,3500,1,127,n);
            var data=new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0);
            var result=new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,data,new SignalFeatureFactory.RateSearch(100,3500),0));
            assertTrue(result.measurements().stream().anyMatch(m->m.id().matches(".*_spectrum\\.candidate\\.[123]")&&Math.abs(m.value()-rate)<=Math.max(1,rate*.01)),result.toString());
        }
    }
    @Test void noiseOnlyCandidatesRemainExplicitAndBounded() {
        int candidates=0,n=8192;
        for(int seed=9600;seed<9616;seed++) {
            var random=new Random(seed);float[] iq=new float[n*2];
            for(int i=0;i<iq.length;i++)iq[i]=(float)random.nextGaussian();
            var req=new SignalScannerFactory.ChannelRequest(0,3500,1,127,n);
            var data=new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0);
            var result=new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,data,new SignalFeatureFactory.RateSearch(100,3500),0));
            assertTrue(result.explanation().contains("not validated"));
            if(result.status().equals("CANDIDATE"))candidates++;
            assertTrue(result.measurements().stream().filter(m->m.id().matches(".*_spectrum\\.candidate\\.[123]"))
                    .allMatch(m->m.value()>=100 && m.value()<=3500));
        }
        System.out.println("Noise-only rate candidates: "+candidates+"/16 windows");
    }
    @Test void shortWindowIsInsufficient() {
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,512);
        var data=new SignalScannerFactory.ChannelData(new float[1024],0,0,0,8192,1,63,0);
        assertEquals("INSUFFICIENT",new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,data)).status());
    }
}
