package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/** Discovers trusted scanner providers away from the acquisition and EDT threads. */
final class DiscoveryProviders {
    private DiscoveryProviders() { }

    static Result discover() {
        return collect(ServiceLoader.load(SignalScannerFactory.class).iterator());
    }

    static Result collect(Iterator<SignalScannerFactory> providers) {
        List<Entry> entries = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        int examined = 0;
        while (examined < 64) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("Scanner provider discovery cancelled");
            SignalScannerFactory provider;
            try {
                if (!providers.hasNext()) break;
                provider = providers.next();
                examined++;
            } catch (ServiceConfigurationError | RuntimeException e) {
                problems.add("Provider loading failed: " + e);
                examined++;
                continue;
            }
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("Scanner provider discovery cancelled");
            try {
                var descriptor = provider.descriptor();
                if (descriptor == null) throw new IllegalArgumentException("Missing descriptor");
                if (descriptor.spiVersion() != SignalScannerFactory.SPI_VERSION) {
                    problems.add("Incompatible scanner " + descriptor.id() + ": SPI " + descriptor.spiVersion());
                    continue;
                }
                counts.merge(descriptor.id(), 1, Integer::sum);
                entries.add(new Entry(provider, descriptor));
            } catch (RuntimeException e) { problems.add("Invalid provider: " + e); }
        }
        if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("Scanner provider discovery cancelled");
        if (examined == 64) problems.add("Provider discovery limited to 64 entries");
        counts.forEach((id, count) -> { if (count > 1) problems.add("Duplicate scanner ID: " + id); });
        entries.removeIf(entry -> counts.get(entry.descriptor().id()) > 1);
        entries.sort(Comparator.comparing(entry -> entry.descriptor().id()));
        problems.sort(String::compareTo);
        return new Result(entries, problems);
    }

    record Entry(SignalScannerFactory factory, SignalScannerFactory.Descriptor descriptor) { }
    record Result(List<Entry> providers, List<String> problems) {
        Result { providers = List.copyOf(providers); problems = List.copyOf(problems); }
    }
}
