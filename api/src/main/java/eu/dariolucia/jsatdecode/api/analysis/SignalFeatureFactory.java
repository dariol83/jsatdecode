package eu.dariolucia.jsatdecode.api.analysis;

import java.util.List;
import java.util.Objects;

/**
 * Trusted, UI-independent factory for bounded channel-IQ feature analysers.
 * Implementations are discovered using ServiceLoader on the classpath or module
 * path. A factory ID is stable and unique; incompatible or duplicate factories
 * are not used. Instances are owned and called serially by one analysis worker.
 */
public interface SignalFeatureFactory {
    /** Supported feature SPI version. */
    int SPI_VERSION = 1;
    /** Provider identity, requirements and limitations. */
    Descriptor descriptor();
    /** Creates an independently owned analyser instance. */
    Analyser create();
    /** Process every Nth eligible window, starting with the first after reset.
     * The standard engine accepts values from 1 to 64 and reports skipped
     * windows explicitly instead of attributing older evidence to them. */
    default int windowStride() { return 1; }

    /** Immutable identity and bounded input requirements. */
    record Descriptor(String id, String name, String version, int spiVersion,
                      int minimumSamples, int maximumSamples, String limitations) {
        /** Validates identity and input bounds. */
        public Descriptor {
            Objects.requireNonNull(id); Objects.requireNonNull(name); Objects.requireNonNull(version); Objects.requireNonNull(limitations);
            if (id.isBlank() || name.isBlank() || version.isBlank() || spiVersion < 1
                    || minimumSamples < 1 || maximumSamples < minimumSamples || maximumSamples > 65536)
                throw new IllegalArgumentException("Invalid feature descriptor");
        }
    }

    /** Search interval in Hz. A zero maximum selects the available physical
     * upper bound; zero minimum starts at the estimator's first usable bin. */
    record RateSearch(double minimumHz, double maximumHz) {
        /** Rejects non-finite, negative or reversed limits. */
        public RateSearch {
            if (!Double.isFinite(minimumHz) || !Double.isFinite(maximumHz) || minimumHz < 0 || maximumHz < 0
                    || maximumHz != 0 && maximumHz <= minimumHz)
                throw new IllegalArgumentException("Invalid rate-search limits");
        }
        /** Full physically available interval. */
        public static RateSearch automatic() { return new RateSearch(0, 0); }
    }

    /** Maximum time allowed for one provider call; timeout disables that provider for the session. */
    record ProviderBudget(long milliseconds) {
        /** Bounds the deadline to prevent unbounded per-provider waits. */
        public ProviderBudget { if(milliseconds<50 || milliseconds>5000)throw new IllegalArgumentException("Provider budget must be 50–5000 ms"); }
        /** Default per-call deadline. */ public static ProviderBudget defaults() { return new ProviderBudget(750); }
    }

    /** One bounded immutable channel window, filter metadata and search settings. */
    record Input(long channelId, SignalScannerFactory.ChannelRequest channel,
                 SignalScannerFactory.ChannelData samples, RateSearch rateSearch, long configurationRevision, ProviderBudget providerBudget) {
        /** Validates channel identity, metadata and configuration revision. */
        public Input {
            if (channelId < 1 || configurationRevision < 0) throw new IllegalArgumentException("Invalid channel ID or configuration revision");
            Objects.requireNonNull(channel); Objects.requireNonNull(samples); Objects.requireNonNull(rateSearch); Objects.requireNonNull(providerBudget);
        }
        /** Compatibility constructor using the default provider budget. */
        public Input(long channelId, SignalScannerFactory.ChannelRequest channel, SignalScannerFactory.ChannelData samples, RateSearch rateSearch, long configurationRevision) {
            this(channelId,channel,samples,rateSearch,configurationRevision,ProviderBudget.defaults());
        }
        /** Compatibility constructor using automatic search limits. */
        public Input(long channelId, SignalScannerFactory.ChannelRequest channel, SignalScannerFactory.ChannelData samples) {
            this(channelId, channel, samples, RateSearch.automatic(), 0);
        }
    }

