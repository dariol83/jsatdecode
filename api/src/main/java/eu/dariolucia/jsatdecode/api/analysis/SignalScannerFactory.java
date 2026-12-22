package eu.dariolucia.jsatdecode.api.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.util.List;
import java.util.Objects;

/**
 * Optional, trusted service-provider contract for streaming spectral discovery.
 * Version 1 accepts effective-rate IQ and reports relative frequency offsets;
 * discovery is evidence of spectral energy, not transmitter identification.
 */
public interface SignalScannerFactory {
    /** Supported version of this contract. */
    int SPI_VERSION = 1;

    /** Returns stable provider identity and compatibility information. */
    Descriptor descriptor();

    /**
     * Starts a separately owned scanner. No source or UI is created.
     * @param sampleRate effective complex sample rate, in samples/s
     * @return session owned by the caller
     * @throws IllegalArgumentException if the rate is unsupported
     */
    Session open(double sampleRate);

    /**
     * Starts a scanner with explicitly chosen parameters. Providers that do not
     * support these settings reject them rather than silently ignoring them.
     * @param sampleRate effective complex sample rate, in samples/s
     * @param settings bounded scanner parameters
     * @return session owned by the caller
     */
    default Session open(double sampleRate, ScannerSettings settings) {
        throw new UnsupportedOperationException("Configurable scanner settings unavailable");
    }

    /** Bounded scanner settings, independent of the display FFT. */
    record ScannerSettings(int fftSize, int hopSamples, double thresholdDb, int minBins,
                           int persistence, int maxMisses, int maxCandidates, List<FrequencyMask> masks,
                           Double inputLevelThreshold) {
        /** Validates FFT/work bounds, relative threshold and tracking limits. */
        public ScannerSettings {
            masks = List.copyOf(masks);
            if (fftSize < 4096 || fftSize > 131072 || Integer.bitCount(fftSize) != 1
                    || hopSamples < 4096 || hopSamples > 100_000_000
                    || !Double.isFinite(thresholdDb) || thresholdDb < 0.1 || thresholdDb > 100
                    || minBins < 1 || minBins > 1024 || persistence < 1 || persistence > 100
                    || maxMisses < 0 || maxMisses > 100 || maxCandidates < 1 || maxCandidates > 256 || masks.size() > 16
                    || inputLevelThreshold != null && (!Double.isFinite(inputLevelThreshold)
                    || inputLevelThreshold < 1e-9 || inputLevelThreshold > 1e9))
                throw new IllegalArgumentException("Invalid scanner settings");
        }

        /** Creates settings without an input-level warning threshold. */
        public ScannerSettings(int fftSize, int hopSamples, double thresholdDb, int minBins,
                               int persistence, int maxMisses, int maxCandidates, List<FrequencyMask> masks) {
            this(fftSize, hopSamples, thresholdDb, minBins, persistence, maxMisses, maxCandidates, masks, null);
        }

        /** Creates settings without suspect-frequency masks. */
        public ScannerSettings(int fftSize, int hopSamples, double thresholdDb, int minBins,
                               int persistence, int maxMisses, int maxCandidates) {
            this(fftSize, hopSamples, thresholdDb, minBins, persistence, maxMisses, maxCandidates, List.of());
        }

        /** Returns the standard provider's initial settings for a given input rate. */
        public static ScannerSettings defaults(double sampleRate) {
            if (!Double.isFinite(sampleRate) || sampleRate <= 0 || sampleRate > 400_000_000)
                throw new IllegalArgumentException("Invalid effective sample rate");
            return new ScannerSettings(4096, (int) Math.max(4096, Math.round(sampleRate / 4)), 25, 1, 2, 4, 64);
        }
    }

