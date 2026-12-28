package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import java.util.List;
/** Experimental decision-directed carrier tracking with assisted symbol timing. */
public final class TrackingPskDemodulatorFactory implements SignalDemodulatorFactory {
 @Override public Descriptor descriptor(){return new Descriptor("jsatdecode.demod.tracking_psk","0.1",SPI_VERSION,List.of(Family.BPSK,Family.QPSK),"Fixed-gain decision-directed carrier loop; assisted timing; no lock assessment");}
 @Override public Trial create(Configuration c){return AssistedDemodulatorFactory.tracking(c);}
}
