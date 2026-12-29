package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Management-thread controller for bounded, exploratory automatic channel trials.
 * Call update, offer, poll and close serially, never from an acquisition callback. */
public final class AutomaticDemodulationTrials implements AutoCloseable {
    public record Trial(long id, DemodulationTrialPlanner.Plan plan) { }
    public record ConstructionFailure(DemodulationTrialPlanner.Plan plan, String reason) { }
    private final long channelId;
    private final List<SignalDemodulatorFactory> providers;
    private final Map<String, SignalDemodulatorFactory> byId = new LinkedHashMap<>();
    private final Map<DemodulationTrialPlanner.Plan, Integer> attempts = new HashMap<>();
    private final Map<Long, Trial> active = new LinkedHashMap<>();
    private static final class Quality { long count; double energy; DecisionAxisQuality axes=new DecisionAxisQuality(); Double dispersion; }
    private final Map<Long, Quality> quality = new HashMap<>();
    private final DemodulationTrialRunner runner;
    private long generation = -1, lastSnapshot = -1, revision = -1;
    private double sampleRate;
    private boolean closed;
    private List<ConstructionFailure> constructionFailures = List.of();

    public AutomaticDemodulationTrials(long channelId, Iterable<SignalDemodulatorFactory> providers, long deadlineMillis) {
        if (channelId < 1) throw new IllegalArgumentException("Invalid channel identity");
        this.channelId = channelId;
        var list = new ArrayList<SignalDemodulatorFactory>();
        for (var provider : providers) {
            if (list.size() == 64) break;
            var descriptor = Objects.requireNonNull(provider).descriptor();
            if (descriptor.spiVersion() != SignalDemodulatorFactory.SPI_VERSION) continue;
            if (byId.putIfAbsent(descriptor.id(), provider) != null) throw new IllegalArgumentException("Duplicate provider ID: " + descriptor.id());
            list.add(provider);
        }
        this.providers = List.copyOf(list);
        this.runner = new DemodulationTrialRunner(deadlineMillis);
    }

    /** Consume fresh same-channel evidence and start at most four trials. A failed
     * configuration is attempted at most twice per generation, on distinct snapshots.
     * Missing or inconclusive evidence never rejects an already running trial. */
    public void update(SignalFeatureFactory.Snapshot snapshot) {
        ensureOpen(); Objects.requireNonNull(snapshot);
        if (snapshot.channelId() != channelId) throw new IllegalArgumentException("Wrong channel");
        if (snapshot.generation() < generation || snapshot.generation() == generation && snapshot.firstInputIndex() <= lastSnapshot)
            throw new IllegalArgumentException("Stale or repeated feature snapshot");
        if (snapshot.generation() != generation || snapshot.configurationRevision() != revision || snapshot.sampleRate() != sampleRate) {
            for (long id : List.copyOf(active.keySet())) runner.cancel(id);
            active.clear(); quality.clear(); runner.invalidate(); attempts.clear(); generation = snapshot.generation(); revision = snapshot.configurationRevision(); sampleRate = snapshot.sampleRate();
        }
        lastSnapshot = snapshot.firstInputIndex();
        for (long id : List.copyOf(active.keySet())) if (!runner.isActive(id)) { active.remove(id); quality.remove(id); runner.cancel(id); }
        var failures = new ArrayList<ConstructionFailure>();
        for (var plan : DemodulationTrialPlanner.plan(snapshot, providers)) {
            if (active.size() == 4) break;
            if (active.values().stream().anyMatch(t -> t.plan().equals(plan))) continue;
            if (!attempts.containsKey(plan) && attempts.size() >= 64) continue;
            int count = attempts.getOrDefault(plan, 0);
            if (count >= 2) continue;
            attempts.put(plan, count + 1);
            try {
                long id = plan.parameters().isEmpty()?runner.add(byId.get(plan.providerId()),plan.configuration()):
                        runner.add(byId.get(plan.providerId()),plan.configuration(),plan.parameters());
                active.put(id, new Trial(id, plan));
                quality.put(id, new Quality());
            } catch (RuntimeException ex) {
                // A failed construction is not evidence against the signal. Retry only on fresh evidence.
                failures.add(new ConstructionFailure(plan, ex.toString()));
                break;
            }
        }
        constructionFailures = List.copyOf(failures);
    }

    /** Offer the actual ordered, non-overlapping stream; source indices must reflect drops. */
    public boolean offer(ChannelData data) {
        ensureOpen(); Objects.requireNonNull(data);
        if (data.generation() != generation || data.sampleRate() != sampleRate)
            throw new IllegalArgumentException("Input does not match the current feature epoch");
        return runner.offer(data);
    }
    /** Poll one result. Failed trials are removed; a later snapshot may retry them. */
    public DemodulationTrialRunner.Event poll() {
        ensureOpen();
        var event = runner.poll();
        if (event != null && event.failure() == null && event.output() != null) {
            var q = quality.get(event.trialId());
            if (q != null) {
                if (event.output().reset()) { q.count = 0; q.energy = 0; q.axes=new DecisionAxisQuality(); q.dispersion=null; }
                for (var symbol : event.output().symbols()) {
                    q.energy += symbol.i()*symbol.i() + symbol.q()*symbol.q();
                    q.count++; q.axes.add(event.output().family(),symbol);
                }
                if (q.count >= 4096 && q.energy / q.count < 1e-12) {
                    active.remove(event.trialId()); quality.remove(event.trialId()); runner.cancel(event.trialId());
                    return new DemodulationTrialRunner.Event(event.trialId(), event.generation(), event.firstInputIndex(), event.output(),
                            "Pruned after 4096 symbols with negligible normalised energy; inconclusive, possible fade");
                }
                if (q.count >= 4096) { q.dispersion=q.axes.dispersion(); q.count = 0; q.energy = 0; q.axes=new DecisionAxisQuality(); }
            }
        }
        if (event != null && (event.failure() != null || event.output() != null && (event.output().status().equals("UNSUPPORTED") || event.output().status().equals("INVALID")))) {
            active.remove(event.trialId()); quality.remove(event.trialId()); runner.cancel(event.trialId());
        }
        return event;
    }
    public List<ConstructionFailure> constructionFailures() { ensureOpen(); return constructionFailures; }
    public List<Trial> trials() { ensureOpen(); return List.copyOf(active.values()); }
    /** Most recent decision-axis dispersion per eligible trial, based on at least 4096 symbols.
     * This is a relative constellation fit, not a lock or signal-identification decision. */
    public Map<Long,Double> decisionAxisDispersion() {
        ensureOpen();var result=new LinkedHashMap<Long,Double>();
        for(var entry:quality.entrySet())if(entry.getValue().dispersion!=null)result.put(entry.getKey(),entry.getValue().dispersion);
        return Map.copyOf(result);
    }
    public long droppedInputBlocks() { return runner.droppedInputBlocks(); }
    public long droppedResults() { return runner.droppedResults(); }
    private void ensureOpen() { if (closed) throw new IllegalStateException("Controller closed"); }
    @Override public void close() { if (!closed) { closed = true; active.clear(); quality.clear(); runner.close(); } }
}