    /** User-configured component-level observation, not proof of ADC clipping. */
    record InputLevel(double threshold, int samplesAtOrAbove, int samplesExamined) {
        /** Validates threshold and observed sample counts. */
        public InputLevel {
            if (!Double.isFinite(threshold) || threshold <= 0 || samplesExamined < 1
                    || samplesAtOrAbove < 0 || samplesAtOrAbove > samplesExamined)
                throw new IllegalArgumentException("Invalid input level observation");
        }
    }

    /** User-marked suspect interval, relative to the effective input centre in Hz. */
    record FrequencyMask(double lowerHz, double upperHz, String label) {
        /** Validates finite ordered endpoints and a short display label. */
        public FrequencyMask {
            Objects.requireNonNull(label);
            label = label.strip();
            if (!Double.isFinite(lowerHz) || !Double.isFinite(upperHz) || lowerHz >= upperHz
                    || label.isEmpty() || label.length() > 32 || label.indexOf('\n') >= 0 || label.indexOf('\r') >= 0)
                throw new IllegalArgumentException("Invalid suspect-frequency mask");
        }
    }

    /** Immutable provider identity. IDs must be globally unique. */
    record Descriptor(String id, String name, String version, int spiVersion) {
        /** Rejects empty identifiers and unsupported version numbers. */
        public Descriptor {
            Objects.requireNonNull(id); Objects.requireNonNull(name); Objects.requireNonNull(version);
            if (id.isBlank() || name.isBlank() || version.isBlank() || spiVersion < 1)
                throw new IllegalArgumentException("Invalid scanner descriptor");
        }
    }

    /**
     * One session is owned and closed by its caller. Offers do not wait for
     * analysis; accepted borrowed input must be copied into bounded
     * analysis-owned storage before returning, without retaining source-pool
     * claims. The acquisition callback owns its original claim. Lifecycle
     * changes belong to a management thread, not the producer or Swing EDT.
     */
    interface Session extends AutoCloseable {
        /** Offers independently owned immutable samples; false is an analysis-only drop. */
        boolean offer(ComplexSampleBlock block);
        /** Copies a borrowed lease; false is an analysis-only drop. */
        boolean offer(LeasedSampleBlock block);
        /**
         * Offers a callback-scoped view of the same borrowed block. Neither the
         * view nor the source lease may be retained after this call. The default
         * delegates to the original lease overload for compatible providers.
         */
        default boolean offerBorrowed(IqSampleView view, LeasedSampleBlock block) {
            Objects.requireNonNull(view);
            return offer(Objects.requireNonNull(block));
        }
        /** Returns the latest immutable snapshot, or null until one exists. */
        Snapshot latest();
        /** Returns rejected input-block count. */
        long droppedBlocks();
        /** Returns nonblocking drop diagnostics; unknown categories may remain unclassified. */
        default DropCounts dropCounts() { return new DropCounts(droppedBlocks(), 0, 0, 0); }
        /** Returns nonblocking load counters, or null when the provider does not expose them. */
        default Load load() { return null; }
        /** Returns worker failure, or null when no failure has occurred. */
        Throwable failure();
        /** Enables or disables new scanner observations without stopping channels. */
        default void setScanning(boolean enabled) { throw new UnsupportedOperationException("Scanner control unavailable"); }
        /** Opens a bounded channel; invoked on a management thread, not the producer or EDT. */
        default long openChannel(ChannelRequest request) { throw new UnsupportedOperationException("Channel extraction unavailable"); }
        /** Stops one channel independently; invoked on a management thread. */
        default boolean closeChannel(long id) { throw new UnsupportedOperationException("Channel extraction unavailable"); }
        /** Resets one channel's filter and history independently; invoked on a management thread. */
        default boolean resetChannel(long id) { throw new UnsupportedOperationException("Channel reset unavailable"); }
        /** Returns immutable current channel statuses. */
        default List<ChannelStatus> channels() { return List.of(); }
        /** Copies retained IQ for explicit inspection/export; invoked on a management thread. */
        default ChannelData channelData(long id) { throw new UnsupportedOperationException("Channel extraction unavailable"); }
        /**
         * Selects one channel for a bounded spectrum preview, or -1 to stop it.
         * This call must not wait for the worker. Providers without previews may
         * ignore it and continue returning null from latestChannelSpectrum().
         */
        default void monitorChannel(long id) { }
        /** Returns the latest immutable selected-channel spectrum, or null while unavailable. */
        default ChannelSpectrum latestChannelSpectrum() { return null; }
        /** Stops the worker and releases owned resources; may block. */
        @Override void close();
    }

