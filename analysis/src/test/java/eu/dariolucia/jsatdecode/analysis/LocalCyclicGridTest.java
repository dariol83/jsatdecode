package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Preregistered local cyclic-grid diagnostic. */
class LocalCyclicGridTest {
    private static SignalFeatureFactory.Result sample(int seed,double minimum,double maximum) {
        int n=8192,fs=8192,symbol=1;float[] iq=new float[n*2];var random=new Random(seed);
        for(int i=0;i<n;i++) {
            if(i%16==0)symbol=random.nextBoolean()?1:-1;
            double p=2*Math.PI*73*i/fs;
            iq[2*i]=(float)(symbol*Math.cos(p)+.01*random.nextGaussian());
            iq[2*i+1]=(float)(symbol*Math.sin(p)+.01*random.nextGaussian());
        }
        var channel=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var data=new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0);
        return new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,channel,data,
                new SignalFeatureFactory.RateSearch(minimum,maximum),0));
    }
    private static SignalFeatureFactory.Measurement get(SignalFeatureFactory.Result r,String id) {
        return r.measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow();
    }
    @Test void boundedGridUsesWindowResolutionAndPreservesCentre() throws Exception {
        var csv=new StringBuilder("seed,grid_top3_matches_rate\n");
        for(int seed=39000;seed<39010;seed++) {
            var r=sample(seed,100,1500);boolean matched=false;
            for(int i=1;i<=3;i++) {
                String id="cyclic.delay_product.candidate."+i;
                var f=r.measurements().stream().filter(m->m.id().equals(id+".local_grid.frequency")).findFirst();
                if(f.isEmpty())continue;
                double centre=get(r,id+".frequency").value(), frequency=f.get().value();
                assertTrue(Math.abs(frequency-centre)<=1.000001 && frequency>=100 && frequency<=1500);
                assertEquals(8,f.get().uncertainty(),1e-12);
                assertTrue(get(r,id+".local_grid.strength").value()>=get(r,id+".strength").value());
                assertEquals(3,get(r,id+".local_grid.trials").value());
                matched|=Math.abs(frequency-512)<=5.12;
            }
            csv.append(seed).append(',').append(matched).append('\n');
        }
        Files.writeString(Path.of("target","phase2-local-cyclic-grid.csv"),csv);
    }
    @Test void searchBoundaryLimitsGridAndIsMarked() {
        var r=sample(39000,512,513);String id="cyclic.delay_product.candidate.1";
        assertEquals(512,get(r,id+".frequency").value());
        assertEquals(2,get(r,id+".local_grid.trials").value());
        assertEquals(1,get(r,id+".local_grid.edge").value());
    }
}
