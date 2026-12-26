package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShapedRateTest {
    @Test void rootRaisedCosineBpskFundamental() {
        int n=8192,sps=16,span=8; double beta=.35;
        for(int seed=8120;seed<=8122;seed++) {
            var rng=new Random(seed);double[] symbols=new double[n/sps+2*span+2];
            for(int i=0;i<symbols.length;i++)symbols[i]=rng.nextBoolean()?1:-1;
            float[] iq=new float[n*2];
            for(int i=0;i<n;i++) {
                int time=i+span*sps; double signal=0;
                for(int k=-span/2;k<=span/2;k++) {
                    int sym=time/sps+k;double t=(double)(time-sym*sps)/sps;
                    if(Math.abs(t)>span/2.0)continue;
                    double h;if(Math.abs(t)<1e-10)h=1+beta*(4/Math.PI-1);
                    else if(Math.abs(Math.abs(t)-1/(4*beta))<1e-10)
                        h=beta/Math.sqrt(2)*((1+2/Math.PI)*Math.sin(Math.PI/(4*beta))+(1-2/Math.PI)*Math.cos(Math.PI/(4*beta)));
                    else h=(Math.sin(Math.PI*t*(1-beta))+4*beta*t*Math.cos(Math.PI*t*(1+beta)))/(Math.PI*t*(1-16*beta*beta*t*t));
                    signal+=symbols[sym]*h;
                }
                double p=2*Math.PI*73*i/8192;
                iq[2*i]=(float)(signal*Math.cos(p)+.01*rng.nextGaussian());iq[2*i+1]=(float)(signal*Math.sin(p)+.01*rng.nextGaussian());
            }
            var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var data=new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0);
            var result=new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,request,data,new SignalFeatureFactory.RateSearch(100,1500),0));
            assertTrue(result.measurements().stream().anyMatch(m->m.id().matches(".*_(spectrum|autocorrelation)\\.candidate\\.[123]")&&Math.abs(m.value()-512)<=5.12),result.toString());
        }
    }
}