    /** Analysis-only rejected blocks, sampled without stopping acquisition. */
    record DropCounts(long total, long busy, long queue, long budgetOrSize) {
        /** Validates nonnegative counters; concurrent samples can be momentarily inconsistent. */
        public DropCounts {
            if (total < 0 || busy < 0 || queue < 0 || budgetOrSize < 0)
                throw new IllegalArgumentException("Invalid analysis drop counts");
        }
    }

    /** Approximate analysis-ingress counters and owned IQ-ring occupancy. */
    record Load(long acceptedBlocks, long processedBlocks, int queuedBlocks, long bufferedBytes, long capacityBytes) {
        /** Validates nonnegative measurements; separate counters can change while sampled. */
        public Load {
            if (acceptedBlocks < 0 || processedBlocks < 0 || queuedBlocks < 0 || bufferedBytes < 0
                    || capacityBytes < 8 || bufferedBytes > capacityBytes)
                throw new IllegalArgumentException("Invalid analysis load");
        }
    }

    /**
     * Immutable, FFT-shifted channel spectrum. Values are linear relative power
     * per bin, not calibrated dBm. The input index identifies the first output
     * emission before the channel FIR delay is subtracted; timestamp accuracy
     * is limited by the source clock. A new continuity generation invalidates a
     * previously published spectrum.
     */
    final class ChannelSpectrum {
        private final long channelId, firstInputIndex, timestampNanos, generation;
        private final double sampleRate;
        private final WindowFunction window;
        private final double[] power;

        /** Copies and validates a bounded spectrum and its provenance. */
        public ChannelSpectrum(long channelId, long firstInputIndex, long timestampNanos, long generation,
                               double sampleRate, WindowFunction window, double[] power) {
            Objects.requireNonNull(power);
            Objects.requireNonNull(window);
            if (channelId < 1 || firstInputIndex < 0 || generation < 0 || !Double.isFinite(sampleRate)
                    || sampleRate <= 0 || power.length < 512 || power.length > 4096
                    || Integer.bitCount(power.length) != 1)
                throw new IllegalArgumentException("Invalid channel spectrum");
            for (double value : power) if (!Double.isFinite(value) || value < 0)
                throw new IllegalArgumentException("Invalid channel spectrum power");
            this.channelId = channelId; this.firstInputIndex = firstInputIndex; this.timestampNanos = timestampNanos;
            this.generation = generation; this.sampleRate = sampleRate; this.window = window; this.power = power.clone();
        }
        /** Selected channel ID. */ public long channelId() { return channelId; }
        /** Effective input index of the first FFT sample. */ public long firstInputIndex() { return firstInputIndex; }
        /** Source-derived timestamp of the first FFT sample. */ public long timestampNanos() { return timestampNanos; }
        /** Continuity generation. */ public long generation() { return generation; }
        /** Complex channel sample rate, in samples per second. */ public double sampleRate() { return sampleRate; }
        /** Window used to form the spectrum. */ public WindowFunction window() { return window; }
        /** Number of shifted FFT bins. */ public int size() { return power.length; }
        /** Relative linear power in one bin. */ public double power(int bin) { return power[Objects.checkIndex(bin, size())]; }
    }

