package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Fixed high-SNR rectangular-pulse sanity cases; not a full classifier matrix. */
class ModulationFusionTest {
    @Test void highAmplitudeVariationDoesNotDiscardStrongPskEvidence() {
        var m=List.of(new SignalFeatureFactory.Measurement("envelope.coefficient_of_variation",.4,"ratio",null,"fixture"),
                new SignalFeatureFactory.Measurement("phase_increment.coherence",.6,"ratio",null,"fixture"),
                new SignalFeatureFactory.Measurement("power2.peak_to_median",35,"dB",null,"fixture"),
                new SignalFeatureFactory.Measurement("power2.peak_fraction",.28,"fraction",null,"fixture"));
        var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(
                List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",m,List.of())));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("PSK family") && h.status().equals("ALTERNATIVE")));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("Unknown or overlapping signals")));
        assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
    }
    @Test void negativeInputsNeverBecomeValidated() {
        int n=4096, rate=8192;
        for (int kind=0;kind<4;kind++) {
            float[] iq=new float[n*2];var random=new Random(1228+kind);
            for(int i=0;i<n;i++) {
                if(kind==0){iq[2*i]=(float)random.nextGaussian();iq[2*i+1]=(float)random.nextGaussian();}
                else if(kind==1){double a=2*Math.PI*300*i/rate,b=2*Math.PI*1100*i/rate;iq[2*i]=(float)(Math.cos(a)+Math.cos(b));iq[2*i+1]=(float)(Math.sin(a)+Math.sin(b));}
                else if(kind==2){double phase=2*Math.PI*(100.0*i/rate+900.0*i*i/(2.0*rate*n));double gate=i>500&&i<900?1:0;iq[2*i]=(float)(gate*Math.cos(phase));iq[2*i+1]=(float)(gate*Math.sin(phase));}
                else if(i%257==0)iq[2*i]=1;
            }
            var request=new SignalScannerFactory.ChannelRequest(0,3000,1,127,n);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,rate,1,63,0));
            var evidence=new ArrayList<SignalFeatureFactory.Result>();
            evidence.add(new SpectralFeatureFactory().create().analyse(input));
            evidence.add(new ModulationFeatureFactory().create().analyse(input));
            evidence.add(new PowerLineFeatureFactory().create().analyse(input));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            assertNotEquals("VALIDATED",result.status());
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
        }
    }

    @Test void suppressedCarrierBpskAndQpskRemainPlausibleWithoutACarrierPeak() {
        for (int order : new int[]{2,4}) for (int seed=0;seed<4;seed++) {
            int n=8192, rate=8192;float[] iq=new float[n*2];var random=new Random(11001+seed);int symbol=0;
            for(int i=0;i<n;i++) {
                if(i%16==0)symbol=random.nextInt(order);
                double phase=2*Math.PI*symbol/order + 2*Math.PI*90*i/rate;
                iq[2*i]=(float)(Math.cos(phase)+.01*random.nextGaussian());
                iq[2*i+1]=(float)(Math.sin(phase)+.01*random.nextGaussian());
            }
            var request=new SignalScannerFactory.ChannelRequest(0,3000,1,127,n);
            var data=new SignalScannerFactory.ChannelData(iq,0,0,0,rate,1,63,0);
            var input=new SignalFeatureFactory.Input(1,request,data);
            var evidence=new ArrayList<SignalFeatureFactory.Result>();
            evidence.add(new SpectralFeatureFactory().create().analyse(input));
            evidence.add(new ModulationFeatureFactory().create().analyse(input));
            evidence.add(new PowerLineFeatureFactory().create().analyse(input));
            var combiner=(SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create();
            var result=combiner.combine(evidence);
            String expected=order==2?"BPSK":"QPSK/OQPSK";
            assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals(expected)),result.toString());
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
        }
    }
}
