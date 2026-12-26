package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import java.time.Duration;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Deterministic generated RF checks, not a real-capture qualification. */
class PhaseTwoFeatureTest {
    private static SignalFeatureFactory.Input input(float[] iq, double rate, double bandwidth) {
        return new SignalFeatureFactory.Input(1, new SignalScannerFactory.ChannelRequest(0, bandwidth, 1, 127, iq.length/2),
                new SignalScannerFactory.ChannelData(iq, 0, 0, 0, rate, 1, 63, 0));
    }
    private static double measurement(SignalFeatureFactory.Result r,String id) {
        return r.measurements().stream().filter(m->m.id().equals(id)).findFirst().orElseThrow().value();
    }
    @Test void knownTonePowerFrequencyAndCwEvidence() {
        int n=4096, rate=8192;float[] iq=new float[n*2];
        for(int i=0;i<n;i++){double p=2*Math.PI*512*i/rate;iq[2*i]=(float)(.5*Math.cos(p));iq[2*i+1]=(float)(.5*Math.sin(p));}
        var in=input(iq,rate,2000);var quality=new QualityFeatureFactory().create().analyse(in);
        assertEquals(.25,measurement(quality,"power.mean"),1e-7);
        assertEquals(512,measurement(quality,"frequency.circular_mean"),1e-4);
        var modulation=new ModulationFeatureFactory().create().analyse(in);
        assertTrue(modulation.hypotheses().stream().anyMatch(h->h.family().equals("CW") && h.status().equals("CANDIDATE")));
        assertTrue(modulation.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
        var spectral=new SpectralFeatureFactory().create().analyse(in);
        assertEquals(512,measurement(spectral,"peak.offset"),2);
    }
    @Test void separateContinuousWindowsReportFrequencyChangeAndReset() {
        int n=2048, rate=8192;float[] first=new float[n*2], second=new float[n*2];
        for(int i=0;i<n;i++){double a=2*Math.PI*500*i/rate,b=2*Math.PI*510*i/rate;
            first[2*i]=(float)Math.cos(a);first[2*i+1]=(float)Math.sin(a);
            second[2*i]=(float)Math.cos(b);second[2*i+1]=(float)Math.sin(b);}
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var a=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(first,0,0,0,rate,1,63,0));
        var b=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(second,n,1_000_000_000L,0,rate,1,63,0));
        var analyser=new QualityFeatureFactory().create();
        assertTrue(analyser.analyse(a).measurements().stream().noneMatch(m->m.id().equals("frequency.window_change_rate")));
        assertEquals(10,measurement(analyser.analyse(b),"frequency.window_change_rate"),1e-3);
        analyser.reset();
        assertTrue(analyser.analyse(b).measurements().stream().noneMatch(m->m.id().equals("frequency.window_change_rate")));
    }

    @Test void burstOnsetAndOffsetRespectEnergyWindowResolution() {
        int n=4096, rate=8192;float[] iq=new float[n*2];var random=new Random(7312);
        for(int i=0;i<n;i++){iq[2*i]=(float)(.01*random.nextGaussian()+(i>=1024&&i<3072?1:0));iq[2*i+1]=(float)(.01*random.nextGaussian());}
        var result=new ActivityFeatureFactory().create().analyse(input(iq,rate,2000));
        assertEquals(1024.0/rate,measurement(result,"activity.first_onset"),64.0/rate);
        assertEquals(3072.0/rate,measurement(result,"activity.last_active_end"),64.0/rate);
        assertEquals(.5,measurement(result,"activity.sampled_fraction"),.03);
    }
    @Test void amplitudeAndPhaseChangeProduceUnconfirmedRateCandidates() {
        int n=8192,rate=8192,symbol=512;float[] am=new float[n*2],bpsk=new float[n*2];var random=new Random(512);
        int bit=1;
        for(int i=0;i<n;i++){double a=1+.4*Math.cos(2*Math.PI*symbol*i/rate);am[2*i]=(float)a;
            if(i%16==0)bit=random.nextBoolean()?1:-1;bpsk[2*i]=bit;}
        var r1=new RateFeatureFactory().create().analyse(input(am,rate,1024));
        assertTrue(r1.measurements().stream().filter(m->m.id().startsWith("envelope_spectrum.candidate"))
                .anyMatch(m->Math.abs(m.value()-symbol)<=1),r1.toString());
        var r2=new RateFeatureFactory().create().analyse(input(bpsk,rate,1024));
        assertTrue(r2.measurements().stream().filter(m->m.id().startsWith("phase_change_spectrum.candidate"))
                .anyMatch(m->Math.abs(m.value()-symbol)<=1),r2.toString());
        assertEquals("CANDIDATE",r2.status());
    }
    @Test void powerLineReportsCarrierResidueWithAliasingExplicitly() {
        int n=4096, rate=8192; float[] iq=new float[n*2]; var random=new Random(4096);
        for(int i=0;i<n;i++){double p=2*Math.PI*1300*i/rate;iq[2*i]=(float)(Math.cos(p)+.01*random.nextGaussian());iq[2*i+1]=(float)(Math.sin(p)+.01*random.nextGaussian());}
        var r=new PowerLineFeatureFactory().create().analyse(input(iq,rate,7000));
        assertEquals(-2992,measurement(r,"power4.peak"),2);
        assertEquals(-748,measurement(r,"power4.carrier_residue"),.5);
        assertTrue(r.measurements().stream().filter(m->m.id().equals("power4.carrier_residue"))
                .allMatch(m->m.method().contains("ambiguous modulo")));
    }
    @Test void symmetricPeaksAreReportedAsTentativeNotModulationProof() {
        int n=4096,rate=8192; float[] iq=new float[n*2];var random=new Random(6091);
        for(int i=0;i<n;i++){double carrier=2*Math.PI*256*i/rate, side=2*Math.PI*100*i/rate;
            iq[2*i]=(float)((1+.5*Math.cos(side))*Math.cos(carrier)+.01*random.nextGaussian());
            iq[2*i+1]=(float)((1+.5*Math.cos(side))*Math.sin(carrier)+.01*random.nextGaussian());}
        var r=new SpectralFeatureFactory().create().analyse(input(iq,rate,2000));
        assertEquals(256,measurement(r,"peak.offset"),2);
        assertEquals(100,measurement(r,"symmetric_pair.spacing"),2);
        assertTrue(r.explanation().contains("not proof"));
        assertTrue(r.hypotheses().isEmpty());
    }

    @Test void fusionRetainsAlternativesAndAbstainsWhenInputsAreMissing() {
        var factory=new HypothesisFeatureFactory();
        var fusion=(SignalFeatureFactory.FusionAnalyser)factory.create();
        assertEquals("INCONCLUSIVE",fusion.combine(java.util.List.of()).status());
        var incomplete=new SignalFeatureFactory.Result("test","OBSERVED","",java.util.List.of(
                new SignalFeatureFactory.Measurement("envelope.coefficient_of_variation",.1,"ratio",null,"test"),
                new SignalFeatureFactory.Measurement("phase_increment.coherence",.9,"ratio",null,"test"),
                new SignalFeatureFactory.Measurement("peak.to_median",30,"dB",null,"test")),java.util.List.of());
        assertTrue(fusion.combine(java.util.List.of(incomplete)).hypotheses().stream().anyMatch(h->h.family().equals("PSK family")),
                "missing power-line evidence must not refute PSK");
        var m=java.util.List.of(new SignalFeatureFactory.Measurement("envelope.coefficient_of_variation",.1,"ratio",null,"test"),
                new SignalFeatureFactory.Measurement("phase_increment.coherence",.9,"ratio",null,"test"),
                new SignalFeatureFactory.Measurement("peak.to_median",30,"dB",null,"test"),
                new SignalFeatureFactory.Measurement("power2.peak_to_median",35,"dB",null,"test"),
                new SignalFeatureFactory.Measurement("power4.peak_to_median",31,"dB",null,"test"));
        var observation=new SignalFeatureFactory.Result("test","OBSERVED","",m,java.util.List.of());
        var combined=fusion.combine(java.util.List.of(observation));
        assertEquals("CANDIDATE",combined.status());
        assertTrue(combined.hypotheses().stream().anyMatch(h->h.family().equals("BPSK")));
        assertTrue(combined.hypotheses().stream().anyMatch(h->h.family().contains("FSK")));
        assertTrue(combined.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
    }

    @Test void noiseAndInsufficientInputAreNotValidated() {
        float[] silence=new float[4096];var in=input(silence,8192,1024);
        for(var f:new SignalFeatureFactory[]{new QualityFeatureFactory(),new ActivityFeatureFactory(),new SpectralFeatureFactory(),new RateFeatureFactory(),new ModulationFeatureFactory(),new PowerLineFeatureFactory()}) {
            var r=f.create().analyse(in);assertNotEquals("VALIDATED",r.status());assertTrue(r.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
        }
        assertEquals("INSUFFICIENT",new RateFeatureFactory().create().analyse(input(new float[100],8192,1024)).status());
    }
    @Test void selectedChannelFeaturesFollowGenerationAndRemainSeparateFromScanner() {
        int rate=8192,size=4096;var settings=new SignalScannerFactory.ScannerSettings(size,size,25,1,1,2,16);
        long workersBefore=featureWorkers();
        try(var session=new StandardScannerFactory().open(rate,settings)) {
            session.setScanning(false);long id=session.openChannel(new SignalScannerFactory.ChannelRequest(1000,600,4,127,2048));
            session.monitorChannel(id);float[] iq=new float[size*2];
            for(int i=0;i<size;i++){double p=2*Math.PI*1000*i/rate;iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);}
            assertTrue(session.offer(new ComplexSampleBlock(iq,size,0,0,rate)));
            assertTimeoutPreemptively(Duration.ofSeconds(10),()->{while(session.latestFeatures()==null && session.failure()==null)Thread.sleep(5);});
            assertNull(session.failure());var before=session.latestFeatures();assertEquals(id,before.channelId());
            assertTrue(before.results().stream().anyMatch(r->r.providerId().equals("jsatdecode.rf.quality")));
            assertTrue(session.reconfigureChannel(id,new SignalScannerFactory.ChannelRequest(-1000,600,4,127,2048)));
            assertNull(session.latestFeatures(),"old-generation features must not be published");
            assertTrue(session.offer(new ComplexSampleBlock(iq,size,size,500_000_000L,rate)));
            assertTimeoutPreemptively(Duration.ofSeconds(10),()->{while(session.latestFeatures()==null && session.failure()==null)Thread.sleep(5);});
            assertNull(session.failure());assertTrue(session.latestFeatures().generation()>before.generation());
        }
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> { while(featureWorkers()>workersBefore) Thread.sleep(5); });
    }
    private static long featureWorkers() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().startsWith("signal-feature")).count();
    }
}
