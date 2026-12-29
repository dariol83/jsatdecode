package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Thread-confined collection of independent channel extractors and bounded IQ
 * histories. It owns no worker or source. Calls must be serialized by the
 * analysis worker; no input view is retained.
 */
public final class ChannelBank {
    private static final int SPECTRUM_SIZE = 1024;
    private final double inputRate;
    private final int maxChannels;
    private final long maxBytes;
    private final Map<Long, Channel> channels = new LinkedHashMap<>();
    private final PowerSpectrum monitorSpectrum = new PowerSpectrum(SPECTRUM_SIZE, WindowFunction.HANN);
    private long nextId = 1, bytes, expectedIndex, anchorIndex, anchorTime, generation;
    private boolean anchored;

    /**
     * @param inputRate effective complex input samples/s
     * @param maxChannels maximum simultaneous channels in [1,4]
     * @param maxBytes global channel-history float payload budget, at most 64 MiB
     */
    public ChannelBank(double inputRate, int maxChannels, long maxBytes) {
        if (!Double.isFinite(inputRate) || inputRate <= 0 || maxChannels < 1 || maxChannels > 4
                || maxBytes < 8 || maxBytes > 64L * 1024 * 1024)
            throw new IllegalArgumentException("Invalid channel bank limits");
        this.inputRate = inputRate; this.maxChannels = maxChannels; this.maxBytes = maxBytes;
    }

    /**
     * Adds a channel after checking bounds, memory and sampled filter response.
     * The caller must separately validate the receiver's usable passband.
     * @param config manual or selected channel parameters
     * @return unique ID within this bank
     */
    public long add(Config config) {
        return add(config, 0, 0);
    }

    /** Opens a candidate-bound channel; zero candidate ID denotes manual selection. */
    public long add(Config config, long candidateId, int holdWindows) {
        Objects.requireNonNull(config);
        if (candidateId < 0 || holdWindows < 0 || holdWindows > 100000 || candidateId == 0 && holdWindows != 0)
            throw new IllegalArgumentException("Invalid candidate hold policy");
        if (channels.size() >= maxChannels) throw new IllegalStateException("Channel count limit reached");
        long needed = config.historySamples() * 8L;
        if (needed > maxBytes - bytes) throw new IllegalArgumentException("Channel history budget exceeded");
        var extractor = buildExtractor(config);
        long id = nextId++;
        channels.put(id, new Channel(id, config, extractor, candidateId, holdWindows));
        bytes += needed;
        return id;
    }

    /** Reconfigures one channel's offset and bandwidth in place, keeping its ID
     * and candidate binding; the filter, history and generation restart. */
    public boolean reconfigureChannel(long id, Config config) {
        Channel channel = channels.get(id);
        if (channel == null) return false;
        Objects.requireNonNull(config);
        long needed = config.historySamples() * 8L;
        long old = channel.config.historySamples() * 8L;
        if (needed - old > maxBytes - bytes) throw new IllegalArgumentException("Channel history budget exceeded");
        var extractor = buildExtractor(config);
        bytes += needed - old;
        channel.config = config;
        channel.extractor = extractor;
        channel.reset();
        return true;
    }

    private ChannelExtractor buildExtractor(Config config) {
        double pass = config.bandwidthHz() / 2;
        double stop = inputRate * 0.9 / (2 * config.decimation());
        if (!(pass < stop) || Math.abs(config.offsetHz()) + stop >= inputRate / 2)
            throw new IllegalArgumentException("Channel or transition band exceeds available Nyquist span");
        var extractor = new ChannelExtractor(inputRate, config.offsetHz(), config.decimation(), (pass + stop) / 2, config.taps());
        double minimumPass = Math.pow(10, -0.5 / 20), maximumPass = Math.pow(10, 0.5 / 20);
        for (int i = 0; i <= 64; i++) {
            double magnitude = extractor.filterMagnitude(pass * i / 64);
            if (magnitude < minimumPass || magnitude > maximumPass)
                throw new IllegalArgumentException("Filter does not meet sampled 0.5 dB passband target");
            magnitude = extractor.filterMagnitude(stop + (inputRate / 2 - stop) * i / 64);
            if (magnitude > 0.001)
                throw new IllegalArgumentException("Filter does not meet sampled 60 dB stopband target");
        }
        return extractor;
    }

    /** Removes one channel, releasing its history without altering the others. */
    public boolean remove(long id) {
        Channel removed = channels.remove(id);
        if (removed == null) return false;
        bytes -= removed.config.historySamples() * 8L;
        return true;
    }

