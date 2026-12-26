package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IndependentRateNoiseTest {
    @Test void noiseOnlyCandidatesAreUnvalidatedAndWithinBounds() {
        int hits=0,spectral=0,correlation=0,n=8192;
        for(int seed=13000;seed<13064;seed++) {
            var random=new Random(seed);float[] iq=new float[n*2];
            for(int i=0;i<iq.length;i++)iq[i]=(float)random.nextGaussian();
            var request=new SignalScannerFactory.ChannelRequest(0,3500,1,127,n);
            var data=new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0);
            var result=new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,request,data,new SignalFeatureFactory.RateSearch(100,3500),0));
            assertTrue(result.explanation().contains("not validated"));
            if(result.status().equals("CANDIDATE"))hits++;
            if(result.measurements().stream().anyMatch(m->m.id().matches(".*_spectrum\\.candidate\\.[123]")))spectral++;
            if(result.measurements().stream().anyMatch(m->m.id().matches(".*_autocorrelation\\.candidate\\.[123]")))correlation++;
            assertTrue(result.measurements().stream().filter(m->m.id().matches(".*_(spectrum|autocorrelation)\\.candidate\\.[123]"))
                    .allMatch(m->m.value()>=100 && m.value()<=3500));
        }
        System.out.println("Independent noise-only rate candidates: "+hits+"/64 windows; spectral="+spectral+", correlation="+correlation);
    }
}
