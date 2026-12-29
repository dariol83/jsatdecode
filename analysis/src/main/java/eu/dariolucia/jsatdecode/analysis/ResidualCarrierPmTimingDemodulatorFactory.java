package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import java.util.List;
import java.util.Map;

/** Residual-carrier PM trial with assisted priors and subcarrier/symbol timing tracking. */
public final class ResidualCarrierPmTimingDemodulatorFactory implements SignalDemodulatorFactory {
    private final ResidualCarrierPmDemodulatorFactory fixed = new ResidualCarrierPmDemodulatorFactory();
    @Override public Descriptor descriptor() {
        return new Descriptor(ResidualCarrierPmDemodulatorFactory.TIMING_ID,"0.1",SPI_VERSION,List.of(Family.RESIDUAL_CARRIER_PM),
                "Assisted carrier, subcarrier and nominal symbol rate; carrier, subcarrier and fractional timing tracking; phase ambiguity; no lock assessment");
    }
    @Override public List<Parameter> parameters(Family family) { return fixed.parameters(family); }
    @Override public Trial create(Configuration configuration) { return fixed.create(configuration); }
    @Override public Trial create(Configuration configuration,Map<String,Double> parameters) {
        return ResidualCarrierPmDemodulatorFactory.create(configuration,parameters,true,true);
    }
}