    /** A numerical observation; uncertainty is a resolution or bound, not confidence. */
    record Measurement(String id, double value, String unit, Double uncertainty, String method) {
        /** Rejects non-finite quantities. */
        public Measurement {
            Objects.requireNonNull(id); Objects.requireNonNull(unit); Objects.requireNonNull(method);
            if (id.isBlank() || !Double.isFinite(value) || uncertainty != null && (!Double.isFinite(uncertainty) || uncertainty < 0))
                throw new IllegalArgumentException("Invalid feature measurement");
        }
    }

    /** A non-validated, ordinal interpretation supported by measured features. */
    record Hypothesis(String family, String status, String explanation) {
        /** Validates the descriptive hypothesis. */
        public Hypothesis { Objects.requireNonNull(family); Objects.requireNonNull(status); Objects.requireNonNull(explanation); }
    }

    /** Immutable provider outcome. Unsupported and insufficient are not negative evidence. */
    record Result(String providerId, String providerVersion, String status, String explanation,
                  List<Measurement> measurements, List<Hypothesis> hypotheses) {
        /** Defensively copies bounded result lists. */
        public Result {
            Objects.requireNonNull(providerId); Objects.requireNonNull(providerVersion); Objects.requireNonNull(status); Objects.requireNonNull(explanation);
            measurements = List.copyOf(measurements); hypotheses = List.copyOf(hypotheses);
            if (measurements.size() > 192 || hypotheses.size() > 32) throw new IllegalArgumentException("Feature result too large");
        }
        /** Creates a result whose version will be supplied by the owning engine. */
        public Result(String providerId, String status, String explanation, List<Measurement> measurements, List<Hypothesis> hypotheses) {
            this(providerId, "unknown", status, explanation, measurements, hypotheses);
        }
    }

    /** Feature worker. Calls are serialized; input is never retained or modified. */
    interface Analyser extends AutoCloseable {
        /** Analyses one already acquired bounded window without waiting on hardware. */
        Result analyse(Input input);
        /** Clears incremental state at a channel discontinuity. */
        default void reset() { }
        /** Releases provider resources. */
        @Override default void close() { }
    }

    /** Optional second-stage provider. Receives only bounded immutable results
     * from the same observation, after individual providers have run. It must
     * distinguish unavailable inputs from refuting evidence and must not invoke
     * other providers. The engine executes it under the same time budget. */
    interface FusionAnalyser extends Analyser {
        /** Combines observations from this window, or returns null when not applicable. */
        Result combine(List<Result> evidence);
    }

    /** Snapshot provenance and immutable per-provider observations. */
    record Snapshot(long channelId, long generation, long firstInputIndex, long timestampNanos,
                    double sampleRate, int sampleCount, int transientSamples, int delayInputSamples,
                    RateSearch rateSearch, long configurationRevision, ProviderBudget providerBudget, List<Result> results) {
        /** Validates the window identity and copies the result list. */
        public Snapshot {
            if (channelId < 1 || generation < 0 || firstInputIndex < 0 || !Double.isFinite(sampleRate) || sampleRate <= 0 || sampleCount < 1 || sampleCount > 65536
                    || transientSamples < 0 || transientSamples > sampleCount || delayInputSamples < 0 || configurationRevision < 0)
                throw new IllegalArgumentException("Invalid feature snapshot");
            Objects.requireNonNull(rateSearch); Objects.requireNonNull(providerBudget);
            results = List.copyOf(results);
            if (results.size() > 64) throw new IllegalArgumentException("Too many feature results");
        }
        /** Compatibility constructor using the default provider budget. */
        public Snapshot(long channelId,long generation,long firstInputIndex,long timestampNanos,double sampleRate,int sampleCount,int transientSamples,int delayInputSamples,
                        RateSearch rateSearch,long configurationRevision,List<Result> results) {
            this(channelId,generation,firstInputIndex,timestampNanos,sampleRate,sampleCount,transientSamples,delayInputSamples,rateSearch,configurationRevision,ProviderBudget.defaults(),results);
        }
        /** Compatibility constructor using automatic search limits. */
        public Snapshot(long channelId, long generation, long firstInputIndex, long timestampNanos,
                        double sampleRate, int sampleCount, int transientSamples, int delayInputSamples, List<Result> results) {
            this(channelId, generation, firstInputIndex, timestampNanos, sampleRate, sampleCount, transientSamples,
                    delayInputSamples, RateSearch.automatic(), 0, results);
        }
    }
}
