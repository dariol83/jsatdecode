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
    public record Plan(String providerId,Configuration configuration,String rationale,java.util.Map<String,Double> parameters) {
        public Plan { java.util.Objects.requireNonNull(providerId);java.util.Objects.requireNonNull(configuration);java.util.Objects.requireNonNull(rationale);parameters=java.util.Map.copyOf(parameters); }
        public Plan(String providerId,Configuration configuration,String rationale){this(providerId,configuration,rationale,java.util.Map.of());}
    }
    public static List<Plan> plan(SignalFeatureFactory.Snapshot snapshot,Iterable<SignalDemodulatorFactory> providers) {
        var factories=new ArrayList<SignalDemodulatorFactory>();for(var p:providers){if(factories.size()==64)break;if(p.descriptor().spiVersion()==SignalDemodulatorFactory.SPI_VERSION)factories.add(p);}
        var rates=new ArrayList<Double>();var families=new ArrayList<Family>();Double carrier=null;
        Double pmCarrier=null,pmSpacing=null,fskCenter=null,fskDeviation=null; boolean broadFsk=false;
        for(var r:snapshot.results()) {
            if(r.status().equals("SKIPPED") || r.status().equals("UNAVAILABLE") || r.status().equals("UNSUPPORTED") || r.status().equals("INSUFFICIENT"))continue;
            if(r.providerId().equals("jsatdecode.rf.spectrum") && r.status().equals("OBSERVED")) {
                Double candidate=value(r,"wide_sideband.peak.reference_offset"), spacing=value(r,"wide_sideband.peak.pair.mean_offset"),
                        width=value(r,"wide_sideband.block_width"), asym=value(r,"wide_sideband.peak.pair.offset_asymmetry"),
                        ratio=value(r,"wide_sideband.peak.pair.carrier_to_sidebands"),
                        left=value(r,"wide_sideband.peak.left.edge_truncated"),right=value(r,"wide_sideband.peak.right.edge_truncated");
                if(candidate!=null && spacing!=null && width!=null && asym!=null && ratio!=null && left!=null && right!=null
                        && spacing>0 && width>0 && left==0 && right==0 && asym<=Math.max(2*width,.25*spacing)) {
                    pmCarrier=candidate;pmSpacing=spacing;
                }
            }
            if(r.providerId().equals("jsatdecode.rf.quality") && r.status().equals("OBSERVED")) {
                Double mean=value(r,"frequency.circular_mean"),low=value(r,"frequency_deviation.p10"),high=value(r,"frequency_deviation.p90");
                if(mean!=null && low!=null && high!=null && high>low) {
                    fskCenter=mean+(low+high)/2;fskDeviation=(high-low)/2;
                }
            }
            for(var m:r.measurements()) {
                if(m.id().matches("combined_rate\\.[123]\\.frequency") && m.value()>0 && m.value()<=snapshot.sampleRate()/2 && !rates.contains(m.value()))rates.add(m.value());
                if(m.id().equals("peak.offset"))carrier=m.value();
            }
            for(var h:r.hypotheses()) {if(h.status().equals("REJECTED") || h.status().equals("UNSUPPORTED") || h.status().equals("INSUFFICIENT"))continue; String f=h.family();
                if(f.equals("FSK/CPFSK/MSK/GMSK or FM/PM"))broadFsk=true;
                else if(f.equals("Residual-carrier PCM/PSK/PM"))add(families,Family.RESIDUAL_CARRIER_PM);
                else if(f.equals("BPSK"))add(families,Family.BPSK);
                else if(f.equals("QPSK/OQPSK")){add(families,Family.QPSK);add(families,Family.OQPSK);}
                else if(f.equals("8PSK"))add(families,Family.PSK8);
                else if(f.startsWith("2-FSK"))add(families,Family.FSK2);
                else if(f.startsWith("4-FSK"))add(families,Family.FSK4);
                else if(f.startsWith("OOK/ASK"))add(families,Family.OOK);
                else if(f.startsWith("QAM/ASK"))add(families,Family.QAM16);
            }
        }
        if(broadFsk && fskCenter!=null && fskDeviation!=null)add(families,Family.FSK2);
        if(pmCarrier!=null && pmSpacing!=null && families.remove(Family.RESIDUAL_CARRIER_PM))families.addFirst(Family.RESIDUAL_CARRIER_PM);
        var out=new ArrayList<Plan>();double f=carrier==null?0:carrier;
        if(!Double.isFinite(f)||Math.abs(f)>=snapshot.sampleRate()/2)f=0;
        for(double rate:rates)for(var family:families) {
            if(out.size()>=4)return List.copyOf(out);
            double period=snapshot.sampleRate()/rate;
            if(family==Family.RESIDUAL_CARRIER_PM) {
                if(pmCarrier==null || pmSpacing==null)continue;
                int nominal=(int)Math.rint(period);
                if(nominal<8 || nominal>64 || Math.abs(period-nominal)>nominal*.01)continue;
                double adjustedRate=snapshot.sampleRate()/nominal;
                if(pmSpacing<1.25*adjustedRate || Math.abs(pmCarrier)+pmSpacing+adjustedRate/2>=snapshot.sampleRate()/2)continue;
                SignalDemodulatorFactory selected=null;
                for(var p:factories)if(p.descriptor().id().equals("jsatdecode.demod.residual_pm_timing_bpsk") && p.descriptor().families().contains(family)){selected=p;break;}
                if(selected==null)continue;
                var cfg=new Configuration(family,snapshot.sampleRate(),adjustedRate,pmCarrier,0,nominal/2.0,1,.5);
                out.add(new Plan(selected.descriptor().id(),cfg,"Exploratory PM trial: spectral peak and symmetric broad sidebands are priors, not proof; measured rate "+rate+" Hz snapped to "+adjustedRate+" symbols/s; initial phases and timing are defaults",java.util.Map.of("subcarrier_hz",pmSpacing,"subcarrier_phase_radians",0.0)));
                continue;
            }
            boolean psk=family==Family.BPSK || family==Family.QPSK;
            if(family==Family.OQPSK && period>=4 && period<=64) {
                SignalDemodulatorFactory selected=null;
                for(var provider:factories)if(provider.descriptor().id().equals("jsatdecode.demod.gardner_costas_psk") && provider.descriptor().families().contains(family)){selected=provider;break;}
                if(selected!=null) {
                    var cfg=new Configuration(family,snapshot.sampleRate(),rate,f,0,period/2,1,.5);
                    out.add(new Plan(selected.descriptor().id(),cfg,"Exploratory offset-QPSK tracking; half-symbol Q alignment and initial timing/carrier remain tentative"));continue;
                }
            }
            double candidateDeviation=fskDeviation==null?0:fskDeviation/(family==Family.FSK4?3:1);
            if((family==Family.FSK2 || family==Family.FSK4) && fskCenter!=null && fskDeviation!=null && period>=4 && period<=64
                    && candidateDeviation>=rate*.02 && candidateDeviation<=rate*2
                    && Math.abs(fskCenter)+fskDeviation<snapshot.sampleRate()/2) {
                SignalDemodulatorFactory selected=null;
                for(var provider:factories)if(provider.descriptor().id().equals("jsatdecode.demod.tracking_fsk") && provider.descriptor().families().contains(family)){selected=provider;break;}
                if(selected==null && family==Family.FSK2 && period>=8 && Math.abs(period-Math.rint(period))<1e-8)
                    for(var provider:factories)if(provider.descriptor().id().equals("jsatdecode.demod.noncoherent_fsk") && provider.descriptor().families().contains(family)){selected=provider;break;}
                if(selected!=null) {
                    var cfg=new Configuration(family,snapshot.sampleRate(),rate,fskCenter,0,period/2,1,.5);
                    out.add(new Plan(selected.descriptor().id(),cfg,"Exploratory noncoherent FSK; frequency percentiles are priors and may include noise or interference",java.util.Map.of("deviation_hz",candidateDeviation)));continue;
                }
            }
            String preferred=psk && period>=2 && period<=64 && Math.abs(period-Math.rint(period))<1e-8?"jsatdecode.demod.timing_psk":
                    psk && period>=4 && period<=64?"jsatdecode.demod.gardner_costas_psk":"jsatdecode.demod.assisted_strobe";
            SignalDemodulatorFactory selected=null;for(var p:factories)if(p.descriptor().id().equals(preferred) && p.descriptor().families().contains(family)){selected=p;break;}
            if(selected==null && preferred.equals("jsatdecode.demod.gardner_costas_psk"))for(var p:factories)if(p.descriptor().id().equals("jsatdecode.demod.gardner_psk") && p.descriptor().families().contains(family)){selected=p;break;}
            if(selected==null)for(var p:factories)if(p.descriptor().families().contains(family)){selected=p;break;}
            if(selected==null)continue;
            var cfg=new Configuration(family,snapshot.sampleRate(),rate,f,0,period/2,1,.5);
            out.add(new Plan(selected.descriptor().id(),cfg,"Exploratory same-window rate and family; peak is only a carrier prior; amplitude and timing are defaults, not lock or validation"));
        }
        // A Gaussian pulse is an explicit competing hypothesis, not a
        // conclusion from frequency percentiles. Keep the four-trial budget.
        for(var plan:List.copyOf(out)) {
            if(out.size()>=4)break;
            if(plan.providerId().equals("jsatdecode.demod.tracking_fsk") && plan.configuration().family()==Family.FSK2) {
                var parameters=new java.util.HashMap<>(plan.parameters());parameters.put("gaussian_bt",.3);
                out.add(new Plan(plan.providerId(),plan.configuration(),"Alternative Gaussian BT=0.3 prior; pulse shape and modulation index are not established",parameters));
                double rate=plan.configuration().symbolRate(),nominal=rate/4,measured=plan.parameters().get("deviation_hz");
                boolean supported=factories.stream().anyMatch(provider->provider.descriptor().id().equals(plan.providerId()) && provider.descriptor().families().contains(Family.GMSK));
                if(out.size()<4 && supported && Math.abs(measured-nominal)<=nominal*.4) {
                    var original=plan.configuration();
                    var gmsk=new Configuration(Family.GMSK,original.sampleRate(),rate,original.carrierOffsetHz(),original.phaseRadians(),original.timingOffsetSamples(),original.amplitude(),original.ookThreshold());
                    out.add(new Plan(plan.providerId(),gmsk,"Exploratory h=0.5 GMSK alternative with BT=0.3; percentile-derived deviation is only compatible evidence",java.util.Map.of("gaussian_bt",.3,"deviation_hz",nominal)));
                }
            }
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
    private static Double value(SignalFeatureFactory.Result result,String id){for(var m:result.measurements())if(m.id().equals(id))return m.value();return null;}
    private static void add(List<Family> a,Family f){if(!a.contains(f))a.add(f);}
}
