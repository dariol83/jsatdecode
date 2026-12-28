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
}
