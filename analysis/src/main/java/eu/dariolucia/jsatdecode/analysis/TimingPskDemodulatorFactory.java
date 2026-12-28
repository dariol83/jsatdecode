package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import java.util.List;
/** Experimental integer-grid timing and carrier acquisition for direct PSK. */
public final class TimingPskDemodulatorFactory implements SignalDemodulatorFactory {
    @Override public Descriptor descriptor(){return new Descriptor("jsatdecode.demod.timing_psk","0.1",SPI_VERSION,List.of(Family.BPSK,Family.QPSK),"Rectangular-symbol timing grid, integer 2–64 samples/symbol; no tracking; phase ambiguity");}
    @Override public Trial create(Configuration c){return new CoarsePskDemodulatorFactory(true).create(c);}
}
