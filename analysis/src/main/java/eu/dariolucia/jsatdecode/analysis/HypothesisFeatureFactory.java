package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;

/** Combines same-window measurements without calibrated confidence claims. */
public final class HypothesisFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.hypotheses", "Exploratory hypotheses", "1.5", SPI_VERSION,
            512,8192,"Untimed moment/line heuristics do not validate waveform order, coding or protocol"); }
    @Override public Analyser create() { return new Combiner(); }
    private final class Combiner implements FusionAnalyser {
        @Override public Result analyse(Input input) {
            return new Result(descriptor().id(),"READY","Waiting for same-window observations",List.of(),List.of());
        }
        @Override public Result combine(List<Result> evidence) {
            Double cv=value(evidence,"envelope.coefficient_of_variation"), coherence=value(evidence,"phase_increment.coherence"),
                    peak=value(evidence,"peak.to_median"), p2=value(evidence,"power2.peak_to_median"),
                    p4=value(evidence,"power4.peak_to_median"), p8=value(evidence,"power8.peak_to_median");
            // Suppressed-carrier PSK need not have a narrow line in its original spectrum.
            boolean line = peak != null && peak >= 15 || p2 != null && p2 > 20 || p4 != null && p4 > 20 || p8 != null && p8 > 20;
            if(cv==null || coherence==null || !line)
                return new Result(descriptor().id(),"INCONCLUSIVE","Insufficient compatible spectral and phase evidence; unavailable input is not refutation",List.of(),List.of());
            var h=new ArrayList<Hypothesis>();
            if(cv<.03 && coherence>.9999) {
                h.add(new Hypothesis("CW","CANDIDATE","Strong peak with nearly constant amplitude and phase increment; narrow FM or other signals remain possible"));
            } else if(cv<.30) {
                boolean frequencyLevels=separatedFrequencyPeaks(evidence);
                boolean slowlyVaryingPhase=!frequencyLevels && coherence>.99 && hasPhaseSpread(evidence);
                if(frequencyLevels || slowlyVaryingPhase)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","CANDIDATE",
                        frequencyLevels ? "Separated instantaneous-frequency concentrations; phase modulation, interference and other alternatives remain possible"
                                : "Highly coherent successive phase increments; slow phase transitions, oversampled PSK, interference and other alternatives remain possible"));
                if(frequencyLevels) addLevelAlternatives(evidence,h);
                boolean second=strongLine(evidence,p2,2), fourth=strongLine(evidence,p4,4), eighth=strongLine(evidence,p8,8);
                if(second)h.add(new Hypothesis("BPSK","CANDIDATE","Second-power spectral line; CW, FSK, interference and other alternatives remain possible"));
                if(fourth)h.add(new Hypothesis("QPSK/OQPSK","ALTERNATIVE","Fourth-power spectral line; timing and phase recovery are unavailable"));
                boolean ambiguousLines=!frequencyLevels && !slowlyVaryingPhase && second && fourth && eighth;
                if(ambiguousLines)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE",
                        "Multiple power-line orders are compatible with continuous-phase signals as well as PSK"));
                if(eighth)h.add(new Hypothesis("8PSK","ALTERNATIVE","Eighth-power spectral line may also arise from lower-order PSK or interference"));
                if(p2==null || p4==null || p8==null || !(second || fourth || eighth))
                    h.add(new Hypothesis("PSK family","ALTERNATIVE", "A missing or weak power line is not evidence against PSK"));
                if(!frequencyLevels && !slowlyVaryingPhase && !ambiguousLines)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE","Relatively stable envelope and variable phase; frequency levels and pulse shape are not established"));
                if(value(evidence,"symmetric_pair.spacing")!=null)h.add(new Hypothesis("Residual-carrier PCM/PSK/PM","ALTERNATIVE","A tentative symmetric pair is compatible but is not evidence of a shared transmitter by itself"));
            } else {
                h.add(new Hypothesis("ASK/OOK, QAM, AM or fading","CANDIDATE","Amplitude variation is compatible with several families and with noise or interference"));
                Double lowFraction=value(evidence,"envelope.low_fraction_relative_p90");
                if(lowFraction!=null && lowFraction>=.20 && lowFraction<=.80)
                    h.add(new Hypothesis("OOK/ASK or gated carrier","ALTERNATIVE",
                            "A substantial fraction of untimed samples has low amplitude relative to the upper envelope; noise, fades, pulse shaping and bursts can also produce this"));
                Double modes=value(evidence,"envelope.relative_histogram.concentrations");
                if(modes!=null && modes>=2 && modes<=32)
                    h.add(new Hypothesis("QAM/ASK or multilevel envelope","ALTERNATIVE",
                            "Several raw amplitude concentrations are compatible with QAM or ASK but also analogue modulation, gating, interference and pulse shaping; symbol timing and constellation clusters are unavailable"));
                if(strongLine(evidence,p2,2) || strongLine(evidence,p4,4) || strongLine(evidence,p8,8))
                    h.add(new Hypothesis("PSK family","ALTERNATIVE","A concentrated power line can also occur with noisy PSK; amplitude modulation and interference remain possible"));
                if(separatedFrequencyPeaks(evidence))
                    h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE","Frequency concentrations can coexist with amplitude variation, noise or interference"));
                addLevelAlternatives(evidence,h);
                h.add(new Hypothesis("Unknown or overlapping signals","ALTERNATIVE","The observed amplitude variation does not establish a waveform family"));
            }
            if(value(evidence,"sinusoidal_phase.modulation_index")!=null)
                h.add(new Hypothesis("Sinusoidal FM/PM","ALTERNATIVE","A conditional single-tone phase model fits; the phase trajectory cannot distinguish physical FM from PM"));
            if(cv>=.30 && value(evidence,"symmetric_pair.spacing")!=null)
                h.add(new Hypothesis("AM or symmetric multitone","ALTERNATIVE","Amplitude variation and symmetric peaks are compatible with AM or unrelated signals"));
            Double centreRatio=value(evidence,"centred_pair.centre_to_pair_power");
            if(centreRatio!=null && centreRatio< -10)
                h.add(new Hypothesis("Suppressed-carrier or independent tones","ALTERNATIVE","A channel-centred symmetric pair has weak centre power; unrelated signals and frequency offset remain possible"));
            return new Result(descriptor().id(),"CANDIDATE","Ordinal exploratory alternatives; correlated features are not independent and no probabilities are calibrated",List.of(),h);
        }
        private Double value(List<Result> results,String id) {
            for(var result:results)for(var measurement:result.measurements())if(measurement.id().equals(id))return measurement.value();
            return null;
        }
        private boolean strongLine(List<Result> evidence,Double peak,int order) {
            Double fraction=value(evidence,"power"+order+".peak_fraction");
            // Older third-party observations may lack this optional measurement.
            return peak!=null && peak>20 && (fraction==null || fraction>=.10);
        }
        private boolean separatedFrequencyPeaks(List<Result> evidence) {
            return frequencyPeakCount(evidence)>=2;
        }
        private boolean hasPhaseSpread(List<Result> evidence) {
            double sum=0,outside=0;
            for(int i=0;i<64;i++) {
                Double v=value(evidence,"frequency_deviation.bin."+String.format(java.util.Locale.ROOT,"%02d",i));
                if(v==null || v<0 || v>1)return false;
                sum+=v;if(i<31 || i>32)outside+=v;
            }
            return Math.abs(sum-1)<=1e-6 && outside>=.05;
        }
        private void addLevelAlternatives(List<Result> evidence,List<Hypothesis> hypotheses) {
            int levels=frequencyPeakCount(evidence);
            if(levels==2 || levels==4) hypotheses.add(new Hypothesis(levels+"-FSK / "+levels+"-level FM","ALTERNATIVE",
                    "Untimed phase-increment histogram has "+levels+" separated concentrations; binning, noise, PM and unrelated signals can produce them"));
        }
        private int frequencyPeakCount(List<Result> evidence) {
            double[] bins=new double[64]; int count=0;double sum=0;
            for(int i=0;i<bins.length;i++) {
                Double v=value(evidence,"frequency_deviation.bin."+String.format(java.util.Locale.ROOT,"%02d",i));
                if(v!=null){if(v<0 || v>1)return 0;bins[i]=v;sum+=v;count++;}
            }
            if(count!=64 || Math.abs(sum-1)>1e-6) return 0;
            // Three-bin smoothing tolerates samples lying on bin boundaries.
            double[] smooth=new double[64];
            for(int i=1;i<63;i++) smooth[i]=bins[i-1]+bins[i]+bins[i+1];
            int peaks=0,last=-3;
            for(int i=2;i<62;i++) if(smooth[i]>=.12 && smooth[i]>smooth[i-1] && smooth[i]>=smooth[i+1] && i-last>=3) {
                peaks++;last=i;
            }
            return peaks;
        }
    }
}
