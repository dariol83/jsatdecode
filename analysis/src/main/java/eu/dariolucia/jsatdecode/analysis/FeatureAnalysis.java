package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/** Coalescing one-slot worker; the ingress worker never waits for feature code. */
final class FeatureAnalysis implements AutoCloseable {
    private final AtomicReference<SignalFeatureFactory.Input> pending = new AtomicReference<>();
    private final AtomicReference<SignalFeatureFactory.Snapshot> latest = new AtomicReference<>();
    private final Thread worker;
    private final Iterable<SignalFeatureFactory> supplied;
    private volatile boolean closed;

    FeatureAnalysis() { this(null); }
    FeatureAnalysis(Iterable<SignalFeatureFactory> supplied) {
        this.supplied = supplied;
        worker = new Thread(this::run, "signal-features");
        worker.setDaemon(true);
        worker.start();
    }
    void offer(SignalFeatureFactory.Input input) { if (!closed) { pending.set(input); LockSupport.unpark(worker); } }
    SignalFeatureFactory.Snapshot latest() { return latest.get(); }
    private void run() {
        var providers = new ArrayList<Entry>();
        var issues = new ArrayList<SignalFeatureFactory.Result>();
        try {
            var factories = new HashMap<String, SignalFeatureFactory>();
            var duplicates = new java.util.HashSet<String>();
            try {
                Iterable<SignalFeatureFactory> services = supplied == null ? ServiceLoader.load(SignalFeatureFactory.class) : supplied;
                int examined = 0;
                for (var factory : services) {
                    if (++examined > 64) { issues.add(issue("discovery", "Provider limit exceeded")); break; }
                    var d = factory.descriptor();
                    if (d.spiVersion() != SignalFeatureFactory.SPI_VERSION) {
                        issues.add(issue(d.id(), "Incompatible feature SPI")); continue;
                    }
                    if (factories.putIfAbsent(d.id(), factory) != null) duplicates.add(d.id());
                }
            } catch (ServiceConfigurationError | RuntimeException e) { issues.add(issue("discovery", e.toString())); }
            for (String id : duplicates.stream().sorted().toList()) { factories.remove(id); issues.add(issue(id, "Duplicate provider ID")); }
            if (factories.isEmpty()) issues.add(issue("discovery", "No compatible feature providers available"));
            factories.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).limit(64).forEach(entry -> {
                try {
                    int stride=entry.getValue().windowStride();
                    if(stride<1 || stride>64)throw new IllegalArgumentException("Feature window stride must be 1–64");
                    providers.add(new Entry(entry.getValue().descriptor(), entry.getValue().create(),stride));
                }
                catch (RuntimeException e) { issues.add(issue(entry.getKey(), e.toString())); }
            });
            long lastId = -1, lastGeneration = -1, lastConfigurationRevision = -1;
            while (!closed) {
                var input = pending.getAndSet(null);
                if (input == null) { LockSupport.parkNanos(100_000_000L); continue; }
                if (lastId != input.channelId() || lastGeneration != input.samples().generation()
                        || lastConfigurationRevision != input.configurationRevision()) {
                    for (var p : providers) {p.resetNeeded = true;p.windowIndex=0;}
                    lastId=input.channelId(); lastGeneration=input.samples().generation(); lastConfigurationRevision=input.configurationRevision();
                }
                long providerBudgetMs=input.providerBudget().milliseconds();
                var results = new ArrayList<>(issues);
                for (var p : providers) {
                    p.ranCurrent=false;
                    if (closed) break;
                    if (p.disabled) { results.add(issue(p.descriptor.id(), p.failure)); continue; }
                    int valid = input.samples().size() - input.samples().transientSamples();
                    if (valid < p.descriptor.minimumSamples() || input.samples().size() > p.descriptor.maximumSamples()) {
                        results.add(new SignalFeatureFactory.Result(p.descriptor.id(), "INSUFFICIENT", "Window outside provider bounds", List.of(), List.of())); continue;
                    }
                    if(p.windowIndex++ % p.stride != 0) {
                        results.add(new SignalFeatureFactory.Result(p.descriptor.id(),p.descriptor.version(),"SKIPPED",
                                "Provider scheduled every "+p.stride+" eligible windows; no earlier evidence reused",List.of(),List.of()));continue;
                    }
                    boolean reset = p.resetNeeded;
                    p.resetNeeded = false;
                    var future = p.executor.submit(() -> {
                        if (reset) p.analyser.reset();
                        return p.analyser.analyse(input);
                    });
                    try {
                        var result = java.util.Objects.requireNonNull(future.get(providerBudgetMs, java.util.concurrent.TimeUnit.MILLISECONDS), "Null feature result");
                        if (!p.descriptor.id().equals(result.providerId())) throw new IllegalStateException("Mismatched provider ID");
                        p.ranCurrent=true;
                        results.add(new SignalFeatureFactory.Result(result.providerId(), p.descriptor.version(), result.status(),
                                result.explanation(), result.measurements(), result.hypotheses()));
                    } catch (InterruptedException e) {
                        future.cancel(true); Thread.currentThread().interrupt(); break;
                    } catch (java.util.concurrent.TimeoutException e) {
                        future.cancel(true); p.disabled=true; p.failure="Provider exceeded " + providerBudgetMs + " ms budget";
                        p.executor.shutdownNow(); results.add(issue(p.descriptor.id(), p.failure));
                    } catch (java.util.concurrent.ExecutionException | RuntimeException e) {
                        p.disabled=true; p.failure=e.toString(); results.add(issue(p.descriptor.id(), p.failure));
                    }
                }
                // One acyclic fusion pass over the same immutable primary observations.
                var primary = List.copyOf(results);
                for (var p : providers) {
                    if (closed || p.disabled || !p.ranCurrent || !(p.analyser instanceof SignalFeatureFactory.FusionAnalyser fusion)) continue;
                    var future = p.executor.submit(() -> fusion.combine(primary));
                    try {
                        var result = future.get(providerBudgetMs, java.util.concurrent.TimeUnit.MILLISECONDS);
                        if (result != null) {
                            if (!p.descriptor.id().equals(result.providerId())) throw new IllegalStateException("Mismatched provider ID");
                            results.add(new SignalFeatureFactory.Result(result.providerId(), p.descriptor.version(), result.status(),
                                    result.explanation(), result.measurements(), result.hypotheses()));
                        }
                    } catch (InterruptedException e) { future.cancel(true); Thread.currentThread().interrupt(); break; }
                    catch (java.util.concurrent.TimeoutException e) {
                        future.cancel(true); p.disabled=true; p.failure="Fusion exceeded " + providerBudgetMs + " ms budget";
                        p.executor.shutdownNow(); results.add(issue(p.descriptor.id(), p.failure));
                    } catch (java.util.concurrent.ExecutionException | RuntimeException e) {
                        p.disabled=true; p.failure=e.toString(); results.add(issue(p.descriptor.id(), p.failure));
                    }
                }
                if (results.size() > 64) results.subList(64, results.size()).clear();
                if (!closed) latest.set(new SignalFeatureFactory.Snapshot(input.channelId(), input.samples().generation(),
                        input.samples().firstInputIndex(), input.samples().timestampNanos(), input.samples().sampleRate(), input.samples().size(), input.samples().transientSamples(), input.samples().delayInputSamples(),
                        input.rateSearch(), input.configurationRevision(), input.providerBudget(), results));
            }
        } finally {
            boolean interrupted = Thread.interrupted();
            for (var p : providers) {
                try {
                    if (!p.executor.isShutdown()) {
                        var future = p.executor.submit(p.analyser::close);
                        try { future.get(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
                        catch (java.util.concurrent.TimeoutException e) { future.cancel(true); }
                    }
                } catch (InterruptedException e) { interrupted = true; }
                catch (java.util.concurrent.ExecutionException | RuntimeException e) {
                    System.getLogger(FeatureAnalysis.class.getName()).log(System.Logger.Level.WARNING, "Feature provider close failed", e);
                } finally { p.executor.shutdownNow(); }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
    private static SignalFeatureFactory.Result issue(String id,String text) { return new SignalFeatureFactory.Result(id,"UNAVAILABLE",text,List.of(),List.of()); }
    @Override public void close() {
        closed=true; pending.set(null); worker.interrupt();
        try { worker.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    private static final class Entry {
        final SignalFeatureFactory.Descriptor descriptor; final SignalFeatureFactory.Analyser analyser;
        final java.util.concurrent.ExecutorService executor;
        final int stride; long windowIndex;
        boolean disabled, resetNeeded, ranCurrent; String failure;
        Entry(SignalFeatureFactory.Descriptor descriptor, SignalFeatureFactory.Analyser analyser,int stride) {
            this.descriptor=descriptor; this.analyser=java.util.Objects.requireNonNull(analyser);
            this.stride=stride;
            this.executor=java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "signal-feature-" + descriptor.id()); t.setDaemon(true); return t;
            });
        }
    }
}
