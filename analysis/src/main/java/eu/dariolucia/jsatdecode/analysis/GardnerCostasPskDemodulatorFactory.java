package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import java.util.List;

/** Experimental simultaneous Gardner timing and decision-directed carrier tracking. */
public final class GardnerCostasPskDemodulatorFactory implements SignalDemodulatorFactory {
    @Override public Descriptor descriptor() {
        return new Descriptor("jsatdecode.demod.gardner_costas_psk", "0.1", SPI_VERSION,
                List.of(Family.BPSK, Family.QPSK, Family.OQPSK),
                "Assisted initial carrier/rate, Gardner timing and decision-directed carrier tracking; OQPSK uses half-symbol Q alignment; phase ambiguity; no lock assessment or matched filter");
    }
    @Override public Trial create(Configuration configuration) {
        return GardnerPskDemodulatorFactory.create(configuration, true);
    }
}
