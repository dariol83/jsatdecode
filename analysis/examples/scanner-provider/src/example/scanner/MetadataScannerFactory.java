package example.scanner;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** Registration and lifecycle example: it observes metadata and detects no signals. */
public final class MetadataScannerFactory implements SignalScannerFactory {
    /** Public constructor for Java service discovery. */
    public MetadataScannerFactory() { }

    @Override public Descriptor descriptor() {
        return new Descriptor("example.metadata", "Metadata example (no detection)", "1", SPI_VERSION);
    }

    @Override public Session open(double sampleRate) {
        if (!Double.isFinite(sampleRate) || sampleRate <= 0) throw new IllegalArgumentException("Invalid sample rate");
        return new MetadataSession();
    }

    private static final class MetadataSession implements Session {
        private final AtomicReference<Mode> mode = new AtomicReference<>(new Mode(true, false, 0));
        private final AtomicReference<Observation> latest = new AtomicReference<>();
        private final AtomicLong rejected = new AtomicLong();

        @Override public boolean offer(ComplexSampleBlock block) {
            return accept(block.sampleIndex(), block.timestampNanos());
        }
        @Override public boolean offer(LeasedSampleBlock block) {
            return accept(block.sampleIndex(), block.timestampNanos());
        }
        private boolean accept(long index, long time) {
            Mode current = mode.get();
            if (current.closed() || !current.scanning()) { rejected.incrementAndGet(); return false; }
            // This example has no spectral result. An unreliable reference makes
            // the absence of candidates an unavailable observation, not a finding.
            latest.set(new Observation(current.revision(), new Snapshot(index, time, 0, false, 1, 0, List.of())));
            return true;
        }
        @Override public Snapshot latest() {
            Mode current = mode.get();
            Observation observation = latest.get();
            return current.scanning() && !current.closed() && observation != null
                    && observation.revision() == current.revision() ? observation.snapshot() : null;
        }
        @Override public long droppedBlocks() { return rejected.get(); }
        @Override public Throwable failure() { return null; }
        @Override public void setScanning(boolean enabled) {
            mode.updateAndGet(current -> {
                if (current.closed()) throw new IllegalStateException("Session closed");
                return new Mode(enabled, false, Math.incrementExact(current.revision()));
            });
        }
        @Override public void close() {
            mode.updateAndGet(current -> current.closed() ? current
                    : new Mode(false, true, Math.incrementExact(current.revision())));
        }
        private record Mode(boolean scanning, boolean closed, long revision) { }
        private record Observation(long revision, Snapshot snapshot) { }
    }
}
