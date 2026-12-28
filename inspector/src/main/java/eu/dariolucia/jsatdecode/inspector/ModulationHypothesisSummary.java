package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;

/** Presents the current window's ordinal modulation hypotheses to the analyst. */
final class ModulationHypothesisSummary {
    private static final String COMBINER="jsatdecode.rf.hypotheses", FEATURE="jsatdecode.rf.modulation";
    private ModulationHypothesisSummary() { }
    static String format(SignalFeatureFactory.Snapshot snapshot) {
        if(snapshot==null)return "Modulation hypotheses: waiting for analysis\n";
        List<SignalFeatureFactory.Hypothesis> hypotheses=find(snapshot,COMBINER);boolean fallback=false;
        if(hypotheses.isEmpty()){hypotheses=find(snapshot,FEATURE);fallback=!hypotheses.isEmpty();}
        if(hypotheses.isEmpty())return "Modulation hypotheses: no candidate in this window\n";
        var text=new StringBuilder("Modulation hypotheses (sample ").append(snapshot.firstInputIndex()).append(")\n");
        if(fallback)text.append("Using basic modulation observations; combined ranking unavailable.\n");
        if(!fallback)for(var result:snapshot.results())if(result.providerId().equals(COMBINER)) {
            Double assessed=measurement(result,"modulation.quality.assessed"),suspect=measurement(result,"modulation.quality.suspect");
            if(Double.valueOf(1).equals(suspect))text.append("Data-quality cautions apply to these hypotheses.\n");
            else if(Double.valueOf(0).equals(assessed))text.append("Noise validity assessment unavailable.\n");
            Double windows=measurement(result,"modulation.repeatability.windows"),matches=measurement(result,"modulation.repeatability.matches"),conflicts=measurement(result,"modulation.repeatability.conflicts");
            if(windows!=null && matches!=null && conflicts!=null)text.append(String.format(java.util.Locale.ROOT,
                    "Leading family: %.0f of %.0f observed windows; %.0f conflicting leaders.\n",matches,windows,conflicts));
            break;
        }
        for(int i=0;i<hypotheses.size();i++) {
            var h=hypotheses.get(i);
            text.append(i+1).append(". ").append(h.family());
            if(!h.explanation().isBlank())text.append(" — ").append(h.explanation());
            text.append('\n');
        }
        text.append("Ranked possibilities for investigation.\n");
        return text.toString();
    }
    private static List<SignalFeatureFactory.Hypothesis> find(SignalFeatureFactory.Snapshot snapshot,String provider) {
        for(var result:snapshot.results())if(result.providerId().equals(provider) && !result.status().equals("SKIPPED")
                && !result.status().equals("UNAVAILABLE") && !result.hypotheses().isEmpty())return result.hypotheses();
        return List.of();
    }
    private static Double measurement(SignalFeatureFactory.Result r,String id) {
        for(var m:r.measurements())if(m.id().equals(id))return m.value();return null;
    }

}
