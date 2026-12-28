package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.Locale;

/** Current-window, conditional noise and interference interpretation. */
final class NoiseValiditySummary {
    private NoiseValiditySummary() { }
    static String format(SignalFeatureFactory.Snapshot snapshot) {
        if(snapshot==null)return "Noise and interference: waiting for analysis\n";
        for(var result:snapshot.results()) {
            if(!result.providerId().equals("jsatdecode.rf.spectrum") || result.status().equals("UNAVAILABLE") || result.status().equals("SKIPPED"))continue;
            Double assessed=get(result,"quality.noise.assessed");
            if(assessed==null || assessed==0)return "Noise and interference: insufficient evidence for validity checks\n";
            boolean uneven=one(result,"quality.noise.uneven"), impulse=one(result,"quality.interference.possible_impulse");
            var text=new StringBuilder("Noise and interference (sample ").append(snapshot.firstInputIndex()).append(")\n");
            if(uneven)text.append("Flat-noise reference suspect: subband levels differ.\n");
            if(impulse)text.append("Possible impulse or burst: window power is uneven.\n");
            if(!uneven && !impulse)text.append("Flat-noise checks passed; reference and signal separation remain unverified.\n");
            Double snr=get(result,"snr.if_flat_gaussian");
            boolean suspect=one(result,"quality.snr.suspect");
            if(snr!=null) {
                text.append(String.format(Locale.ROOT,"Conditional in-band excess/noise: %.1f dB%s\n",snr,suspect || uneven || impulse?" (suspect)":""));
                if(Double.valueOf(0).equals(get(result,"quality.snr.excess_resolved")))text.append("Low excess contrast: noise fluctuations may dominate.\n");
            } else text.append("No positive conditional excess/noise estimate in this window.\n");
            Double lines=get(result,"quality.interference.strong_lines");
            if(lines!=null && lines>=2)text.append(String.format(Locale.ROOT,"%.0f strong spectral lines: possible overlap or modulation; examine the spectrum.\n",lines));
            return text.toString();
        }
        return "Noise and interference: spectrum observations unavailable\n";
    }
    private static boolean one(SignalFeatureFactory.Result r,String id){return Double.valueOf(1).equals(get(r,id));}
    private static Double get(SignalFeatureFactory.Result r,String id){for(var m:r.measurements())if(m.id().equals(id))return m.value();return null;}
}