    /** Manual channel passband and resource limits; all frequencies are relative Hz. */
    record ChannelRequest(double offsetHz, double bandwidthHz, int decimation, int taps, int historySamples) {
        /** Rejects invalid values and unbounded history. */
        public ChannelRequest {
            if (!Double.isFinite(offsetHz) || !Double.isFinite(bandwidthHz) || bandwidthHz <= 0
                    || decimation < 1 || decimation > 64 || taps < 31 || taps > 4095 || taps % 2 == 0
                    || historySamples < 1 || historySamples > 1_000_000)
                throw new IllegalArgumentException("Invalid channel request");
        }
    }

    /** Immutable channel status, with relative mean power and output rate. */
    record ChannelStatus(long id, ChannelRequest request, double sampleRate, int retainedSamples, int validSamples,
                         long generation, double latestMeanPower) {
        /** Validates counts and finite status measurements. */
        public ChannelStatus {
            Objects.requireNonNull(request);
            if (id < 1 || !Double.isFinite(sampleRate) || sampleRate <= 0 || retainedSamples < 0
                    || validSamples < 0 || validSamples > retainedSamples || generation < 0
                    || !Double.isFinite(latestMeanPower) || latestMeanPower < 0)
                throw new IllegalArgumentException("Invalid channel status");
        }
    }

    /** Independently owned channel IQ and source-index mapping. */
    final class ChannelData {
        private final float[] iq;
        private final long firstInputIndex, timestampNanos, generation;
        private final double sampleRate;
        private final int decimation, delayInputSamples, transientSamples;
        /** Copies interleaved IQ into a bounded immutable result. */
        public ChannelData(float[] iq, long firstInputIndex, long timestampNanos, long generation, double sampleRate,
                           int decimation, int delayInputSamples, int transientSamples) {
            Objects.requireNonNull(iq);
            if (iq.length % 2 != 0 || iq.length > 2_000_000 || firstInputIndex < 0 || generation < 0
                    || !Double.isFinite(sampleRate) || sampleRate <= 0 || decimation < 1 || delayInputSamples < 0
                    || transientSamples < 0 || transientSamples > iq.length / 2)
                throw new IllegalArgumentException("Invalid channel data");
            this.iq = iq.clone(); this.firstInputIndex = firstInputIndex; this.timestampNanos = timestampNanos;
            this.generation = generation; this.sampleRate = sampleRate; this.decimation = decimation;
            this.delayInputSamples = delayInputSamples; this.transientSamples = transientSamples;
        }
        /** Number of complex samples. */ public int size() { return iq.length / 2; }
        /** In-phase sample. */ public float i(int index) { return iq[2 * Objects.checkIndex(index, size())]; }
        /** Quadrature sample. */ public float q(int index) { return iq[2 * Objects.checkIndex(index, size()) + 1]; }
        /** Input index at the first output emission. */ public long firstInputIndex() { return firstInputIndex; }
        /** Source-derived first-output timestamp in epoch nanoseconds. */ public long timestampNanos() { return timestampNanos; }
        /** Continuity generation. */ public long generation() { return generation; }
        /** Output complex sample rate in samples/s. */ public double sampleRate() { return sampleRate; }
        /** Input samples per output sample. */ public int decimation() { return decimation; }
        /** FIR delay in input samples. */ public int delayInputSamples() { return delayInputSamples; }
        /** Number of leading startup-transient samples. */ public int transientSamples() { return transientSamples; }
    }

