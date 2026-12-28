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
    @Test void conditionalAmAndPhaseModelsRemainAlternatives() {
        var m=List.of(new SignalFeatureFactory.Measurement("envelope.coefficient_of_variation",.4,"ratio",null,"fixture"),
                new SignalFeatureFactory.Measurement("phase_increment.coherence",.6,"ratio",null,"fixture"),
                new SignalFeatureFactory.Measurement("peak.to_median",35,"dB",null,"fixture"),
                new SignalFeatureFactory.Measurement("symmetric_pair.spacing",100,"Hz",1.0,"fixture"),
                new SignalFeatureFactory.Measurement("sinusoidal_phase.modulation_index",.7,"rad",.1,"model fit"));
        var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(
                List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",m,List.of())));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("Sinusoidal FM/PM") && h.status().equals("ALTERNATIVE")));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("AM or symmetric multitone") && h.status().equals("ALTERNATIVE")));
        assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
    }
    @Test void generatedAmAndSinusoidalPhaseProduceAmbiguousAlternatives() {
        int n=8192,rate=8192;
        for(boolean phaseModel:new boolean[]{false,true}) {
            float[] iq=new float[n*2];var random=new Random(phaseModel?20002:20001);
            for(int i=0;i<n;i++) {
                double carrier=2*Math.PI*256*i/rate, tone=2*Math.PI*128*i/rate;
                double amplitude=phaseModel?1:1+.5*Math.cos(tone);
                double phase=carrier+(phaseModel?.7*Math.sin(tone):0);
                iq[2*i]=(float)(amplitude*Math.cos(phase)+.0001*random.nextGaussian());
                iq[2*i+1]=(float)(amplitude*Math.sin(phase)+.0001*random.nextGaussian());
            }
            var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,rate,1,63,0));
            var evidence=List.of(new SpectralFeatureFactory().create().analyse(input),new ModulationFeatureFactory().create().analyse(input),
                    new PowerLineFeatureFactory().create().analyse(input),new QualityFeatureFactory().create().analyse(input));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            String family=phaseModel?"Sinusoidal FM/PM":"AM or symmetric multitone";
            assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals(family) && h.status().equals("ALTERNATIVE")),result.toString());
        }
    }
    @Test void separatedFrequencyLevelsStayTentative() {
        for(int levels:new int[]{2,4}) {
            var measurements=new ArrayList<SignalFeatureFactory.Measurement>();
            measurements.add(new SignalFeatureFactory.Measurement("envelope.coefficient_of_variation",.1,"ratio",null,"fixture"));
            measurements.add(new SignalFeatureFactory.Measurement("phase_increment.coherence",.8,"ratio",null,"fixture"));
            measurements.add(new SignalFeatureFactory.Measurement("peak.to_median",25,"dB",null,"fixture"));
            for(int i=0;i<64;i++) {
                boolean peak=levels==2 ? i==20||i==44 : i==12||i==24||i==40||i==52;
                measurements.add(new SignalFeatureFactory.Measurement("frequency_deviation.bin."+String.format(java.util.Locale.ROOT,"%02d",i),
                        peak?1.0/levels:0,"fraction",null,"fixture"));
            }
            var evidence=List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",measurements,List.of()));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            assertTrue(result.hypotheses().stream().anyMatch(h->h.family().startsWith(levels+"-FSK") && h.status().equals("ALTERNATIVE")));
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
        }
    }
    @Test void incompleteOrInvalidHistogramsDoNotProduceFrequencyLevelClaims() {
        for(boolean complete:new boolean[]{false,true}) {
            var measurements=new ArrayList<SignalFeatureFactory.Measurement>();
            measurements.add(new SignalFeatureFactory.Measurement("envelope.coefficient_of_variation",.1,"ratio",null,"fixture"));
            measurements.add(new SignalFeatureFactory.Measurement("phase_increment.coherence",.8,"ratio",null,"fixture"));
            measurements.add(new SignalFeatureFactory.Measurement("peak.to_median",25,"dB",null,"fixture"));
            for(int i=0;i<(complete?64:63);i++)measurements.add(new SignalFeatureFactory.Measurement(
                    "frequency_deviation.bin."+String.format(java.util.Locale.ROOT,"%02d",i),(i==20||i==44)?.6:0,"fraction",null,"fixture"));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(
                    List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",measurements,List.of())));
            assertTrue(result.hypotheses().stream().noneMatch(h->h.family().startsWith("2-FSK") || h.family().startsWith("4-FSK")));
        }
    }
    @Test void generatedFrequencyLevelsProduceOnlyTentativeSpecificAlternatives() {
        int n=8192,rate=8192;
        for(int levels:new int[]{2,4}) {
            float[] iq=new float[n*2];var random=new Random(75900+levels);double phase=0;int symbol=0;
            for(int i=0;i<n;i++) {
                if(i%16==0)symbol=random.nextInt(levels);
                double frequency=levels==2?(symbol==0?-1024:1024):(2*symbol-3)*512;
                phase+=2*Math.PI*frequency/rate;
                iq[2*i]=(float)Math.cos(phase);iq[2*i+1]=(float)Math.sin(phase);
            }
            var request=new SignalScannerFactory.ChannelRequest(0,3500,1,127,n);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,rate,1,63,0));
            var evidence=List.of(new SpectralFeatureFactory().create().analyse(input),new ModulationFeatureFactory().create().analyse(input),
                    new PowerLineFeatureFactory().create().analyse(input),new QualityFeatureFactory().create().analyse(input));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(evidence);
            assertTrue(result.hypotheses().stream().anyMatch(h->h.family().startsWith(levels+"-FSK") && h.status().equals("ALTERNATIVE")),result.toString());
        }
    }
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
    private static SignalFeatureFactory.Measurement obs(String id,double value) {
        return new SignalFeatureFactory.Measurement(id,value,"ratio",null,"fixture");
    }
    @Test void phaseTransitionEvidenceRanksAndKeepsCompetingAlternatives() {
        var base=new ArrayList<SignalFeatureFactory.Measurement>(List.of(
                obs("envelope.coefficient_of_variation",.1),obs("phase_increment.coherence",.96),
                obs("transition_phase.accepted_fraction",.99),obs("transition_phase.fraction",.05),obs("transition_phase.count",100),
                obs("transition_phase.moment2",.1),obs("transition_phase.moment4",.95),obs("transition_phase.moment8",.95)));
        var combiner=(SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create();
        var result=combiner.combine(List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",base,List.of())));
        assertEquals("QPSK/OQPSK",result.hypotheses().getFirst().family());
        assertEquals("CANDIDATE",result.hypotheses().getFirst().status());
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("8PSK")));
        base.removeIf(m->m.id().equals("transition_phase.moment2"));base.add(obs("transition_phase.moment2",.95));
        base.add(obs("power4.peak_to_median",35));base.add(obs("power4.peak_fraction",.5));
        result=combiner.combine(List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",base,List.of())));
        assertEquals("QPSK/OQPSK",result.hypotheses().getFirst().family());
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("BPSK") && h.status().equals("ALTERNATIVE")));
    }
    @Test void noisyTransitionFractionAloneDoesNotForceClassification() {
        var measurements=List.of(obs("envelope.coefficient_of_variation",.1),obs("phase_increment.coherence",.96),
                obs("transition_phase.accepted_fraction",.99),obs("transition_phase.fraction",.8),obs("transition_phase.count",100),
                obs("transition_phase.moment2",.95),obs("transition_phase.moment4",.95),obs("transition_phase.moment8",.95));
        var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(
                List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",measurements,List.of())));
        assertEquals("INCONCLUSIVE",result.status());assertTrue(result.hypotheses().isEmpty());
    }

    @Test void pulseShapedBinaryEvidenceRemainsAnAlternativeToAmplitudeFamilies() {
        var values=List.of(obs("envelope.coefficient_of_variation",.42),obs("phase_increment.coherence",.95),
                obs("envelope.low_fraction_relative_p90",.1),obs("power2.peak_to_median",35),obs("power2.peak_fraction",.6));
        var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(
                List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",values,List.of())));
        assertTrue(result.hypotheses().getFirst().family().contains("QAM"));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("BPSK") && h.status().equals("ALTERNATIVE")));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().equals("Unknown or overlapping signals")));
    }

    @Test void frequencyLevelsCanSupportAnFskHypothesisWithoutANarrowLine() {
        var measurements=new ArrayList<SignalFeatureFactory.Measurement>();
        measurements.add(obs("envelope.coefficient_of_variation",.1));measurements.add(obs("phase_increment.coherence",.8));
        for(int i=0;i<64;i++)measurements.add(obs("frequency_deviation.bin."+String.format(java.util.Locale.ROOT,"%02d",i),
                i==20||i==44?.5:0));
        var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(
                List.of(new SignalFeatureFactory.Result("fixture","OBSERVED","",measurements,List.of())));
        assertTrue(result.hypotheses().getFirst().family().contains("FSK"));
        assertTrue(result.hypotheses().stream().anyMatch(h->h.family().startsWith("2-FSK")));
    }
    @Test void unavailableMeasurementsDoNotCreateHypotheses() {
        var measurements=List.of(obs("envelope.coefficient_of_variation",.1),obs("phase_increment.coherence",.8),obs("peak.to_median",35));
        var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(
                List.of(new SignalFeatureFactory.Result("fixture","UNAVAILABLE","",measurements,List.of())));
        assertEquals("INCONCLUSIVE",result.status());assertTrue(result.hypotheses().isEmpty());
    }

}
