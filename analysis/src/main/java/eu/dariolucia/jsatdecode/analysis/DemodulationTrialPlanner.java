package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Family;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.List;
/** Bounded exploratory plans from a single feature snapshot; never a validated decode. */
public final class DemodulationTrialPlanner {
    private DemodulationTrialPlanner() { }
    public record Plan(String providerId,Configuration configuration,String rationale) { }
    public static List<Plan> plan(SignalFeatureFactory.Snapshot snapshot,Iterable<SignalDemodulatorFactory> providers) {
        var factories=new ArrayList<SignalDemodulatorFactory>();for(var p:providers){if(factories.size()==64)break;if(p.descriptor().spiVersion()==SignalDemodulatorFactory.SPI_VERSION)factories.add(p);}
        var rates=new ArrayList<Double>();var families=new ArrayList<Family>();Double carrier=null;
        for(var r:snapshot.results()) {
            if(r.status().equals("SKIPPED") || r.status().equals("UNAVAILABLE") || r.status().equals("UNSUPPORTED") || r.status().equals("INSUFFICIENT"))continue;
            for(var m:r.measurements()) {
                if(m.id().matches("combined_rate\\.[123]\\.frequency") && m.value()>0 && m.value()<=snapshot.sampleRate()/2 && !rates.contains(m.value()))rates.add(m.value());
                if(m.id().equals("peak.offset"))carrier=m.value();
            }
            for(var h:r.hypotheses()) {if(h.status().equals("REJECTED") || h.status().equals("UNSUPPORTED") || h.status().equals("INSUFFICIENT"))continue; String f=h.family();
                if(f.equals("BPSK"))add(families,Family.BPSK);
                else if(f.equals("QPSK/OQPSK")){add(families,Family.QPSK);add(families,Family.OQPSK);}
                else if(f.equals("8PSK"))add(families,Family.PSK8);
                else if(f.startsWith("2-FSK"))add(families,Family.FSK2);
                else if(f.startsWith("4-FSK"))add(families,Family.FSK4);
                else if(f.startsWith("OOK/ASK"))add(families,Family.OOK);
                else if(f.startsWith("QAM/ASK"))add(families,Family.QAM16);
            }
        }
        var out=new ArrayList<Plan>();double f=carrier==null?0:carrier;
        if(!Double.isFinite(f)||Math.abs(f)>=snapshot.sampleRate()/2)f=0;
        for(double rate:rates)for(var family:families) {
            if(out.size()>=4)return List.copyOf(out);
            double period=snapshot.sampleRate()/rate;
            boolean psk=family==Family.BPSK || family==Family.QPSK;
            String preferred=psk && period>=2 && period<=64 && Math.abs(period-Math.rint(period))<1e-8?"jsatdecode.demod.timing_psk":
                    psk && period>=4 && period<=64?"jsatdecode.demod.gardner_costas_psk":"jsatdecode.demod.assisted_strobe";
            SignalDemodulatorFactory selected=null;for(var p:factories)if(p.descriptor().id().equals(preferred) && p.descriptor().families().contains(family)){selected=p;break;}
            if(selected==null && preferred.equals("jsatdecode.demod.gardner_costas_psk"))for(var p:factories)if(p.descriptor().id().equals("jsatdecode.demod.gardner_psk") && p.descriptor().families().contains(family)){selected=p;break;}
            if(selected==null)for(var p:factories)if(p.descriptor().families().contains(family)){selected=p;break;}
            if(selected==null)continue;
            var cfg=new Configuration(family,snapshot.sampleRate(),rate,f,0,period/2,1,.5);
            out.add(new Plan(selected.descriptor().id(),cfg,"Exploratory same-window rate and family; peak is only a carrier prior; amplitude and timing are defaults, not lock or validation"));
        }
        // Preserve the family/rate-first budget, then spend any spare slots on
        // simultaneous tracking alongside the integer-grid acquisition trial.
        for(var plan:List.copyOf(out)) {
            if(out.size()>=4)break;
            if(!plan.providerId().equals("jsatdecode.demod.timing_psk") || plan.configuration().sampleRate()/plan.configuration().symbolRate()<4)continue;
            for(var provider:factories)if(provider.descriptor().id().equals("jsatdecode.demod.gardner_costas_psk")
                    && provider.descriptor().families().contains(plan.configuration().family())) {
                out.add(new Plan(provider.descriptor().id(),plan.configuration(),"Alternative tracking trial; initial carrier, rate and timing remain tentative"));break;
            }
        }
        return List.copyOf(out);
    }
    private static void add(List<Family> a,Family f){if(!a.contains(f))a.add(f);}
}
