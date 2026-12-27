package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RateAutocorrelationMetricsTest {
    @Test void periodicEnvelopeReportsMeasuredLinearCorrelationStrengthAndWidth() {
        int n=4096, fs=8192;float[] iq=new float[n*2];
        for(int i=0;i<n;i++) {
            double a=i%32<16?1:0,phase=2*Math.PI*73*i/fs;
            iq[2*i]=(float)(a*Math.cos(phase));iq[2*i+1]=(float)(a*Math.sin(phase));
        }
        var channel=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var data=new SignalScannerFactory.ChannelData(iq,0,0,0,fs,1,63,0);
        var result=new RateFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,channel,data,
                new SignalFeatureFactory.RateSearch(100,1500),0));
        var peak=result.measurements().stream().filter(m->m.id().equals("envelope_autocorrelation.candidate.1")).findFirst().orElseThrow();
        assertEquals(256,peak.value(),1e-9);
        assertEquals(fs/(32.0*31),peak.uncertainty(),1e-9);
        double strength=result.measurements().stream().filter(m->m.id().equals(peak.id()+".relative_strength")).findFirst().orElseThrow().value();
        assertEquals((n-32.0)/n,strength,1e-6);
        var width=result.measurements().stream().filter(m->m.id().equals(peak.id()+".half_peak_lag_width")).findFirst().orElseThrow();
        assertTrue(width.value()>=1 && width.value()<32);
        assertTrue(width.method().contains("clipped"));
    }
}