    /** Resets one channel's filter and history without changing other channels. */
    public boolean resetChannel(long id) {
        Channel channel = channels.get(id);
        if (channel == null) return false;
        channel.reset();
        return true;
    }

    /** Retunes one channel without resetting its mixer phase or affecting other
     * channels. Its old history is discarded, the filter restarts and its
     * generation advances. Offsets must preserve the existing transition band.
     */
    public boolean retuneChannel(long id, double offsetHz) {
        Channel channel = channels.get(id);
        if (channel == null) return false;
        double stop = inputRate * 0.9 / (2 * channel.config.decimation());
        if (!Double.isFinite(offsetHz) || Math.abs(offsetHz) + stop >= inputRate / 2)
            throw new IllegalArgumentException("Channel transition band exceeds available Nyquist span");
        if (offsetHz == channel.config.offsetHz()) return true;
        var old = channel.config;
        var updated = new Config(offsetHz, old.bandwidthHz(), old.decimation(), old.taps(), old.historySamples());
        long nextGeneration = Math.incrementExact(channel.generation);
        channel.extractor.retuneOffset(offsetHz);
        channel.config = updated;
        channel.write = 0; channel.size = 0; channel.started = false; channel.meanPower = 0;
        channel.observedWindows = 0; channel.occupiedWindows = 0; channel.missedWindows = 0;
        channel.generation = nextGeneration;
        return true;
    }

    /**
     * Processes one contiguous source block. An index discontinuity resets all
     * FIR states and histories and starts a new continuity generation. A
     * retune or other unobservable epoch change requires explicit reset.
     * @param input borrowed read-only samples at the configured input rate
     * @return immutable channel status list
     */
    public List<Status> process(IqSampleView input) { return process(input,null); }

    /** Internal nonblocking sink receives an extracted block on the scanner worker. */
    interface OutputSink {
        void accept(long id,ChannelExtractor.Block block,long generation,long firstTimestampNanos);
        default boolean accepts(long id) { return true; }
        default void failure(RuntimeException failure) { }
    }
    List<Status> process(IqSampleView input,OutputSink sink) {
        Objects.requireNonNull(input);
        int count = input.complexSamples();
        if (count < 0 || count > 131072 || input.sampleIndex() < 0 || input.sampleRate() != inputRate)
            throw new IllegalArgumentException("Invalid channel input");
        long end = Math.addExact(input.sampleIndex(), count);
        for (int i = 0; i < count; i++)
            if (!Float.isFinite(input.i(i)) || !Float.isFinite(input.q(i))) throw new IllegalArgumentException("Non-finite IQ");
        if (count > 0 && anchored && input.sampleIndex() != expectedIndex) reset();
        if (count > 0 && !anchored) {
            anchorIndex = input.sampleIndex(); anchorTime = input.timestampNanos(); anchored = true;
        }
        if (count > 0) {
            for (Channel channel : channels.values()) {
                var block=channel.extractor.process(input);channel.append(block);
                if(sink!=null && sink.accepts(channel.id) && block.size()>0) {
                    try {
                        long time=Math.addExact(anchorTime,Math.round((block.firstInputIndex()-anchorIndex)*1e9/inputRate));
                        sink.accept(channel.id,block,channel.generation,time);
                    } catch(RuntimeException failure) { sink.failure(failure); }
                }
            }
            expectedIndex = end;
        }
        return statuses();
    }

    /** Clears histories and filter state, preserving selected channels and IDs. */
    public void reset() {
        for (Channel channel : channels.values()) channel.reset();
        anchored = false;
        generation = Math.incrementExact(generation);
    }

    /** Current channel statuses, without copying stored IQ. */
    public List<Status> statuses() {
        List<Status> result = new ArrayList<>(channels.size());
        for (Channel channel : channels.values()) result.add(channel.status());
        return List.copyOf(result);
    }

