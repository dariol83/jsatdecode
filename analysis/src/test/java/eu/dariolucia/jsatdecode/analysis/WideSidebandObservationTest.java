package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WideSidebandObservationTest {
    private static final int N=8192,FS=8192;
    private static SignalFeatureFactory.Result sample(double carrier,boolean includeCarrier,int leftLo,int leftHi,int rightLo,int rightHi,int seed) {
        double[] r=new double[N],q=new double[N];var rng=new Random(seed);
        if(includeCarrier)add(r,q,carrier,1,rng.nextDouble()*2*Math.PI);
        if(leftLo>0)for(int f=leftLo;f<=leftHi;f+=4)add(r,q,carrier-f,.01,rng.nextDouble()*2*Math.PI);
        if(rightLo>0)for(int f=rightLo;f<=rightHi;f+=4)add(r,q,carrier+f,.01,rng.nextDouble()*2*Math.PI);
        float[] iq=new float[2*N];for(int i=0;i<N;i++){iq[2*i]=(float)(r[i]+.001*rng.nextGaussian());iq[2*i+1]=(float)(q[i]+.001*rng.nextGaussian());}
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,N);
        return new SpectralFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,
                new SignalScannerFactory.ChannelData(iq,0,0,0,FS,1,63,0)));
    }
    private static void add(double[] r,double[] q,double frequency,double amplitude,double phase) {
        for(int i=0;i<N;i++){double p=2*Math.PI*frequency*i/FS+phase;r[i]+=amplitude*Math.cos(p);q[i]+=amplitude*Math.sin(p);}
    }
    private static double value(SignalFeatureFactory.Result r,String id) {
        return r.measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow(()->new AssertionError("Missing "+id+" in "+r)).value();
    }
    @Test void residualCarrierBroadSymmetricLobesAreMeasured() {
        var r=sample(128,true,200,400,200,400,3101);String p="wide_sideband.peak.";
        assertEquals(128,value(r,p+"reference_offset"),1);
        assertEquals(1,value(r,p+"left.detected"));assertEquals(1,value(r,p+"right.detected"));
        assertEquals(-300,value(r,p+"left.centroid_offset"),20);assertEquals(300,value(r,p+"right.centroid_offset"),20);
        assertEquals(180,value(r,p+"left.width_90"),40);assertEquals(180,value(r,p+"right.width_90"),40);
        assertEquals(.0051,value(r,p+"left.excess_power"),.0015);assertEquals(.0051,value(r,p+"right.excess_power"),.0015);
        assertEquals(0,value(r,p+"pair.left_right_power"),1.5);
        assertEquals(10*Math.log10(1/.0102),value(r,p+"pair.carrier_to_sidebands"),2.0);
        assertTrue(value(r,p+"left.peak_bin_fraction")<.2);
        System.out.printf(java.util.Locale.ROOT,"Wide residual fixture: centroid %.1f/%.1f Hz, width %.1f/%.1f Hz, L/R %.2f dB, carrier/sidebands %.2f dB%n",
                value(r,p+"left.centroid_offset"),value(r,p+"right.centroid_offset"),value(r,p+"left.width_90"),value(r,p+"right.width_90"),
                value(r,p+"pair.left_right_power"),value(r,p+"pair.carrier_to_sidebands"));
    }
    @Test void suppressedCarrierUsesChannelCentreReference() {
        var r=sample(0,false,200,400,200,400,3102);String p="wide_sideband.center.";
        assertEquals(1,value(r,p+"left.detected"));assertEquals(1,value(r,p+"right.detected"));
        assertEquals(-300,value(r,p+"left.centroid_offset"),20);assertEquals(300,value(r,p+"right.centroid_offset"),20);
        assertTrue(r.measurements().stream().noneMatch(m->m.id().equals(p+"pair.carrier_to_sidebands")));
    }
    @Test void oneSidedAndEdgeTruncatedRegionsAreDistinct() {
        var one=sample(0,true,0,0,200,400,3103);String p="wide_sideband.peak.";
        assertEquals(0,value(one,p+"left.detected"));assertEquals(1,value(one,p+"right.detected"));
        assertTrue(one.measurements().stream().noneMatch(m->m.id().equals(p+"pair.mean_offset")));
        var edge=sample(0,true,0,0,850,998,3104);
        assertEquals(1,value(edge,p+"right.detected"));assertEquals(1,value(edge,p+"right.edge_truncated"));
    }
    @Test void pureCarrierAndNoiseDoNotInventWidePair() {
        var cw=sample(0,true,0,0,0,0,3105);String p="wide_sideband.center.";
        assertEquals(0,value(cw,p+"left.detected"));assertEquals(0,value(cw,p+"right.detected"));
        var noise=sample(0,false,0,0,0,0,3106);
        assertFalse(value(noise,p+"left.detected")==1 && value(noise,p+"right.detected")==1);
    }
    @Test void asymmetricAndOffBinCarrierRemainMeasurable() {
        var r=sample(127.35,true,180,360,240,480,3110);String p="wide_sideband.peak.";
        assertEquals(127,value(r,p+"reference_offset"),1);
        assertEquals(-270,value(r,p+"left.centroid_offset"),25);
        assertEquals(360,value(r,p+"right.centroid_offset"),25);
        assertEquals(90,value(r,p+"pair.offset_asymmetry"),35);
        assertEquals(10*Math.log10(46.0/61),value(r,p+"pair.left_right_power"),2);
        System.out.printf(java.util.Locale.ROOT,"Wide asymmetrical off-bin fixture: peak %.1f Hz, centroid %.1f/%.1f Hz, asymmetry %.1f Hz, L/R %.2f dB%n",
                value(r,p+"reference_offset"),value(r,p+"left.centroid_offset"),value(r,p+"right.centroid_offset"),
                value(r,p+"pair.offset_asymmetry"),value(r,p+"pair.left_right_power"));
    }
    @Test void independentNoiseWindowsDoNotInventWidePair() {
        for(int seed=3200;seed<3232;seed++) {
            var r=sample(0,false,0,0,0,0,seed);String p="wide_sideband.center.";
            assertFalse(value(r,p+"left.detected")==1 && value(r,p+"right.detected")==1,"seed "+seed);
        }
    }
    @Test void broadSymmetricEvidenceAddsAnExplicitAlternative() {
        var spectral=sample(128,true,200,400,200,400,3101);
        var input=new SignalFeatureFactory.Result("test","OBSERVED","",java.util.List.of(
                new SignalFeatureFactory.Measurement("envelope.coefficient_of_variation",.02,"",null,"fixture"),
                new SignalFeatureFactory.Measurement("phase_increment.coherence",.99999,"",null,"fixture")),java.util.List.of());
        var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(java.util.List.of(input,spectral));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("Residual-carrier PCM/PSK/PM") && h.status().equals("ALTERNATIVE")));
    }

    @Test void binaryPhaseModulatedSubcarrierProducesBroadSidebands() {
        var random=new Random(4101);float[] iq=new float[2*N];int bit=1;
        for(int i=0;i<N;i++) {
            if(i%128==0)bit=random.nextBoolean()?1:-1;
            double phase=2*Math.PI*128*i/FS+.6*bit*Math.cos(2*Math.PI*300*i/FS);
            iq[2*i]=(float)(Math.cos(phase)+.001*random.nextGaussian());
            iq[2*i+1]=(float)(Math.sin(phase)+.001*random.nextGaussian());
        }
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,N);
        var r=new SpectralFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,
                new SignalScannerFactory.ChannelData(iq,0,0,0,FS,1,63,0)));
        String p="wide_sideband.peak.";
        assertEquals(128,value(r,p+"reference_offset"),1);
        assertEquals(1,value(r,p+"left.detected"));assertEquals(1,value(r,p+"right.detected"));
        assertEquals(-300,value(r,p+"left.centroid_offset"),55);assertEquals(300,value(r,p+"right.centroid_offset"),55);
        assertEquals(0,value(r,p+"pair.left_right_power"),2);
    }

}
