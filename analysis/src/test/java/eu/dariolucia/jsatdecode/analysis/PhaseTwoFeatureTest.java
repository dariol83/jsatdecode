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
    @Test void activityHistoryWeightsWindowsAndBoundsTheRollingHistory() {
        int n=4096,rate=8192;float[] half=new float[n*2],quarter=new float[n*2];
        for(int i=0;i<n;i++) {if(i>=512&&i<2560)half[2*i]=1;if(i>=512&&i<1536)quarter[2*i]=1;}
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var analyser=new ActivityFeatureFactory().create();SignalFeatureFactory.Result result=null;
        for(int i=0;i<9;i++) {
            var data=new SignalScannerFactory.ChannelData(i==0?half:quarter,(long)i*n,(long)i*1_000_000_000L,0,rate,1,63,0);
            result=analyser.analyse(new SignalFeatureFactory.Input(1,request,data));
        }
        assertEquals(8,measurement(result,"activity.history.windows"));
        assertEquals(.25,measurement(result,"activity.history.sampled_fraction"),1e-12);
        assertEquals(8,measurement(result,"activity.history.events"));
        analyser.reset();
        var first=new SignalScannerFactory.ChannelData(half,0,0,0,rate,1,63,0);
        float[] shortWindow=new float[2048*2];
        for(int i=512;i<1024;i++)shortWindow[2*i]=1;
        var second=new SignalScannerFactory.ChannelData(shortWindow,n,1_000_000_000L,0,rate,1,63,0);
        analyser.analyse(new SignalFeatureFactory.Input(1,request,first));
        result=analyser.analyse(new SignalFeatureFactory.Input(1,request,second));
        assertEquals((2048.0+512)/(4096+2048),measurement(result,"activity.history.sampled_fraction"),1e-12);
    }
    @Test void activityHistoryCountsOnlySeparateObservedWindows() {
        int n=4096,rate=8192;float[] iq=new float[n*2];
        for(int i=0;i<n;i++)if((i>=512&&i<1024)||(i>=2048&&i<3072))iq[2*i]=1;
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var analyser=new ActivityFeatureFactory().create();SignalFeatureFactory.Result result=null;
        for(int i=0;i<3;i++) {
            var data=new SignalScannerFactory.ChannelData(iq,(long)i*n,(long)i*1_000_000_000L,0,rate,1,63,0);
            result=analyser.analyse(new SignalFeatureFactory.Input(1,request,data));
        }
        assertEquals(3,measurement(result,"activity.history.windows"));
        assertEquals(.375,measurement(result,"activity.history.sampled_fraction"),1e-12);
        assertEquals(6,measurement(result,"activity.history.events"));
        assertEquals(0,measurement(result,"activity.history.partial_events"));
        assertEquals(3,measurement(result,"activity.history.duration_windows.5_8"));
        assertEquals(3,measurement(result,"activity.history.duration_windows.9_plus"));
        assertEquals(3,measurement(result,"activity.history.inter_onset_windows.9_plus"));
        var partialOverlap=new SignalScannerFactory.ChannelData(iq,2L*n+512,3_000_000_000L,0,rate,1,63,0);
        assertTrue(analyser.analyse(new SignalFeatureFactory.Input(1,request,partialOverlap)).measurements().stream()
                .noneMatch(m->m.id().equals("activity.history.windows")));
        var next=new SignalScannerFactory.ChannelData(iq,3L*n,4_000_000_000L,0,rate,1,63,0);
        assertEquals(4,measurement(analyser.analyse(new SignalFeatureFactory.Input(1,request,next)),"activity.history.windows"));
        var duplicate=new SignalScannerFactory.ChannelData(iq,3L*n,5_000_000_000L,0,rate,1,63,0);
        assertTrue(analyser.analyse(new SignalFeatureFactory.Input(1,request,duplicate)).measurements().stream()
                .noneMatch(m->m.id().equals("activity.history.windows")));
        var later=new SignalScannerFactory.ChannelData(iq,5L*n,6_000_000_000L,0,rate,1,63,0);
        var changed=new SignalFeatureFactory.Input(1,request,later,SignalFeatureFactory.RateSearch.automatic(),1);
        assertTrue(analyser.analyse(changed).measurements().stream().noneMatch(m->m.id().equals("activity.history.windows")));
    }
    @Test void centredSymmetricPairIsReportedWithoutClaimingCommonOrigin() {
        int n=8192,rate=8192;float[] iq=new float[n*2];var random=new Random(41231);
        for(int i=0;i<n;i++) {double p=2*Math.PI*512*i/rate;
            iq[2*i]=(float)(Math.cos(p)+Math.cos(-p)+.001*random.nextGaussian());
            iq[2*i+1]=(float)(Math.sin(p)+Math.sin(-p)+.001*random.nextGaussian());}
        var result=new SpectralFeatureFactory().create().analyse(input(iq,rate,2000));
        assertEquals(-512,measurement(result,"centred_pair.left_offset"),1);
        assertEquals(512,measurement(result,"centred_pair.right_offset"),1);
        assertTrue(measurement(result,"centred_pair.centre_to_pair_power")< -30);
        assertTrue(result.measurements().stream().filter(m->m.id().equals("centred_pair.spacing"))
                .allMatch(m->m.method().contains("not proof")));
        assertTrue(result.hypotheses().isEmpty());
        var evidence=java.util.List.of(result,new ModulationFeatureFactory().create().analyse(input(iq,rate,2000)),
                new PowerLineFeatureFactory().create().analyse(input(iq,rate,2000)));
        var combined=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
        assertTrue(combined.hypotheses().stream().anyMatch(h->h.family().equals("Suppressed-carrier or independent tones")
                && h.status().equals("ALTERNATIVE")));
    }
    @Test void rateRepeatabilityUsesOnlySeparateSameConfigurationWindows() {
        int n=8192,rate=8192;float[] iq=new float[n*2];var random=new Random(5119);int bit=1;
        for(int i=0;i<n;i++){if(i%16==0)bit=random.nextBoolean()?1:-1;iq[2*i]=bit;}
        var request=new SignalScannerFactory.ChannelRequest(0,1024,1,127,n);
        var analyser=new RateFeatureFactory().create();SignalFeatureFactory.Result result=null;
        for(int i=0;i<3;i++) {
            var data=new SignalScannerFactory.ChannelData(iq,(long)i*n,(long)i*1_000_000_000L,0,rate,1,63,0);
            result=analyser.analyse(new SignalFeatureFactory.Input(1,request,data));
        }
        assertEquals(3,measurement(result,"phase_change_spectrum.repeatability.windows"));
        assertEquals(0,measurement(result,"phase_change_spectrum.repeatability.std"),1e-12);
        var changed=new SignalScannerFactory.ChannelData(iq,3L*n,3_000_000_000L,0,rate,1,63,0);
        var revision=new SignalFeatureFactory.Input(1,request,changed,SignalFeatureFactory.RateSearch.automatic(),1);
        assertTrue(analyser.analyse(revision).measurements().stream()
                .noneMatch(m->m.id().equals("phase_change_spectrum.repeatability.windows")));
        var overlap=new SignalScannerFactory.ChannelData(iq,2L*n,4_000_000_000L,0,rate,1,63,0);
        var overlappingInput=new SignalFeatureFactory.Input(1,request,overlap,SignalFeatureFactory.RateSearch.automatic(),1);
        assertTrue(analyser.analyse(overlappingInput).measurements().stream()
                .noneMatch(m->m.id().equals("phase_change_spectrum.repeatability.windows")));
        var afterOverlap=new SignalScannerFactory.ChannelData(iq,5L*n,5_000_000_000L,0,rate,1,63,0);
        assertTrue(analyser.analyse(new SignalFeatureFactory.Input(1,request,afterOverlap,SignalFeatureFactory.RateSearch.automatic(),1)).measurements().stream()
                .noneMatch(m->m.id().equals("phase_change_spectrum.repeatability.windows")));
        analyser.reset();
        assertTrue(analyser.analyse(overlappingInput).measurements().stream()
                .noneMatch(m->m.id().equals("phase_change_spectrum.repeatability.windows")));
    }
    @Test void relativePowerJumpIsFlaggedOnlyAcrossValidWindows() {
        int n=2048;float[] a=new float[n*2],b=new float[n*2];
        for(int i=0;i<n;i++){double p=2*Math.PI*512*i/8192;a[2*i]=(float)Math.cos(p);a[2*i+1]=(float)Math.sin(p);b[2*i]=2*a[2*i];b[2*i+1]=2*a[2*i+1];}
        var req=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var first=new SignalFeatureFactory.Input(1,req,new SignalScannerFactory.ChannelData(a,0,0,0,8192,1,63,0));
        var second=new SignalFeatureFactory.Input(1,req,new SignalScannerFactory.ChannelData(b,n,1_000_000_000L,0,8192,1,63,0));
        var analyser=new QualityFeatureFactory().create();analyser.analyse(first);
        assertEquals(1,measurement(analyser.analyse(second),"power.possible_transient"));
        analyser.reset();
        assertTrue(analyser.analyse(second).measurements().stream().noneMatch(m->m.id().equals("power.possible_transient")));
    }
    @Test void spectralEnergyShapeUsesSelectedPassband() {
        int n=8192,rate=8192;float[] iq=new float[n*2];
        for(int i=0;i<n;i++) { double a=2*Math.PI*512*i/rate,b=2*Math.PI*3000*i/rate;
            iq[2*i]=(float)(Math.cos(a)+Math.cos(-a)+4*Math.cos(b));
            iq[2*i+1]=(float)(Math.sin(a)+Math.sin(-a)+4*Math.sin(b)); }
        var result=new SpectralFeatureFactory().create().analyse(input(iq,rate,2000));
        assertTrue(Math.abs(measurement(result,"peak.offset"))<1000,"out-of-band tone selected as channel peak");
        assertEquals(-512,measurement(result,"spectral_energy.p05_offset"),2);
        assertEquals(512,measurement(result,"spectral_energy.p95_offset"),2);
        assertEquals(1024,measurement(result,"spectral_energy.central_90_width"),4);
    }
    @Test void displayedCorrelationUsesLinearNotWrappedSamples() {
        int n=2048;float[] iq=new float[n*2];var random=new Random(7743);double[] feature=new double[n];
        for(int i=0;i<n;i++)iq[2*i]=random.nextBoolean()?1:-1;
        double meanProduct=0;for(int i=1;i<n;i++)meanProduct+=iq[2*i]*iq[2*i-2];
        double direction=meanProduct>=0?1:-1;
        for(int i=1;i<n;i++)feature[i]=1-direction*iq[2*i]*iq[2*i-2];
        double mean=java.util.Arrays.stream(feature).average().orElseThrow(),zero=0,lag=0;
        for(int i=0;i<n;i++){double a=feature[i]-mean;zero+=a*a;if(i>0)lag+=a*(feature[i-1]-mean);}
        var result=new RateFeatureFactory().create().analyse(input(iq,8192,3000));
        assertEquals(lag/zero,measurement(result,"phase_change_autocorrelation.plot.bin.00"),1e-10);
        assertEquals(32,result.measurements().stream().filter(m->m.id().startsWith("phase_change_autocorrelation.plot.bin.")).count());
    }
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

    @Test void flatGaussianNoiseEstimateIsConditionalAndRestrictedToPassband() {
        int n=8192, rate=8192;float[] inside=new float[n*2], outside=new float[n*2];var random=new Random(40991);
        for(int i=0;i<n;i++) {
            double ni=.1*random.nextGaussian(),nq=.1*random.nextGaussian();
            double a=2*Math.PI*256*i/rate,b=2*Math.PI*3000*i/rate;
            inside[2*i]=(float)(.5*Math.cos(a)+ni);inside[2*i+1]=(float)(.5*Math.sin(a)+nq);
            outside[2*i]=(float)(.5*Math.cos(b)+ni);outside[2*i+1]=(float)(.5*Math.sin(b)+nq);
        }
        var factory=new SpectralFeatureFactory();
        var detected=factory.create().analyse(input(inside,rate,2000));
        double expectedNoise=.02*1999/rate;
        assertEquals(expectedNoise,measurement(detected,"noise.flat_gaussian.band_power"),expectedNoise*.15);
        assertEquals(10*Math.log10(.25/expectedNoise),measurement(detected,"snr.if_flat_gaussian"),1.5);
        assertTrue(detected.measurements().stream().filter(m->m.id().equals("snr.if_flat_gaussian"))
                .allMatch(m->m.method().contains("model not verified") && m.method().contains("not validated SNR")));
        var rejected=factory.create().analyse(input(outside,rate,2000));
        assertTrue(rejected.measurements().stream().filter(m->m.id().equals("snr.if_flat_gaussian"))
                .allMatch(m->m.value() < -8),rejected.toString());
    }
    @Test void instantaneousFrequencyHistogramReflectsTwoFskLevels() {
        int n=4096, rate=8192;float[] iq=new float[n*2];double phase=0;
        for(int i=0;i<n;i++) { double frequency=(i/16)%2==0?1024:-1024; phase+=2*Math.PI*frequency/rate;
            iq[2*i]=(float)Math.cos(phase);iq[2*i+1]=(float)Math.sin(phase); }
        var result=new QualityFeatureFactory().create().analyse(input(iq,rate,3000));
        var bins=result.measurements().stream().filter(m->m.id().startsWith("frequency_deviation.bin.")).toList();
        assertEquals(64,bins.size());
        assertEquals(1,bins.stream().mapToDouble(SignalFeatureFactory.Measurement::value).sum(),1e-12);
        assertTrue(bins.stream().filter(m->m.id().equals("frequency_deviation.bin.23")||m.id().equals("frequency_deviation.bin.24"))
                .mapToDouble(SignalFeatureFactory.Measurement::value).sum()>.45);
        assertTrue(bins.stream().filter(m->m.id().equals("frequency_deviation.bin.39")||m.id().equals("frequency_deviation.bin.40"))
                .mapToDouble(SignalFeatureFactory.Measurement::value).sum()>.45);
    }

    @Test void instantaneousFrequencyExcludesDeepFades() {
        int n=4096, rate=8192; float[] iq=new float[n*2]; var random=new Random(5821);
        for(int i=0;i<n;i++) {
            double phase=2*Math.PI*512*i/rate;
            if(i<n/2) { iq[2*i]=(float)(1e-5*random.nextGaussian()); iq[2*i+1]=(float)(1e-5*random.nextGaussian()); }
            else { iq[2*i]=(float)(.5*Math.cos(phase)); iq[2*i+1]=(float)(.5*Math.sin(phase)); }
        }
        var result=new QualityFeatureFactory().create().analyse(input(iq,rate,2000));
        assertEquals(512,measurement(result,"frequency.circular_mean"),1e-3);
        assertEquals((n/2-1.0)/(n-1),measurement(result,"phase_increment.accepted_pairs"),1e-12);
        var empty=new QualityFeatureFactory().create().analyse(input(new float[n*2],rate,2000));
        assertEquals(0,measurement(empty,"phase_increment.accepted_pairs"));
        assertTrue(empty.measurements().stream().noneMatch(m->m.id().equals("frequency.circular_mean")));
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

    @Test void multiWindowFrequencyTrendRequiresIndependentOrderedWindows() {
        int n=2048, rate=8192; var analyser=new QualityFeatureFactory().create();
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        SignalFeatureFactory.Result latest=null;
        for(int window=0;window<4;window++) {
            float[] iq=new float[n*2]; double amplitude=1+window*.1;
            for(int i=0;i<n;i++) { double phase=2*Math.PI*(500+10*window)*i/rate;
                iq[2*i]=(float)(amplitude*Math.cos(phase));iq[2*i+1]=(float)(amplitude*Math.sin(phase)); }
            var data=new SignalScannerFactory.ChannelData(iq,(long)window*n,window*1_000_000_000L,0,rate,1,63,0);
            latest=analyser.analyse(new SignalFeatureFactory.Input(1,request,data));
        }
        assertEquals(4,measurement(latest,"frequency.history_windows"));
        assertEquals(10,measurement(latest,"frequency.history_slope"),1e-3);
        assertEquals(0,measurement(latest,"frequency.history_fit_rms"),1e-3);
        assertEquals(20*Math.log10(1.3),measurement(latest,"power.history_range"),1e-5);
        float[] iq=new float[n*2]; java.util.Arrays.fill(iq,.5f);
        var overlapping=new SignalScannerFactory.ChannelData(iq,0,5_000_000_000L,0,rate,1,63,0);
        var afterOverlap=analyser.analyse(new SignalFeatureFactory.Input(1,request,overlapping));
        assertTrue(afterOverlap.measurements().stream().noneMatch(m->m.id().equals("frequency.history_slope")));
        analyser.reset();
        assertTrue(analyser.analyse(new SignalFeatureFactory.Input(1,request,overlapping)).measurements().stream()
                .noneMatch(m->m.id().equals("frequency.history_slope")));
    }

    @Test void burstOnsetAndOffsetRespectEnergyWindowResolution() {
        int n=4096, rate=8192;float[] iq=new float[n*2];var random=new Random(7312);
        for(int i=0;i<n;i++){iq[2*i]=(float)(.01*random.nextGaussian()+(i>=1024&&i<3072?1:0));iq[2*i+1]=(float)(.01*random.nextGaussian());}
        var result=new ActivityFeatureFactory().create().analyse(input(iq,rate,2000));
        assertEquals(1024.0/rate,measurement(result,"activity.first_onset"),64.0/rate);
        assertEquals(3072.0/rate,measurement(result,"activity.last_active_end"),64.0/rate);
        assertEquals(.5,measurement(result,"activity.sampled_fraction"),.03);
    }
    @Test void burstDurationsAndPeriodsExcludeWindowBoundaryEvents() {
        int n=4096, rate=8192;float[] iq=new float[n*2];var random=new Random(7313);
        for(int i=0;i<n;i++) {
            boolean on=(i>=512&&i<1024)||(i>=2048&&i<3072);
            iq[2*i]=(float)(.01*random.nextGaussian()+(on?1:0));iq[2*i+1]=(float)(.01*random.nextGaussian());
        }
        var result=new ActivityFeatureFactory().create().analyse(input(iq,rate,2000));
        assertEquals(2,measurement(result,"activity.events"));
        assertEquals(0,measurement(result,"activity.partial_events"));
        assertEquals((512.0+1024)/2/rate,measurement(result,"activity.complete_duration.mean"),128.0/rate);
        assertEquals(1536.0/rate,measurement(result,"activity.inter_onset.mean"),128.0/rate);
        assertEquals(1,measurement(result,"activity.inter_onset_windows.9_plus"));
        assertEquals(1,measurement(result,"activity.duration_windows.5_8"));
        assertEquals(1,measurement(result,"activity.duration_windows.9_plus"));
        // A burst touching the observation boundary is not reported as complete.
        for(int i=0;i<512;i++)iq[2*i]=1;
        var boundary=new ActivityFeatureFactory().create().analyse(input(iq,rate,2000));
        assertEquals(1,measurement(boundary,"activity.partial_events"));
        assertEquals(1,measurement(boundary,"activity.duration_windows.9_plus"));
    }

    @Test void amplitudeAndPhaseChangeProduceUnconfirmedRateCandidates() {
        int n=8192,rate=8192,symbol=512;float[] am=new float[n*2],bpsk=new float[n*2];var random=new Random(512);
        int bit=1;
        for(int i=0;i<n;i++){double a=1+.4*Math.cos(2*Math.PI*symbol*i/rate);am[2*i]=(float)(a+.0001*random.nextGaussian());
            if(i%16==0)bit=random.nextBoolean()?1:-1;bpsk[2*i]=bit;}
        var r1=new RateFeatureFactory().create().analyse(input(am,rate,1024));
        assertTrue(r1.measurements().stream().filter(m->m.id().startsWith("envelope_spectrum.candidate"))
                .anyMatch(m->Math.abs(m.value()-symbol)<=1),r1.toString());
        assertTrue(measurement(r1,"envelope_spectrum.candidate.1.half_power_width")>=1);
        assertTrue(measurement(r1,"envelope_spectrum.candidate.1.local_strength")>0);
        assertEquals(symbol,measurement(r1,"cyclic.delay_product.candidate.1.frequency"),1);
        assertTrue(measurement(r1,"cyclic.delay_product.candidate.1.strength")>.1);
        assertTrue(measurement(r1,"cyclic.delay_product.candidate.1.windows")>3);
        assertTrue(measurement(r1,"cyclic.delay_product.rank.1.strength") >= measurement(r1,"cyclic.delay_product.candidate.1.strength"));
        assertTrue(r1.measurements().stream().filter(m->m.id().equals("cyclic.delay_product.rank.1.frequency"))
                .allMatch(m->m.method().contains("dependent") && m.method().contains("not a validated")));
        assertTrue(r1.measurements().stream().filter(m->m.id().equals("cyclic.delay_product.candidate.1.strength"))
                .allMatch(m->m.method().contains("conjugate") && m.method().contains("hop=")));
        var r2=new RateFeatureFactory().create().analyse(input(bpsk,rate,1024));
        assertTrue(r2.measurements().stream().filter(m->m.id().startsWith("phase_change_spectrum.candidate"))
                .anyMatch(m->Math.abs(m.value()-symbol)<=1),r2.toString());
        var plotted=r2.measurements().stream().filter(m->m.id().startsWith("phase_change_spectrum.plot.bin.")).toList();
        assertEquals(32,plotted.size());
        assertEquals(1,plotted.stream().mapToDouble(SignalFeatureFactory.Measurement::value).sum(),1e-12);
        assertEquals("CANDIDATE",r2.status());
    }
    @Test void rateSearchHonorsBoundsAndLabelsUnobservedAlternatives() {
        int n=8192, rate=8192;float[] iq=new float[n*2];
        for(int i=0;i<n;i++)iq[2*i]=(float)(1+.4*Math.cos(2*Math.PI*512*i/rate));
        var base=input(iq,rate,1024);
        var factory=new RateFeatureFactory();
        var narrow=new SignalFeatureFactory.Input(1,base.channel(),base.samples(),new SignalFeatureFactory.RateSearch(600,1000),4);
        var result=factory.create().analyse(narrow);
        assertTrue(result.measurements().stream().filter(m->m.id().matches(".*_(spectrum|autocorrelation)\\.candidate\\.[123]"))
                .allMatch(m->m.value()>=600 && m.value()<=1000),result.toString());
        var automatic=factory.create().analyse(base);
        assertTrue(automatic.measurements().stream().anyMatch(m->m.id().endsWith(".half_interpretation")
                && m.method().contains("not a separately observed peak")),automatic.toString());
        var invalid=new SignalFeatureFactory.Input(1,base.channel(),base.samples(),new SignalFeatureFactory.RateSearch(0,2000),5);
        assertEquals("UNSUPPORTED",factory.create().analyse(invalid).status());
        assertThrows(IllegalArgumentException.class,()->new SignalFeatureFactory.RateSearch(200,100));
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
        assertEquals(156,measurement(r,"symmetric_pair.left_offset"),2);
        assertEquals(356,measurement(r,"symmetric_pair.right_offset"),2);
        assertEquals(10*Math.log10(8),measurement(r,"symmetric_pair.center_to_pair_power"),.5);
        assertTrue(r.explanation().contains("not proof"));
        assertTrue(r.hypotheses().isEmpty());
        assertTrue(r.measurements().stream().noneMatch(m->m.id().equals("sinusoidal_phase.modulation_index")));
    }

    @Test void sinusoidalPhaseIndexRequiresAWellFittingModel() {
        int n=8192, rate=8192; float[] pm=new float[n*2], mismatch=new float[n*2]; var noise=new Random(1159);
        for(int i=0;i<n;i++) {
            double carrier=2*Math.PI*512*i/rate, tone=2*Math.PI*128*i/rate;
            double phase=carrier+.7*Math.sin(tone), other=phase+.35*Math.sin(2*Math.PI*320*i/rate);
            pm[2*i]=(float)(Math.cos(phase)+.0001*noise.nextGaussian());
            pm[2*i+1]=(float)(Math.sin(phase)+.0001*noise.nextGaussian());
            mismatch[2*i]=(float)(Math.cos(other)+.0001*noise.nextGaussian());
            mismatch[2*i+1]=(float)(Math.sin(other)+.0001*noise.nextGaussian());
        }
        var factory=new SpectralFeatureFactory();
        var good=factory.create().analyse(input(pm,rate,2000));
        assertEquals(.7,measurement(good,"sinusoidal_phase.modulation_index"),.07,good.toString());
        assertEquals(128,measurement(good,"sinusoidal_phase.model_frequency"),1,good.toString());
        var bad=factory.create().analyse(input(mismatch,rate,2000));
        assertTrue(bad.measurements().stream().noneMatch(m->m.id().equals("sinusoidal_phase.modulation_index")),bad.toString());
    }

    @Test void sinusoidalPhaseIndexTracksSeveralDepthsAndOffBinTones() {
        int n=8192,rate=8192; double[] indices={.25,.7,1.2}, tones={96,128,257.3};
        for(int k=0;k<indices.length;k++) {
            float[] iq=new float[n*2];var random=new Random(73100+k);
            for(int i=0;i<n;i++) {
                double phase=2*Math.PI*512*i/rate+indices[k]*Math.sin(2*Math.PI*tones[k]*i/rate);
                iq[2*i]=(float)(Math.cos(phase)+.0001*random.nextGaussian());
                iq[2*i+1]=(float)(Math.sin(phase)+.0001*random.nextGaussian());
            }
            var result=new SpectralFeatureFactory().create().analyse(input(iq,rate,2000));
            assertEquals(indices[k],measurement(result,"sinusoidal_phase.modulation_index"),
                    Math.max(.1,indices[k]*.1),result.toString());
        }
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
            var limits=new SignalFeatureFactory.RateSearch(100,300);
            session.configureRateSearch(limits);
            assertNull(session.latestFeatures(),"old-configuration features must not be published");
            assertTrue(session.offer(new ComplexSampleBlock(iq,size,size,500_000_000L,rate)));
            assertTimeoutPreemptively(Duration.ofSeconds(10),()->{while(session.latestFeatures()==null && session.failure()==null)Thread.sleep(5);});
            assertEquals(limits,session.latestFeatures().rateSearch());
            assertEquals(1,session.latestFeatures().configurationRevision());
            var budget=new SignalFeatureFactory.ProviderBudget(1200);
            assertTrue(session.supportsProviderBudget());session.configureProviderBudget(budget);
            assertNull(session.latestFeatures(),"old-budget features must not be published");
            assertTrue(session.offer(new ComplexSampleBlock(iq,size,2L*size,1_000_000_000L,rate)));
            assertTimeoutPreemptively(Duration.ofSeconds(10),()->{while(session.latestFeatures()==null && session.failure()==null)Thread.sleep(5);});
            assertEquals(budget,session.latestFeatures().providerBudget());
            assertEquals(2,session.latestFeatures().configurationRevision());
            var combinedSearch=new SignalFeatureFactory.RateSearch(110,300);
            var combinedBudget=new SignalFeatureFactory.ProviderBudget(1300);
            assertTrue(session.supportsAtomicFeatureConfiguration());
            session.configureFeatureSettings(combinedSearch,combinedBudget);
            assertNull(session.latestFeatures(),"old combined settings must not be published");
            assertTrue(session.offer(new ComplexSampleBlock(iq,size,3L*size,1_500_000_000L,rate)));
            assertTimeoutPreemptively(Duration.ofSeconds(10),()->{while(session.latestFeatures()==null && session.failure()==null)Thread.sleep(5);});
            assertEquals(3,session.latestFeatures().configurationRevision());
            assertEquals(combinedSearch,session.latestFeatures().rateSearch());
            assertEquals(combinedBudget,session.latestFeatures().providerBudget());
            assertTrue(session.reconfigureChannel(id,new SignalScannerFactory.ChannelRequest(-1000,600,4,127,2048)));
            assertNull(session.latestFeatures(),"old-generation features must not be published");
            assertTrue(session.offer(new ComplexSampleBlock(iq,size,4L*size,2_000_000_000L,rate)));
            assertTimeoutPreemptively(Duration.ofSeconds(10),()->{while(session.latestFeatures()==null && session.failure()==null)Thread.sleep(5);});
            assertNull(session.failure());assertTrue(session.latestFeatures().generation()>before.generation());
        }
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> { while(featureWorkers()>workersBefore) Thread.sleep(5); });
    }
    private static long featureWorkers() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().startsWith("signal-feature")).count();
    }
}
