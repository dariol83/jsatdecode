package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Measurement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Bounded, descriptive grouping of actual rate observations, not a rate validator. */
final class RateCandidateReconciler {
    private static final Pattern CANDIDATE=Pattern.compile("(envelope|envelope_change|phase_change|frequency_transition|frequency_transition_smooth|conjugate_cyclic)_(spectrum|autocorrelation)\\.candidate\\.[123]");
    private record Observation(double frequency,double resolution,String feature,String method,int rank) { }
    private static final class Group {
        final Observation representative;
        final Set<String> features=new HashSet<>(), methods=new HashSet<>();
        int bestRank;
        Observation bestCyclic;
        Group(Observation first) {representative=first;bestRank=first.rank();add(first);}
        void add(Observation o) {features.add(o.feature());methods.add(o.method());bestRank=Math.min(bestRank,o.rank());
            if(o.feature().equals("conjugate_cyclic") && (bestCyclic==null || o.rank()<bestCyclic.rank()))bestCyclic=o;
        }
    }
    private RateCandidateReconciler() { }
    static void append(List<Measurement> output) { append(output, "rate_group", 184, false); }
    static void append(List<Measurement> output, String prefix, int capacityThreshold, boolean retainCyclicAlternative) {
        var observations=new ArrayList<Observation>();
        for(var m:List.copyOf(output)) {
            var matcher=CANDIDATE.matcher(m.id());
            if(matcher.matches() && m.value()>0 && m.uncertainty()!=null && m.uncertainty()>0)
                observations.add(new Observation(m.value(),m.uncertainty(),matcher.group(1),matcher.group(2),
                        m.id().charAt(m.id().length()-1)-'0'));
        }
        // Rank order, then stable provider/feature order; representative is always an actual observation.
        observations.sort(Comparator.comparingInt(Observation::rank));
        var groups=new ArrayList<Group>();
        for(var o:observations) {
            Group closest=null;double difference=Double.POSITIVE_INFINITY;
            for(var g:groups) {
                double d=Math.abs(o.frequency()-g.representative.frequency());
                if(d<=Math.max(o.resolution(),g.representative.resolution()) && d<difference){closest=g;difference=d;}
            }
            if(closest==null)groups.add(new Group(o));else closest.add(o);
        }
        groups.sort(Comparator.<Group>comparingInt(g->g.methods.size()).reversed()
                .thenComparing(Comparator.comparingInt((Group g)->g.features.size()).reversed())
                .thenComparingInt(g->g.bestRank));
        var selected=new ArrayList<>(groups.subList(0,Math.min(3,groups.size())));
        Group bestCyclic=null;
        if(retainCyclicAlternative)bestCyclic=groups.stream().filter(g->g.bestCyclic!=null)
                .min(Comparator.comparingInt(g->g.bestCyclic.rank())).orElse(null);
        if(bestCyclic!=null && !selected.contains(bestCyclic)) {
            if(selected.size()==3)selected.set(2,bestCyclic);else selected.add(bestCyclic);
        }
        for(int i=0;i<selected.size() && output.size()<=capacityThreshold;i++) {
            Group g=selected.get(i);var r=g==bestCyclic?g.bestCyclic:g.representative;int related=0;
            for(var other:groups) if(other!=g) {
                double f=other.representative.frequency(), tol=Math.max(2*r.resolution(),other.representative.resolution());
                if(Math.abs(f-2*r.frequency())<=tol || Math.abs(2*f-r.frequency())<=tol)related++;
            }
            String id=prefix+"."+(i+1), method="observed peak grouped within the larger reported resolution; ordinal support only; correlated features are not independent and a candidate is not a validated symbol rate";
            output.add(new Measurement(id+".frequency",r.frequency(),"Hz",r.resolution(),method+"; representative="+r.feature()+"_"+r.method()));
            output.add(new Measurement(id+".feature_count",g.features.size(),"count",null,method));
            output.add(new Measurement(id+".method_count",g.methods.size(),"count",null,method));
            output.add(new Measurement(id+".observed_half_double_groups",related,"count",null,"other observed groups near half or twice this frequency; unrelated peaks are possible"));
            if(retainCyclicAlternative)output.add(new Measurement(id+".conditional_cyclic_support",g.features.contains("conjugate_cyclic")?1:0,"flag",null,
                    "conditional nonconjugate cyclic peak grouped into this candidate; its carrier assumption may be wrong and shared observations are not independent"));
        }
    }
}
