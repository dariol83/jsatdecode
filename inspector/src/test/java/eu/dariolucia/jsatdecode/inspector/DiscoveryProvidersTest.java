package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks deterministic provider registration, incompatibility and duplicate IDs. */
class DiscoveryProvidersTest {
    private static SignalScannerFactory provider(String id, int version) {
        return new SignalScannerFactory() {
            @Override public Descriptor descriptor() { return new Descriptor(id, id, "1", version); }
            @Override public Session open(double rate) { throw new UnsupportedOperationException("Not used in discovery"); }
        };
    }

    @Test void rejectsDuplicatesAndIncompatibleProviders() {
        var result = DiscoveryProviders.collect(List.of(provider("b", 1), provider("a", 1),
                provider("b", 1), provider("future", 2)).iterator());
        assertEquals(List.of("a"), result.providers().stream().map(e -> e.descriptor().id()).toList());
        assertEquals(2, result.problems().size());
        assertTrue(result.problems().stream().anyMatch(s -> s.contains("Duplicate scanner ID: b")));
        assertTrue(result.problems().stream().anyMatch(s -> s.contains("Incompatible scanner future")));
        assertTrue(DiscoveryProviders.collect(List.<SignalScannerFactory>of().iterator()).providers().isEmpty());
    }

    @Test void packagedProviderIsDiscoverable() {
        var result = DiscoveryProviders.discover();
        assertTrue(result.problems().isEmpty(), result.problems().toString());
        assertTrue(result.providers().stream().anyMatch(e -> e.descriptor().id().equals("jsatdecode.local-median")));
    }

    @Test void aBrokenProviderDoesNotHideTheNextValidProvider() {
        var iterator = new java.util.Iterator<SignalScannerFactory>() {
            int position;
            @Override public boolean hasNext() { return position < 2; }
            @Override public SignalScannerFactory next() {
                if (position++ == 0) throw new java.util.ServiceConfigurationError("broken provider");
                return provider("valid", 1);
            }
        };
        var result = DiscoveryProviders.collect(iterator);
        assertEquals(List.of("valid"), result.providers().stream().map(entry -> entry.descriptor().id()).toList());
        assertTrue(result.problems().stream().anyMatch(problem -> problem.contains("broken provider")));
    }

    @Test void repeatedlyBrokenIteratorRemainsBounded() {
        var iterator = new java.util.Iterator<SignalScannerFactory>() {
            @Override public boolean hasNext() { return true; }
            @Override public SignalScannerFactory next() { throw new java.util.ServiceConfigurationError("persistent failure"); }
        };
        var result = assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> DiscoveryProviders.collect(iterator));
        assertTrue(result.providers().isEmpty());
        assertEquals(65, result.problems().size());
        assertTrue(result.problems().stream().anyMatch(problem -> problem.contains("limited to 64")));
    }

    @Test void cancellationDoesNotReturnPartialDiscoveryOrClearInterrupt() {
        var iterator = new java.util.Iterator<SignalScannerFactory>() {
            int position;
            @Override public boolean hasNext() { return position < 2; }
            @Override public SignalScannerFactory next() {
                if (position++ == 0) return provider("valid", 1);
                Thread.currentThread().interrupt();
                return provider("cancelled", 1);
            }
        };
        try {
            assertThrows(java.util.concurrent.CancellationException.class, () -> DiscoveryProviders.collect(iterator));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
