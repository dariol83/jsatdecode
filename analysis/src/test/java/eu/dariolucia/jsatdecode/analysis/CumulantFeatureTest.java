package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CumulantFeatureTest {
    private static double measure(float[] iq,String id) {
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,iq.length/2);
        var data=new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0);
        return new ModulationFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,data))
                .measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow().value();
    }
    @Test void constantModulusReferenceAndGaussianNoise() {
        int n=8192;float[] bpsk=new float[2*n],qpsk=new float[2*n],noise=new float[2*n];
        var random=new Random(31941);
        for(int i=0;i<n;i++) {
            bpsk[2*i]=(i%2==0?1:-1);
            qpsk[2*i]=(float)((i%2==0?1:-1)/Math.sqrt(2));
            qpsk[2*i+1]=(float)((i%4<2?1:-1)/Math.sqrt(2));
            noise[2*i]=(float)random.nextGaussian();noise[2*i+1]=(float)random.nextGaussian();
        }
        assertEquals(2,measure(bpsk,"cumulant.abs_c40_normalized"),1e-8);
        assertEquals(-2,measure(bpsk,"cumulant.c42_normalized"),1e-8);
        assertEquals(1,measure(qpsk,"cumulant.abs_c40_normalized"),1e-6);
        assertEquals(-1,measure(qpsk,"cumulant.c42_normalized"),1e-6);
        assertEquals(0,measure(noise,"cumulant.abs_c40_normalized"),.08);
        assertEquals(0,measure(noise,"cumulant.c42_normalized"),.08);
    }
}
