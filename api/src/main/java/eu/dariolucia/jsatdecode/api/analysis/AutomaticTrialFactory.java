package eu.dariolucia.jsatdecode.api.analysis;

import java.util.List;

/** Optional provider of bounded automatic exploratory demodulation sessions. */
public interface AutomaticTrialFactory {
    Session create(long channelId, List<SignalDemodulatorFactory> demodulators);
    interface Session extends AutoCloseable {
        void update(SignalFeatureFactory.Snapshot evidence);
        boolean offer(SignalScannerFactory.ChannelData data);
        /** A human-readable tentative outcome; never implies frame or protocol lock. */
        String poll();
        String status();
        @Override void close();
    }
}
