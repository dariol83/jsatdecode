package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.Locale;
/** Current-window tentative activity observations. */
final class ActivitySummary {
    private ActivitySummary() { }
    static String format(SignalFeatureFactory.Snapshot snapshot) {
        if(snapshot==null)return "Activity: waiting for analysis\n";
        for(var r:snapshot.results())if(r.providerId().equals("jsatdecode.rf.activity") && !r.status().equals("SKIPPED") && !r.status().equals("UNAVAILABLE")) {
            Double steady=value(r,"activity.possible_continuous"),fades=value(r,"activity.possible_fades"),events=value(r,"activity.events");
            if(steady==null && fades==null && events==null)return "Activity: insufficient evidence\n";
            var s=new StringBuilder("Activity (sample ").append(snapshot.firstInputIndex()).append("): ");
            boolean found=false;
            if(steady!=null && steady==1){s.append("possible continuously present coherent energy; ");found=true;}
            if(fades!=null && fades>0){s.append(String.format(Locale.ROOT,"%.0f possible fade(s); ",fades));found=true;}
            if(events!=null && events>0){s.append(String.format(Locale.ROOT,"%.0f sampled event(s); ",events));found=true;}
            if(!found)s.append("no distinct activity pattern in this window; ");
            return s.append("sampled evidence, not continuous occupancy.\n").toString();
        }
        return "Activity: observations unavailable\n";
    }
    private static Double value(SignalFeatureFactory.Result r,String id){for(var m:r.measurements())if(m.id().equals(id))return m.value();return null;}
}
