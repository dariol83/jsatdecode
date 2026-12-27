package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A concise view of ranked measured periodicities and their derived alternatives. */
final class RateHypothesisSummary {
    private static final String COMBINER="jsatdecode.rf.frequency_transition_rate", RATE="jsatdecode.rf.rate";
    private long channel=-1,generation=-1,revision=-1,observed=-1,last=-1;
    private String previous;

    String update(SignalFeatureFactory.Snapshot snapshot) {
        if(snapshot==null){clear();return "Rate hypotheses: waiting for analysis\n";}
        var candidates=extract(snapshot,COMBINER,"combined_rate");
        boolean fallback=false;
        if(candidates.isEmpty()) {candidates=extract(snapshot,RATE,"rate_group");fallback=!candidates.isEmpty();}
        if(!candidates.isEmpty()) {
            channel=snapshot.channelId();generation=snapshot.generation();revision=snapshot.configurationRevision();observed=last=snapshot.firstInputIndex();
            previous=format(candidates,fallback);
            return "Rate hypotheses (sample "+observed+")\n"+previous;
        }
        boolean scheduledSkip=snapshot.results().stream().anyMatch(r->r.providerId().equals(COMBINER)&&r.status().equals("SKIPPED"));
        if(scheduledSkip && previous!=null && snapshot.channelId()==channel && snapshot.generation()==generation
                && snapshot.configurationRevision()==revision && snapshot.firstInputIndex()>last) {
            last=snapshot.firstInputIndex();
            return "Rate hypotheses (sample "+observed+", held until next rate analysis)\n"+previous;
        }
        clear();
        return "Rate hypotheses: no candidate in this window\n";
    }
    private void clear(){channel=generation=revision=observed=last=-1;previous=null;}
    private record Candidate(int rank,double frequency,Double resolution,Double half,Double twice,
                             int features,int methods,int repeated,int windows,boolean cyclic,boolean nearNyquist,boolean fewCycles) { }
    private static List<Candidate> extract(SignalFeatureFactory.Snapshot snapshot,String provider,String prefix) {
        var out=new ArrayList<Candidate>();
        for(var result:snapshot.results()) {
            if(!result.providerId().equals(provider) || !result.status().equals("CANDIDATE"))continue;
            var measurements=result.measurements();
            for(int rank=1;rank<=3;rank++) {
                String id=prefix+"."+rank;var frequency=find(measurements,id+".frequency");
                if(frequency==null || frequency.value()<=0)continue;
                var half=find(measurements,id+".half_interpretation");var twice=find(measurements,id+".double_interpretation");
                out.add(new Candidate(rank,frequency.value(),frequency.uncertainty(),half==null?null:half.value(),twice==null?null:twice.value(),
                        count(measurements,id+".feature_count"),count(measurements,id+".method_count"),
                        count(measurements,id+".repeat_windows"),count(measurements,id+".observed_windows"),
                        count(measurements,id+".conditional_cyclic_support")>0,count(measurements,id+".near_nyquist")>0,
                        count(measurements,id+".few_cycles")>0));
            }
        }
        return out;
    }
    private static SignalFeatureFactory.Measurement find(List<SignalFeatureFactory.Measurement> measurements,String id) {
        for(var m:measurements)if(m.id().equals(id))return m;return null;
    }
    private static int count(List<SignalFeatureFactory.Measurement> measurements,String id) {
        var m=find(measurements,id);return m==null?0:(int)m.value();
    }
    private static String hz(double value) {return String.format(Locale.ROOT,"%.5g Hz",value);}
    private static String format(List<Candidate> candidates,boolean fallback) {
        var text=new StringBuilder();
        if(fallback)text.append("Using spectral/correlation observations; combined ranking unavailable.\n");
        for(var c:candidates) {
            text.append(c.rank()).append(". ").append(hz(c.frequency()));
            if(c.resolution()!=null)text.append(" (resolution ±").append(hz(c.resolution())).append(')');
            text.append(" — ").append(c.features()).append(" features, ").append(c.methods()).append(" methods");
            if(c.windows()>1)text.append(", seen in ").append(c.repeated()).append('/').append(c.windows()).append(" windows");
            if(c.cyclic())text.append(", conditional cyclic support");
            if(c.nearNyquist())text.append(", low samples/period");
            if(c.fewCycles())text.append(", few observed periods");
            text.append('\n');
            if(c.half()!=null || c.twice()!=null) {
                text.append("   Possible interpretations: ");
                if(c.half()!=null)text.append(hz(c.half())).append(" (half)");
                if(c.half()!=null && c.twice()!=null)text.append(", ");
                if(c.twice()!=null)text.append(hz(c.twice())).append(" (double)");
                text.append('\n');
            }
        }
        text.append("Ranked periodicities; symbol rate and harmonics remain to be checked.\n");
        return text.toString();
    }
}
