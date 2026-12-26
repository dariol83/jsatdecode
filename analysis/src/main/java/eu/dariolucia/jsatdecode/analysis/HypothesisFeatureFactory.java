package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;

/** Combines same-window measurements without calibrated confidence claims. */
public final class HypothesisFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.hypotheses", "Exploratory hypotheses", "1.2", SPI_VERSION,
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
                if(frequencyLevels)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","CANDIDATE",
                        "Separated instantaneous-frequency concentrations; phase modulation, interference and other alternatives remain possible"));
                boolean second=strongLine(evidence,p2,2), fourth=strongLine(evidence,p4,4), eighth=strongLine(evidence,p8,8);
                if(second)h.add(new Hypothesis("BPSK","CANDIDATE","Second-power spectral line; CW, FSK, interference and other alternatives remain possible"));
                if(fourth)h.add(new Hypothesis("QPSK/OQPSK","ALTERNATIVE","Fourth-power spectral line; timing and phase recovery are unavailable"));
                if(eighth)h.add(new Hypothesis("8PSK","ALTERNATIVE","Eighth-power spectral line may also arise from lower-order PSK or interference"));
                if(p2==null || p4==null || p8==null || !(second || fourth || eighth))
                    h.add(new Hypothesis("PSK family","ALTERNATIVE", "A missing or weak power line is not evidence against PSK"));
                if(!frequencyLevels)h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE","Relatively stable envelope and variable phase; frequency levels and pulse shape are not established"));
                if(value(evidence,"symmetric_pair.spacing")!=null)h.add(new Hypothesis("Residual-carrier PCM/PSK/PM","ALTERNATIVE","A tentative symmetric pair is compatible but is not evidence of a shared transmitter by itself"));
            } else {
                h.add(new Hypothesis("ASK/OOK, QAM, AM or fading","CANDIDATE","Amplitude variation is compatible with several families and with noise or interference"));
                if(strongLine(evidence,p2,2) || strongLine(evidence,p4,4) || strongLine(evidence,p8,8))
                    h.add(new Hypothesis("PSK family","ALTERNATIVE","A concentrated power line can also occur with noisy PSK; amplitude modulation and interference remain possible"));
                if(separatedFrequencyPeaks(evidence))
                    h.add(new Hypothesis("FSK/CPFSK/MSK/GMSK or FM/PM","ALTERNATIVE","Frequency concentrations can coexist with amplitude variation, noise or interference"));
                h.add(new Hypothesis("Unknown or overlapping signals","ALTERNATIVE","The observed amplitude variation does not establish a waveform family"));
            }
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
            double[] bins=new double[64]; int count=0;
            for(int i=0;i<bins.length;i++) {
                Double v=value(evidence,"frequency_deviation.bin."+String.format(java.util.Locale.ROOT,"%02d",i));
                if(v!=null){bins[i]=v;count++;}
            }
            if(count!=64) return false;
            // Three-bin smoothing tolerates samples lying on bin boundaries.
            double[] smooth=new double[64];
            for(int i=1;i<63;i++) smooth[i]=bins[i-1]+bins[i]+bins[i+1];
            for(int i=2;i<61;i++) if(smooth[i]>=.12 && smooth[i]>smooth[i-1] && smooth[i]>=smooth[i+1])
                for(int j=i+3;j<62;j++) if(smooth[j]>=.12 && smooth[j]>smooth[j-1] && smooth[j]>=smooth[j+1]) return true;
            return false;
        }
    }
}
