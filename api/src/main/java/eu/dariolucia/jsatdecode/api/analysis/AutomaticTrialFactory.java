package eu.dariolucia.jsatdecode.api.analysis;

import java.util.List;

/** Optional provider of bounded automatic and assisted exploratory demodulation sessions. */
public interface AutomaticTrialFactory {
    /** A bounded block of actual tentative provider output and its input configuration. */
    record Observation(long trialId, SignalDemodulatorFactory.Configuration configuration, SignalDemodulatorFactory.Output output) {
        public Observation {
            if(trialId<1 || configuration==null || output==null || configuration.family()!=output.family())
                throw new IllegalArgumentException("Invalid automatic trial observation");
        }
    }
    Session create(long channelId, List<SignalDemodulatorFactory> demodulators);
    /** Optional user-directed live trial; old implementations may leave it unsupported. */
    default Session createAssisted(long channelId, SignalDemodulatorFactory provider,
                                   SignalDemodulatorFactory.Configuration configuration, java.util.Map<String,Double> parameters) {
        throw new UnsupportedOperationException("Assisted live trials are unavailable");
    }
    interface Session extends AutoCloseable {
        void update(SignalFeatureFactory.Snapshot evidence);
        /** Whether feeding channel data requires a matching feature snapshot. */
        default boolean requiresEvidence() { return true; }
        /** User-directed configuration and provider-specific values, for provenance and export. */
        default boolean assisted() { return false; }
        default java.util.Map<String,Double> providerParameters() { return java.util.Map.of(); }
        boolean offer(SignalScannerFactory.ChannelData data);
        /** A human-readable tentative outcome; never implies frame or protocol lock. */
        String poll();
        String status();
        /** Latest actual symbol block, or null; no lock is implied. */
        default Observation latestObservation() { return null; }
        @Override void close();
    }
}
