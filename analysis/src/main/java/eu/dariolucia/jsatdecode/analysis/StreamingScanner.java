package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Synchronous, thread-confined scanner over contiguous IQ windows. Windows
 * may overlap or be separated. It must run on an analysis worker, never on a source callback.
 * The supplied detector and tracker are exclusively owned by this scanner.
 */
public final class StreamingScanner {
    private static final int MAX_BLOCK = 131072, MAX_WINDOWS_PER_CALL = 32;
    private final double sampleRate;
    private final int size, hopSamples;
    private final double inputLevelThreshold;
    private final PowerSpectrum spectrum;
    private final SpectralDetector detector;
    private final CandidateTracker tracker;
    private final float[] samples;
    private int filled, skipRemaining;
    private long expectedIndex, windowIndex, windowTime, generation, anchorIndex, anchorTime;
    private boolean anchored;

    /** FFT window length, in input samples. */
    public int fftSize() { return size; }

    /**
     * Creates bounded scanner state, allocating one interleaved IQ window.
     * @param sampleRate effective complex input samples per second
     * @param size FFT window size, power of two in [8,131072]
     * @param window FFT window convention
     * @param detector detector exclusively owned by this instance
     * @param tracker tracker exclusively owned by this instance
     */
    public StreamingScanner(double sampleRate, int size, WindowFunction window,
                            SpectralDetector detector, CandidateTracker tracker) {
        this(sampleRate, size, size, window, detector, tracker);
    }

    /**
     * Creates a scanner with a fixed input-sample hop.
     * @param sampleRate effective complex input samples per second
     * @param size FFT window size, power of two in [8,131072]
     * @param hopSamples distance between window starts, in [1,100000000]; values below size overlap
     * @param window FFT window convention
     * @param detector detector exclusively owned by this instance
     * @param tracker tracker exclusively owned by this instance
     */
    public StreamingScanner(double sampleRate, int size, int hopSamples, WindowFunction window,
                            SpectralDetector detector, CandidateTracker tracker) {
        this(sampleRate, size, hopSamples, window, detector, tracker, Double.NaN);
    }

    /** Creates a scanner with an optional component-level threshold; NaN disables it. */
    public StreamingScanner(double sampleRate, int size, int hopSamples, WindowFunction window,
                            SpectralDetector detector, CandidateTracker tracker, double inputLevelThreshold) {
        if (!Double.isFinite(sampleRate) || sampleRate <= 0) throw new IllegalArgumentException("Invalid sample rate");
        if (hopSamples < 1 || hopSamples > 100000000) throw new IllegalArgumentException("Invalid window hop");
        if (!Double.isNaN(inputLevelThreshold) && (!Double.isFinite(inputLevelThreshold) || inputLevelThreshold <= 0))
            throw new IllegalArgumentException("Invalid input level threshold");
        this.sampleRate = sampleRate;
        this.inputLevelThreshold = inputLevelThreshold;
        spectrum = new PowerSpectrum(size, window);
        this.size = size;
        this.hopSamples = hopSamples;
        this.detector = Objects.requireNonNull(detector);
        this.tracker = Objects.requireNonNull(tracker);
        samples = new float[size * 2];
    }

