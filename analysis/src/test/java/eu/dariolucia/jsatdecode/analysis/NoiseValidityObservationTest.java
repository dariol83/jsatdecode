package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NoiseValidityObservationTest {
    private static final int N=8192, FS=8192;
    private static SignalFeatureFactory.Result sample(int seed,int mode,int bandwidth) {
        Random rng=new Random(seed);float[] iq=new float[2*N];double pi=0,pq=0;
        for(int i=0;i<N;i++) {
            double x=.1*rng.nextGaussian(),y=.1*rng.nextGaussian();
            if(mode==3){pi=.93*pi+x;pq=.93*pq+y;x=pi;y=pq;}
            if(mode==1 || mode==2 || mode==5) {
                double f=mode==5?3000:256,p=2*Math.PI*f*i/FS;
                x+=.5*Math.cos(p);y+=.5*Math.sin(p);
            }
            if(mode==2){double p=2*Math.PI*(-420)*i/FS;x+=.35*Math.cos(p);y+=.35*Math.sin(p);}
            if(mode==4 && i>=3200 && i<3264){x+=4*rng.nextGaussian();y+=4*rng.nextGaussian();}
            if(mode==6){x=0;y=0;}
            iq[2*i]=(float)x;iq[2*i+1]=(float)y;
        }
        var req=new SignalScannerFactory.ChannelRequest(0,bandwidth,1,127,N);
        return new SpectralFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,
                new SignalScannerFactory.ChannelData(iq,0,0,0,FS,1,63,0)));
    }
    private static double v(SignalFeatureFactory.Result r,String id){return r.measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow(()->new AssertionError("missing "+id)).value();}
    @Test void carrierAndNoiseHaveUsableConditionalReference() {
        var r=sample(7001,1,2000);assertEquals(1,v(r,"quality.noise.assessed"));assertEquals(0,v(r,"quality.noise.uneven"));
        assertEquals(0,v(r,"quality.snr.suspect"));assertEquals(1,v(r,"quality.snr.excess_resolved"));assertEquals(1,v(r,"quality.interference.strong_lines"));
        assertEquals(256,v(r,"quality.interference.strongest_offset"),1);
        double expected=.02*1999/FS;assertEquals(10*Math.log10(.25/expected),v(r,"snr.if_flat_gaussian"),1.5);
    }
    @Test void multipleLinesAreEvidenceNotAnInterferenceVerdict() {
        var r=sample(7002,2,2000);assertEquals(2,v(r,"quality.interference.strong_lines"));assertEquals(1,v(r,"quality.snr.suspect"));
        assertEquals(256,v(r,"quality.interference.strongest_offset"),1);assertEquals(-420,v(r,"quality.interference.second_offset"),1);
        assertEquals(20*Math.log10(.35/.5),v(r,"quality.interference.second_to_first"),1);
    }
    @Test void colouredAndImpulsiveSignalsFlagConditionalSnr() {
        var coloured=sample(7003,3,2000);assertEquals(1,v(coloured,"quality.noise.uneven"));assertEquals(1,v(coloured,"quality.snr.suspect"));
        var burst=sample(7004,4,2000);assertEquals(1,v(burst,"quality.interference.possible_impulse"));assertEquals(1,v(burst,"quality.snr.suspect"));
    }
    @Test void independentNoiseAndOutOfBandLine() {
        int uneven=0,impulse=0,resolved=0;
        for(int seed=7100;seed<7132;seed++){var r=sample(seed,0,2000);uneven+=v(r,"quality.noise.uneven");impulse+=v(r,"quality.interference.possible_impulse");resolved+=v(r,"quality.snr.excess_resolved");}
        System.out.printf("Noise validity white controls: uneven=%d/32 impulsive=%d/32 resolved=%d/32%n",uneven,impulse,resolved);
        assertTrue(uneven<=2);assertEquals(0,impulse);assertTrue(resolved<=2);
        var outside=sample(7005,5,2000);assertEquals(0,v(outside,"quality.interference.strong_lines"));
    }
    @Test void broadOccupiedSubsectionCanInvalidateNoiseAssumption() {
        Random rng=new Random(7200);float[] iq=new float[2*N];
        double[] phases=new double[176];for(int j=0;j<phases.length;j++)phases[j]=rng.nextDouble()*2*Math.PI;
        for(int i=0;i<N;i++) {
            double x=.1*rng.nextGaussian(),y=.1*rng.nextGaussian();
            for(int j=0;j<phases.length;j++) {
                double p=2*Math.PI*(250+4*j)*i/FS+phases[j];
                x+=.025*Math.cos(p);y+=.025*Math.sin(p);
            }
            iq[2*i]=(float)x;iq[2*i+1]=(float)y;
        }
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,N);
        var r=new SpectralFeatureFactory().create().analyse(new SignalFeatureFactory.Input(1,req,
                new SignalScannerFactory.ChannelData(iq,0,0,0,FS,1,63,0)));
        assertEquals(1,v(r,"quality.noise.uneven"));assertEquals(1,v(r,"quality.snr.suspect"));
    }
    @Test void zeroAndNarrowBandsAreInsufficient() {
        for(var r:new SignalFeatureFactory.Result[]{sample(7006,6,2000),sample(7007,0,100)}) {
            assertEquals(0,v(r,"quality.noise.assessed"));assertEquals(0,v(r,"quality.snr.assessed"));
            assertTrue(r.measurements().stream().noneMatch(m->m.id().equals("quality.snr.suspect")));
        }
    }
}
