package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AmplitudeHistogramTest {
    private static SignalFeatureFactory.Result sample(double scale) {
        int n=1024;float[] iq=new float[n*2];
        for(int i=0;i<n;i++)iq[2*i]=(float)(scale*(i<256?0:i<768?1:2));
        var channel=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var data=new SignalScannerFactory.ChannelData(iq,0,0,0,8192,1,63,0);
        return new QualityFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,channel,data));
    }
    private static List<Double> bins(SignalFeatureFactory.Result result) {
        return result.measurements().stream().filter(m->m.id().startsWith("envelope.relative_histogram.bin."))
                .map(SignalFeatureFactory.Measurement::value).toList();
    }
    @Test void histogramPreservesCountsAndRelativeScaling() {
        var a=sample(1);var b=sample(7);
        assertEquals(32,bins(a).size());assertEquals(1,bins(a).stream().mapToDouble(Double::doubleValue).sum(),1e-12);
        assertEquals(bins(a),bins(b));
        assertEquals(.25,a.measurements().stream().filter(m->m.id().equals("envelope.low_fraction_relative_p90")).findFirst().orElseThrow().value(),1e-12);
        assertTrue(a.measurements().size()<=192);
    }
    @Test void zeroSignalDoesNotInventNormalizedHistogram() {
        var r=sample(0);assertTrue(bins(r).isEmpty());
        assertTrue(r.measurements().stream().noneMatch(m->m.id().equals("envelope.relative_histogram.concentrations")));
    }
}
