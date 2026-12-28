package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;

/** Combines same-window measurements without calibrated confidence claims. */
public final class HypothesisFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.hypotheses", "Exploratory hypotheses", "1.7", SPI_VERSION,
            512,8192,"Untimed moment/line heuristics do not validate waveform order, coding or protocol"); }
    @Override public Analyser create() { return new Combiner(); }
    private final class Combiner implements FusionAnalyser {
        private final java.util.ArrayDeque<String> history=new java.util.ArrayDeque<>();
        private long channel=-1,generation,revision,end,lastIndex,lastTime;
        private double sampleRate;
        private eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelRequest request;
        private boolean prepared;
        @Override public void reset() {history.clear();channel=-1;prepared=false;}
        @Override public Result analyse(Input input) {
            var x=input.samples();prepared=false;
            if(channel!=input.channelId() || generation!=x.generation() || revision!=input.configurationRevision()
                    || sampleRate!=x.sampleRate() || !input.channel().equals(request))reset();
            if(channel!=-1 && (x.firstInputIndex()<=lastIndex || x.timestampNanos()<=lastTime))reset();
            if(channel==-1 || x.firstInputIndex()>=end) {
                try {
                    end=Math.addExact(x.firstInputIndex(),Math.multiplyExact((long)x.size(),x.decimation()));
                    channel=input.channelId();generation=x.generation();revision=input.configurationRevision();sampleRate=x.sampleRate();
                    request=input.channel();lastIndex=x.firstInputIndex();lastTime=x.timestampNanos();prepared=true;
                } catch(ArithmeticException overflow) {reset();}
            }
            return new Result(descriptor().id(),"READY","Waiting for same-window observations",List.of(),List.of());
        }
        private Result finish(Result result,List<Result> evidence) {
            var m=new ArrayList<>(result.measurements());
            Double noise=value(evidence,"quality.noise.assessed"),suspect=value(evidence,"quality.snr.suspect"),
                    impulse=value(evidence,"quality.interference.possible_impulse"),transientFlag=value(evidence,"power.possible_transient");
            boolean assessed=noise!=null && noise==1;
            boolean warning=suspect!=null && suspect==1 || impulse!=null && impulse==1 || transientFlag!=null && transientFlag==1;
            m.add(new Measurement("modulation.quality.assessed",assessed?1:0,"flag",null,"same-window conditional noise and interference evidence; missing evidence is not negative evidence"));
            m.add(new Measurement("modulation.quality.suspect",warning?1:0,"flag",null,"noise/SNR, possible impulse or sampled transient warning; does not disprove a family"));
            String explanation=result.explanation()+(warning?"; data quality cautions apply to these hypotheses":assessed?"; noise validity checks are conditional":"; noise validity assessment unavailable");
            if(prepared) {
                String top=result.hypotheses().isEmpty()?"":result.hypotheses().getFirst().family();
                if(history.size()==8)history.removeFirst();history.addLast(top);
                int matches=0,conflicts=0;for(String old:history)if(!old.isEmpty()){if(old.equals(top) && !top.isEmpty())matches++;else if(!top.isEmpty())conflicts++;}
                String method="up to eight analysed non-overlapping same-configuration windows, including windows with no candidate; exact leading-family match, not independent confidence";
                m.add(new Measurement("modulation.repeatability.windows",history.size(),"count",null,method));
                if(!top.isEmpty()) {
                    m.add(new Measurement("modulation.repeatability.matches",matches,"count",null,method));
                    m.add(new Measurement("modulation.repeatability.conflicts",conflicts,"count",null,method));
                }
                prepared=false;
            }
            return new Result(result.providerId(),result.status(),explanation,m,result.hypotheses());
        }
        @Override public Result combine(List<Result> evidence) {
            Double cv=value(evidence,"envelope.coefficient_of_variation"), coherence=value(evidence,"phase_increment.coherence"),
                    peak=value(evidence,"peak.to_median"), p2=value(evidence,"power2.peak_to_median"),
                    p4=value(evidence,"power4.peak_to_median"), p8=value(evidence,"power8.peak_to_median");
            boolean transition2=transitionMoment(evidence,2),transition4=transitionMoment(evidence,4),transition8=transitionMoment(evidence,8);
            boolean frequencyLevels=separatedFrequencyPeaks(evidence);
            // Suppressed-carrier PSK need not have a narrow line in its original spectrum.
            boolean line = peak != null && peak >= 15 || p2 != null && p2 > 20 || p4 != null && p4 > 20 || p8 != null && p8 > 20
                    || transition2 || transition4 || transition8 || frequencyLevels;
            if(cv==null || coherence==null || !line)
                return finish(new Result(descriptor().id(),"INCONCLUSIVE","Insufficient compatible spectral and phase evidence; unavailable input is not refutation",List.of(),List.of()),evidence);
            var h=new ArrayList<Hypothesis>();
            if(cv<.03 && coherence>.9999) {
                h.add(new Hypothesis("CW","CANDIDATE","Strong peak with nearly constant amplitude and phase increment; narrow FM or other signals remain possible"));
            } else if(cv<.30) {
                boolean slowlyVaryingPhase=!frequencyLevels && coherence>.99 && hasPhaseSpread(evidence);
                if(frequencyLevels || slowlyVaryingPhase)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","CANDIDATE",
                        frequencyLevels ? "Separated instantaneous-frequency concentrations; phase modulation, interference and other alternatives remain possible"
                                : "Highly coherent successive phase increments; slow phase transitions, oversampled PSK, interference and other alternatives remain possible"));
                if(frequencyLevels) addLevelAlternatives(evidence,h);
                boolean secondLine=strongLine(evidence,p2,2),fourthLine=strongLine(evidence,p4,4);
                boolean second=secondLine || transition2, fourth=fourthLine || transition4,
                        eighth=strongLine(evidence,p8,8) || transition8;
                // OQPSK may have binary-looking transitions even with a strong fourth-order line.
                boolean preferFourth=fourthLine && !secondLine && transition2;
                String binaryReason=transition2?"Second-order phase-transition concentration; FSK, noise and interference remain possible":"Second-power spectral line; CW, FSK, interference and other alternatives remain possible";
                if(second && !preferFourth)h.add(new Hypothesis("BPSK","CANDIDATE",binaryReason));
                if(fourth)h.add(new Hypothesis("QPSK/OQPSK","ALTERNATIVE",transition4?"Fourth-order phase-transition concentration; timing and phase recovery are unavailable":"Fourth-power spectral line; timing and phase recovery are unavailable"));
                if(second && preferFourth)h.add(new Hypothesis("BPSK","ALTERNATIVE",binaryReason));
                boolean ambiguousLines=!frequencyLevels && !slowlyVaryingPhase && second && fourth && eighth;
                if(ambiguousLines)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE",
                        "Multiple power-line orders are compatible with continuous-phase signals as well as PSK"));
                if(eighth)h.add(new Hypothesis("8PSK","ALTERNATIVE",transition8?"Eighth-order phase-transition concentration; lower-order PSK, FSK and interference can also fit":"Eighth-power spectral line may also arise from lower-order PSK or interference"));
                if(p2==null || p4==null || p8==null || !(second || fourth || eighth))
                    h.add(new Hypothesis("PSK family","ALTERNATIVE", "A missing or weak power line is not evidence against PSK"));
                if(!frequencyLevels && !slowlyVaryingPhase && !ambiguousLines)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE","Relatively stable envelope and variable phase; frequency levels and pulse shape are not established"));
                if(value(evidence,"symmetric_pair.spacing")!=null) {
                    Double ratio=value(evidence,"symmetric_pair.center_to_pair_power");
                    var residual=new Hypothesis("Residual-carrier PCM/PSK/PM","ALTERNATIVE",
                            "A narrow peak with a tentative symmetric pair is compatible with a residual-carrier signal; unrelated tones and interference also fit");
                    // A visible carrier and sidebands are a useful early alternative, not a PM proof.
                    if(peak!=null && peak>=15 && ratio!=null && ratio>=0)h.add(Math.min(1,h.size()),residual);
                    else h.add(residual);
                }
            } else {
                h.add(new Hypothesis("ASK/OOK, QAM, AM or fading","CANDIDATE","Amplitude variation is compatible with several families and with noise or interference"));
                Double lowFraction=value(evidence,"envelope.low_fraction_relative_p90");
                if(lowFraction!=null && lowFraction>=.20 && lowFraction<=.80)
                    h.add(new Hypothesis("OOK/ASK or gated carrier","ALTERNATIVE",
                            "A substantial fraction of untimed samples has low amplitude relative to the upper envelope; noise, fades, pulse shaping and bursts can also produce this"));
                Double secondFraction=value(evidence,"power2.peak_fraction");
                if(lowFraction!=null && lowFraction<.20 && coherence<.99 && secondFraction!=null && secondFraction>=.15 && strongLine(evidence,p2,2))
                    h.add(new Hypothesis("BPSK","ALTERNATIVE",
                            "A concentrated second-power line and varying phase are compatible with pulse-shaped BPSK; ASK, AM and interference remain possible"));
                Double modes=value(evidence,"envelope.relative_histogram.concentrations");
                if(modes!=null && modes>=2 && modes<=32)
                    h.add(new Hypothesis("QAM/ASK or multilevel envelope","ALTERNATIVE",
                            "Several raw amplitude concentrations are compatible with QAM or ASK but also analogue modulation, gating, interference and pulse shaping; symbol timing and constellation clusters are unavailable"));
                boolean pskSupport=strongLine(evidence,p2,2) || strongLine(evidence,p4,4) || strongLine(evidence,p8,8) || transition2 || transition4 || transition8;
                if(pskSupport || cv<.38 && coherence<.995)
                    h.add(new Hypothesis("PSK family","ALTERNATIVE",pskSupport
                            ? "A concentrated power line or phase transition is compatible with PSK; amplitude modulation and interference remain possible"
                            : "Moderate amplitude variation and changing phase also permit shaped or noisy PSK; QAM, AM, fading and interference remain possible"));
                if(frequencyLevels)
                    h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE","Frequency concentrations can coexist with amplitude variation, noise or interference"));
                addLevelAlternatives(evidence,h);
                h.add(new Hypothesis("Unknown or overlapping signals","ALTERNATIVE","The observed amplitude variation does not establish a waveform family"));
            }
            Double broadOffset=value(evidence,"wide_sideband.peak.pair.mean_offset"),
                    broadAsymmetry=value(evidence,"wide_sideband.peak.pair.offset_asymmetry"),
                    broadResolution=value(evidence,"wide_sideband.block_width"),
                    broadCarrier=value(evidence,"wide_sideband.peak.pair.carrier_to_sidebands"),
                    broadLeftPeak=value(evidence,"wide_sideband.peak.left.peak_bin_fraction"),
                    broadRightPeak=value(evidence,"wide_sideband.peak.right.peak_bin_fraction");
            if(broadOffset!=null && broadAsymmetry!=null && broadResolution!=null && broadCarrier!=null
                    && broadLeftPeak!=null && broadRightPeak!=null && broadLeftPeak<.45 && broadRightPeak<.45
                    && broadAsymmetry<=.25*broadOffset+broadResolution
                    && h.stream().noneMatch(candidate -> candidate.family().equals("Residual-carrier PCM/PSK/PM")))
                h.add(Math.min(1,h.size()),new Hypothesis("Residual-carrier PCM/PSK/PM","ALTERNATIVE",
                        "A narrow peak with approximately symmetric broad excess regions is compatible with a residual-carrier signal; independent signals and interference also fit"));
            if(value(evidence,"sinusoidal_phase.modulation_index")!=null)
                h.add(new Hypothesis("Sinusoidal FM/PM","ALTERNATIVE","A conditional single-tone phase model fits; the phase trajectory cannot distinguish physical FM from PM"));
            if(cv>=.30 && value(evidence,"symmetric_pair.spacing")!=null)
                h.add(new Hypothesis("AM or symmetric multitone","ALTERNATIVE","Amplitude variation and symmetric peaks are compatible with AM or unrelated signals"));
            Double centreRatio=value(evidence,"centred_pair.centre_to_pair_power");
            if(centreRatio!=null && centreRatio< -10)
                h.add(new Hypothesis("Suppressed-carrier or independent tones","ALTERNATIVE","A channel-centred symmetric pair has weak centre power; unrelated signals and frequency offset remain possible"));
            if(!h.isEmpty() && h.getFirst().status().equals("ALTERNATIVE")) {
                var first=h.getFirst();h.set(0,new Hypothesis(first.family(),"CANDIDATE",first.explanation()));
            }
            return finish(new Result(descriptor().id(),"CANDIDATE","Ordinal exploratory alternatives; correlated features are not independent and no probabilities are calibrated",List.of(),h),evidence);
        }
        private Double value(List<Result> results,String id) {
            for(var result:results) {
                if(result.status().equals("SKIPPED") || result.status().equals("UNAVAILABLE") || result.status().equals("INSUFFICIENT") || result.status().equals("UNSUPPORTED"))continue;
                for(var measurement:result.measurements())if(measurement.id().equals(id))return measurement.value();
            }
            return null;
        }
        private boolean transitionMoment(List<Result> evidence,int order) {
            Double accepted=value(evidence,"transition_phase.accepted_fraction"),fraction=value(evidence,"transition_phase.fraction"),
                    count=value(evidence,"transition_phase.count"),moment=value(evidence,"transition_phase.moment"+order);
            return accepted!=null && accepted>=.6 && fraction!=null && fraction>=.001 && fraction<=.45
                    && count!=null && count>=24 && moment!=null && moment>=.8 && moment<=1.00001;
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