    /** Updates sampled occupancy and candidate hold from a valid scanner window. */
    public void observe(StreamingScanner.Observation observation, int fftSize) {
        Objects.requireNonNull(observation);
        if (fftSize < 1 || observation.detection().coarseReferenceUnreliable()
                || observation.detection().totalRegions() > observation.detection().regions().size()
                || observation.tracks().rejectedRegions() > 0) return;
        double spacing = inputRate / fftSize;
        for (var iterator = channels.values().iterator(); iterator.hasNext();) {
            Channel channel = iterator.next();
            double lower = channel.config.offsetHz() - channel.config.bandwidthHz() / 2;
            double upper = channel.config.offsetHz() + channel.config.bandwidthHz() / 2;
            int firstBin = Math.max(0, (int) Math.floor(lower / spacing + fftSize / 2.0 - 0.5));
            int endBin = Math.min(fftSize, (int) Math.ceil(upper / spacing + fftSize / 2.0 + 0.5));
            if (observation.detection().unreliableIn(firstBin, endBin)) continue;
            boolean occupied = observation.detection().regions().stream().anyMatch(region -> {
                double lo = (region.firstBin() - fftSize / 2.0 - 0.5) * spacing;
                double hi = (region.lastBin() - fftSize / 2.0 + 0.5) * spacing;
                return lo < upper && hi > lower;
            });
            channel.observedWindows = Math.incrementExact(channel.observedWindows);
            if (occupied) channel.occupiedWindows = Math.incrementExact(channel.occupiedWindows);
            if (channel.candidateId == 0 || channel.holdWindows == 0) continue;
            boolean detected = observation.tracks().tracks().stream().anyMatch(t -> t.id() == channel.candidateId
                    && (t.status() == CandidateTracker.Status.NEW || t.status() == CandidateTracker.Status.TRACKED));
            channel.missedWindows = detected ? 0 : channel.missedWindows + 1;
            if (channel.missedWindows >= channel.holdWindows) {
                bytes -= channel.config.historySamples() * 8L;
                iterator.remove();
            }
        }
    }

    /**
     * Copies the bounded retained history into an independently owned immutable
     * window. Its timestamp and input index describe the first output sample
     * before subtracting the separately reported FIR group delay.
     * @param id channel ID returned by add
     * @return immutable snapshot of currently retained IQ
     */
    public Window history(long id) {
        Channel channel = channels.get(id);
        if (channel == null) throw new IllegalArgumentException("Unknown channel ID");
        return channel.window();
    }

    /* Bounded tail snapshot, called only on the owning analysis worker. */
    Window recent(long id, int limit) {
        Channel channel = channels.get(id);
        if (channel == null) throw new IllegalArgumentException("Unknown channel ID");
        return channel.window(limit);
    }

    /* Called on the analysis worker; startup-transient samples are excluded. */
    SignalScannerFactory.ChannelSpectrum spectrum(long id) {
        Channel channel = channels.get(id);
        if (channel == null || channel.size - channel.transientCount() < SPECTRUM_SIZE) return null;
        float[] iq = new float[SPECTRUM_SIZE * 2];
        int position = (channel.write - SPECTRUM_SIZE + channel.config.historySamples()) % channel.config.historySamples();
        for (int n = 0; n < SPECTRUM_SIZE; n++) {
            iq[2 * n] = channel.ring[2 * position]; iq[2 * n + 1] = channel.ring[2 * position + 1];
            if (++position == channel.config.historySamples()) position = 0;
        }
        long first = channel.firstIndex + (long) (channel.size - SPECTRUM_SIZE) * channel.config.decimation();
        long time = Math.addExact(anchorTime, Math.round((first - anchorIndex) * 1e9 / inputRate));
        double rate = inputRate / channel.config.decimation();
        var result = monitorSpectrum.analyse(new ComplexSampleBlock(iq, SPECTRUM_SIZE, first, time, rate));
        double[] power = new double[SPECTRUM_SIZE];
        for (int bin = 0; bin < power.length; bin++) power[bin] = result.density(bin) * rate / SPECTRUM_SIZE;
        return new SignalScannerFactory.ChannelSpectrum(id, first, time, channel.generation, rate, WindowFunction.HANN, power);
    }

    /** Channel centre offset and full passband in Hz, decimation, FIR taps and history capacity. */
    public record Config(double offsetHz, double bandwidthHz, int decimation, int taps, int historySamples) {
        /** Validates finite values and hard resource limits. */
        public Config {
            if (!Double.isFinite(offsetHz) || !Double.isFinite(bandwidthHz) || bandwidthHz <= 0
                    || decimation < 1 || decimation > 64 || taps < 31 || taps > 4095 || taps % 2 == 0
                    || historySamples < 1 || historySamples > 1_000_000)
                throw new IllegalArgumentException("Invalid channel configuration");
        }
    }

    /** Channel status; power is relative to the source sample scaling. */
    public record Status(long id, Config config, int retainedSamples, int validSamples, long generation, double latestMeanPower,
                         long candidateId, int holdWindows, int missedWindows, long observedWindows, long occupiedWindows) { }

