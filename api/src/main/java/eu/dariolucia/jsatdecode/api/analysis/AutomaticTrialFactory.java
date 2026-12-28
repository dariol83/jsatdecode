package eu.dariolucia.jsatdecode.api.analysis;

import java.util.List;

/** Optional provider of bounded automatic exploratory demodulation sessions. */
public interface AutomaticTrialFactory {
    /** A bounded block of actual tentative provider output and the proposed input parameters. */
    record Observation(long trialId, SignalDemodulatorFactory.Configuration configuration, SignalDemodulatorFactory.Output output) {
        public Observation {
            if(trialId<1 || configuration==null || output==null || configuration.family()!=output.family())
                throw new IllegalArgumentException("Invalid automatic trial observation");
        }
    }
    Session create(long channelId, List<SignalDemodulatorFactory> demodulators);
    interface Session extends AutoCloseable {
        void update(SignalFeatureFactory.Snapshot evidence);
        boolean offer(SignalScannerFactory.ChannelData data);
        /** A human-readable tentative outcome; never implies frame or protocol lock. */
        String poll();
        String status();
        /** Latest actual symbol block, or null; no lock is implied. */
        default Observation latestObservation() { return null; }
        @Override void close();
    }
}