    /**
     * Processes at most 131072 complex samples and 32 complete windows per
     * call. Oversized work and invalid input are rejected without consuming
     * samples. A sample-index gap resets partial data and tracks and advances
     * the continuity generation. Explicitly reset on retunes and other changes
     * that cannot be inferred from sample indices. Input is never retained.
     * Window timestamps are derived from the first source timestamp in each
     * continuous segment and the sample rate;
     * their accuracy is limited by the source clock and block metadata.
     * @param input borrowed, read-only block
     * @return bounded immutable list of observations and discontinuity state
     */
    public Batch accept(IqSampleView input) {
        Objects.requireNonNull(input);
        int count = input.complexSamples();
        if (count < 0 || count > MAX_BLOCK || input.sampleIndex() < 0 || input.sampleRate() != sampleRate)
            throw new IllegalArgumentException("Invalid input block or sample rate");
        long end = Math.addExact(input.sampleIndex(), count);
        boolean gap = count > 0 && anchored && input.sampleIndex() != expectedIndex;
        int prior = gap ? 0 : filled;
        int skip = gap ? 0 : skipRemaining;
        long available = prior + Math.max(0L, (long) count - skip);
        long windows = available < size ? 0 : 1 + (available - size) / hopSamples;
        if (windows > MAX_WINDOWS_PER_CALL)
            throw new IllegalArgumentException("Too many FFT windows in one block; partition input");
        for (int n = 0; n < count; n++) {
            if (!Float.isFinite(input.i(n)) || !Float.isFinite(input.q(n)))
                throw new IllegalArgumentException("Non-finite IQ sample");
        }
        // Anchor once per continuous segment so block partitioning cannot change timestamps.
        long segmentIndex = gap || !anchored ? input.sampleIndex() : anchorIndex;
        long segmentTime = gap || !anchored ? input.timestampNanos() : anchorTime;
        if (count > 0) Math.addExact(segmentTime, Math.round((end - 1 - segmentIndex) * 1e9 / sampleRate));
        if (gap) reset();
        if (count > 0 && !anchored) { anchorIndex = segmentIndex; anchorTime = segmentTime; }
        List<Observation> output = new ArrayList<>();
        for (int n = 0; n < count; n++) {
            if (skipRemaining > 0) { skipRemaining--; continue; }
            if (filled == 0) {
                windowIndex = input.sampleIndex() + n;
                windowTime = Math.addExact(anchorTime, Math.round((windowIndex - anchorIndex) * 1e9 / sampleRate));
            }
            samples[2 * filled] = input.i(n);
            samples[2 * filled + 1] = input.q(n);
            if (++filled == size) {
                var block = new ComplexSampleBlock(samples, size, windowIndex, windowTime, sampleRate);
                var detection = detector.detect(spectrum.analyse(block));
                int highSamples = 0;
                if (!Double.isNaN(inputLevelThreshold))
                    for (int i = 0; i < size; i++)
                        if (Math.abs(samples[2 * i]) >= inputLevelThreshold || Math.abs(samples[2 * i + 1]) >= inputLevelThreshold) highSamples++;
                output.add(new Observation(windowIndex, windowTime, generation, detection,
                        detection.unreliableBins() == size && detection.regions().isEmpty()
                                ? tracker.unobserved() : tracker.update(windowIndex, detection), highSamples));
                if (hopSamples < size) {
                    filled = size - hopSamples;
                    System.arraycopy(samples, hopSamples * 2, samples, 0, filled * 2);
                    windowIndex = Math.addExact(windowIndex, hopSamples);
                    windowTime = Math.addExact(anchorTime, Math.round((windowIndex - anchorIndex) * 1e9 / sampleRate));
                } else {
                    filled = 0;
                    skipRemaining = hopSamples - size;
                }
            }
        }
        if (count > 0) { expectedIndex = end; anchored = true; }
        return new Batch(output, generation, gap);
    }

    /** Discards partial data and tracks; increments the continuity generation. */
    public void reset() {
        filled = 0; skipRemaining = 0; anchored = false; tracker.reset(); generation = Math.incrementExact(generation);
    }

    /** Results for one complete IQ window. */
    public record Observation(long firstSample, long timestampNanos, long generation,
                              SpectralDetector.Detection detection, CandidateTracker.Snapshot tracks, int highLevelSamples) { }

    /** Results produced by one call; gap indicates an index discontinuity. */
    public record Batch(List<Observation> observations, long generation, boolean gap) {
        /** Defensively copies the observation list. */
        public Batch { observations = List.copyOf(observations); }
    }
}
