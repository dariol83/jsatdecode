package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Diagnostic matrix preregistered in PHASE2_SYNTHETIC_RATE_MATRIX.md. */
class ShapedRateSweepTest {
    private static double rrc(double t,double beta) {
        if(Math.abs(t)<1e-10)return 1+beta*(4/Math.PI-1);
        if(Math.abs(Math.abs(t)-1/(4*beta))<1e-10)
            return beta/Math.sqrt(2)*((1+2/Math.PI)*Math.sin(Math.PI/(4*beta))+(1-2/Math.PI)*Math.cos(Math.PI/(4*beta)));
        return (Math.sin(Math.PI*t*(1-beta))+4*beta*t*Math.cos(Math.PI*t*(1+beta)))/(Math.PI*t*(1-16*beta*beta*t*t));
    }
    @Test void recordShapedRateEvidence() throws Exception {
        int n=8192,fs=8192;double[] betas={.25,.5};int[] rates={256,512,1024},snrs={30,12,3};
        var csv=new StringBuilder("rolloff,rate_hz,snr_db,spectrum_top3,autocorrelation_top3,cyclic_top3,group_top3\n");
        for(int ib=0;ib<betas.length;ib++)for(int ir=0;ir<rates.length;ir++)for(int is=0;is<snrs.length;is++) {
            int rate=rates[ir],sps=fs/rate;double beta=betas[ib];var random=new Random(41000+100*ib+10*ir+is);
            double[] bits=new double[n/sps+20],signal=new double[n];for(int i=0;i<bits.length;i++)bits[i]=random.nextBoolean()?1:-1;
            double power=0;
            for(int i=0;i<n;i++) {int time=i+8*sps;double sum=0;
                for(int k=-4;k<=4;k++){int symbol=time/sps+k;double t=(double)(time-symbol*sps)/sps;if(Math.abs(t)<=4)sum+=bits[symbol]*rrc(t,beta);}
                signal[i]=sum;power+=sum*sum;
            }
            double sigma=Math.sqrt(power/n/Math.pow(10,snrs[is]/10.0)/2);float[] iq=new float[n*2];
            for(int i=0;i<n;i++){double t=(double)i/fs,p=2*Math.PI*(73*t+15*t*t);
                iq[2*i]=(float)(signal[i]*Math.cos(p)+sigma*random.nextGaussian());iq[2*i+1]=(float)(signal[i]*Math.sin(p)+sigma*random.nextGaussian());}
            var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var data=new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0);
            var result=new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,request,data,new SignalFeatureFactory.RateSearch(100,1500),0));
            double tolerance=Math.max(1,rate*.01);
            boolean spectrum=result.measurements().stream().anyMatch(m->m.id().matches(".*_spectrum\\.candidate\\.[123]")&&Math.abs(m.value()-rate)<=tolerance);
            boolean autocorr=result.measurements().stream().anyMatch(m->m.id().matches(".*_autocorrelation\\.candidate\\.[123]")&&Math.abs(m.value()-rate)<=tolerance);
            boolean cyclic=result.measurements().stream().anyMatch(m->m.id().matches("cyclic\\.delay_product\\.rank\\.[123]\\.frequency")&&Math.abs(m.value()-rate)<=tolerance);
            boolean grouped=result.measurements().stream().anyMatch(m->m.id().matches("rate_group\\.[123]\\.frequency") && Math.abs(m.value()-rate)<=tolerance);
            assertTrue(result.explanation().contains("not validated"));
            csv.append(beta).append(',').append(rate).append(',').append(snrs[is]).append(',').append(spectrum).append(',').append(autocorr).append(',').append(cyclic).append(',').append(grouped).append('\n');
        }
        Path output=Path.of("target","phase2-shaped-rate-sweep.csv");Files.createDirectories(output.getParent());Files.writeString(output,csv);
        assertEquals(19,csv.toString().lines().count());
    }
}