    /** Immutable bounded history; no internal array is exposed. */
    public static final class Window {
        private final float[] iq;
        private final long firstInputIndex, timestampNanos, generation;
        private final double sampleRate;
        private final int decimation, delayInputSamples, transientSamples;
        private Window(float[] iq, long firstInputIndex, long timestampNanos, long generation, double sampleRate,
                       int decimation, int delayInputSamples, int transientSamples) {
            this.iq = iq; this.firstInputIndex = firstInputIndex; this.timestampNanos = timestampNanos;
            this.generation = generation; this.sampleRate = sampleRate; this.decimation = decimation;
            this.delayInputSamples = delayInputSamples; this.transientSamples = transientSamples;
        }
        /** Retained complex sample count. */ public int size() { return iq.length / 2; }
        /** In-phase sample. */ public float i(int index) { return iq[2 * Objects.checkIndex(index, size())]; }
        /** Quadrature sample. */ public float q(int index) { return iq[2 * Objects.checkIndex(index, size()) + 1]; }
        /** Source input index of first output emission, meaningful for nonempty windows. */ public long firstInputIndex() { return firstInputIndex; }
        /** Source-derived timestamp of the first emission, meaningful for nonempty windows. */ public long timestampNanos() { return timestampNanos; }
        /** Continuity generation. */ public long generation() { return generation; }
        /** Output complex sample rate. */ public double sampleRate() { return sampleRate; }
        /** Input samples per output sample. */ public int decimation() { return decimation; }
        /** FIR group delay in input samples. */ public int delayInputSamples() { return delayInputSamples; }
        /** Leading retained samples affected by filter startup. */ public int transientSamples() { return transientSamples; }
    }

    private final class Channel {
        final long id;
        Config config;
        ChannelExtractor extractor;
        final float[] ring;
        int write, size;
        long firstIndex, validFrom, generation;
        final long candidateId;
        final int holdWindows;
        int missedWindows;
        long observedWindows, occupiedWindows;
        double meanPower;
        boolean started;
        Channel(long id, Config config, ChannelExtractor extractor, long candidateId, int holdWindows) {
            this.id = id; this.config = config; this.extractor = extractor;
            this.candidateId = candidateId; this.holdWindows = holdWindows;
            this.generation = ChannelBank.this.generation;
            ring = new float[config.historySamples() * 2];
        }
        void append(ChannelExtractor.Block block) {
            if (block.size() == 0) return;
            if (!started) {
                long startupOutputs = (config.taps() - 1L + config.decimation() - 1) / config.decimation();
                validFrom = Math.addExact(block.firstInputIndex(), startupOutputs * config.decimation());
                started = true;
            }
            double power = 0;
            for (int n = 0; n < block.size(); n++) {
                float i = block.i(n), q = block.q(n);
                if (n >= block.transientSamples()) power += (double) i * i + (double) q * q;
                if (size == 0) firstIndex = block.firstInputIndex() + (long) n * config.decimation();
                else if (size == config.historySamples()) firstIndex += config.decimation();
                else size++;
                if (size == 0) size = 1;
                ring[2 * write] = i; ring[2 * write + 1] = q;
                if (++write == config.historySamples()) write = 0;
            }
            int valid = block.size() - block.transientSamples();
            meanPower = valid == 0 ? 0 : power / valid;
        }
        void reset() {
            extractor.reset(); write = 0; size = 0; started = false; meanPower = 0;
            observedWindows = 0; occupiedWindows = 0; missedWindows = 0;
            generation = Math.incrementExact(generation);
        }
        int transientCount() {
            return size == 0 ? 0 : (int) Math.min(size,
                    Math.max(0, (validFrom - firstIndex + config.decimation() - 1) / config.decimation()));
        }
        Status status() { return new Status(id, config, size, size - transientCount(), generation, meanPower,
                candidateId, holdWindows, missedWindows, observedWindows, occupiedWindows); }
        Window window() { return window(size); }
        Window window(int limit) {
            int length = Math.min(size, limit), skipped = size - length;
            float[] output = new float[length * 2];
            int position = (write - length + config.historySamples()) % config.historySamples();
            for (int n = 0; n < length; n++) {
                output[2 * n] = ring[2 * position]; output[2 * n + 1] = ring[2 * position + 1];
                if (++position == config.historySamples()) position = 0;
            }
            long first = length == 0 ? 0 : Math.addExact(firstIndex, (long) skipped * config.decimation());
            long time = length == 0 ? 0 : Math.addExact(anchorTime, Math.round((first - anchorIndex) * 1e9 / inputRate));
            return new Window(output, first, time, generation, inputRate / config.decimation(),
                    config.decimation(), config.taps() / 2, Math.max(0, transientCount() - skipped));
        }
    }
}