    /** Immutable threshold-region observation, all frequencies relative to input centre. */
    record Candidate(long id, String status, double centerOffsetHz, double peakOffsetHz,
                     double thresholdWidthHz, double excessPower, boolean edge, String method, long lastSeenSample,
                     double lowerOffsetHz, double upperOffsetHz, List<String> suspectMasks, TrackEvidence evidence) {
        /** Validates finite reported values; power is relative to input scaling. */
        public Candidate {
            Objects.requireNonNull(status); Objects.requireNonNull(method);
            suspectMasks = List.copyOf(suspectMasks);
            if (id < 1 || status.isBlank() || method.isBlank() || !Double.isFinite(centerOffsetHz) || !Double.isFinite(peakOffsetHz)
                    || !Double.isFinite(thresholdWidthHz) || thresholdWidthHz <= 0
                    || !Double.isFinite(excessPower) || excessPower <= 0 || lastSeenSample < 0
                    || !Double.isFinite(lowerOffsetHz) || !Double.isFinite(upperOffsetHz)
                    || lowerOffsetHz > centerOffsetHz || centerOffsetHz > upperOffsetHz || suspectMasks.size() > 16
                    || suspectMasks.stream().anyMatch(label -> label.isBlank() || label.length() > 32)
                    || evidence != null && (lastSeenSample < evidence.firstSeenSample() || lastSeenSample > evidence.lastEvaluatedSample()))
                throw new IllegalArgumentException("Invalid candidate");
        }

        /** Creates a candidate with no suspect-frequency mask labels. */
        public Candidate(long id, String status, double centerOffsetHz, double peakOffsetHz,
                         double thresholdWidthHz, double excessPower, boolean edge, String method, long lastSeenSample,
                         double lowerOffsetHz, double upperOffsetHz) {
            this(id, status, centerOffsetHz, peakOffsetHz, thresholdWidthHz, excessPower, edge, method,
                    lastSeenSample, lowerOffsetHz, upperOffsetHz, List.of(), null);
        }

        /** Creates a candidate with mask labels and no track-window evidence. */
        public Candidate(long id, String status, double centerOffsetHz, double peakOffsetHz,
                         double thresholdWidthHz, double excessPower, boolean edge, String method, long lastSeenSample,
                         double lowerOffsetHz, double upperOffsetHz, List<String> suspectMasks) {
            this(id, status, centerOffsetHz, peakOffsetHz, thresholdWidthHz, excessPower, edge, method,
                    lastSeenSample, lowerOffsetHz, upperOffsetHz, suspectMasks, null);
        }
    }

    /** Detection-window counts within one continuity generation, not a measured continuous duty cycle. */
    record TrackEvidence(long firstSeenSample, long lastEvaluatedSample, long observedWindows, long detectedWindows) {
        /** Validates ordered input indices and detection counts. */
        public TrackEvidence {
            if (firstSeenSample < 0 || lastEvaluatedSample < firstSeenSample || observedWindows < 1
                    || detectedWindows < 1 || detectedWindows > observedWindows)
                throw new IllegalArgumentException("Invalid track evidence");
        }
    }

    /** Immutable bounded snapshot; firstSample is -1 when a gap precedes a new observation. */
    record Snapshot(long firstSample, long timestampNanos, long generation, boolean gap,
                    int unreliableBins, int truncatedRegions, List<Candidate> candidates, InputLevel inputLevel,
                    boolean coarseReferenceUnreliable) {
        /** Copies candidate data and validates counts. */
        public Snapshot {
            candidates = List.copyOf(candidates);
            if (firstSample < -1 || generation < 0 || unreliableBins < 0 || truncatedRegions < 0 || candidates.size() > 256)
                throw new IllegalArgumentException("Invalid snapshot");
        }

        /** Creates a snapshot with no configured input-level observation. */
        public Snapshot(long firstSample, long timestampNanos, long generation, boolean gap,
                        int unreliableBins, int truncatedRegions, List<Candidate> candidates) {
            this(firstSample, timestampNanos, generation, gap, unreliableBins, truncatedRegions, candidates, null, false);
        }

        /** Creates a snapshot without a coarse-reference warning. */
        public Snapshot(long firstSample, long timestampNanos, long generation, boolean gap,
                        int unreliableBins, int truncatedRegions, List<Candidate> candidates, InputLevel inputLevel) {
            this(firstSample, timestampNanos, generation, gap, unreliableBins, truncatedRegions, candidates, inputLevel, false);
        }
    }
}
