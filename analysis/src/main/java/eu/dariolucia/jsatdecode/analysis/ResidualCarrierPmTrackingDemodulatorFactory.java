package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import java.util.List;
import java.util.Map;

/** Assisted residual-carrier PM trial with decision-directed subcarrier phase/frequency tracking. */
public final class ResidualCarrierPmTrackingDemodulatorFactory implements SignalDemodulatorFactory {
    private final ResidualCarrierPmDemodulatorFactory fixed = new ResidualCarrierPmDemodulatorFactory();
    @Override public Descriptor descriptor() {
        return new Descriptor(ResidualCarrierPmDemodulatorFactory.TRACKING_ID,"0.1",SPI_VERSION,List.of(Family.RESIDUAL_CARRIER_PM),
                "Assisted carrier, subcarrier and symbol-rate priors; carrier and decision-directed subcarrier tracking; 180-degree ambiguity; no timing or lock assessment");
    }
    @Override public List<Parameter> parameters(Family family) { return fixed.parameters(family); }
    @Override public Trial create(Configuration configuration) { return fixed.create(configuration); }
    @Override public Trial create(Configuration configuration,Map<String,Double> parameters) {
        return ResidualCarrierPmDemodulatorFactory.create(configuration,parameters,true);
    }
}
