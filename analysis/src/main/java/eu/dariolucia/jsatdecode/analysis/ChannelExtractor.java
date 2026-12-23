package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import java.util.Objects;

/**
 * Thread-confined complex mixer and causal FIR integer decimator. Callers must
 * reset at every acquisition epoch or known gap. Input views are not retained.
 * This numerical primitive does not infer a receiver's usable RF passband.
 */
public final class ChannelExtractor {
    private final double sampleRate, cutoffHz;
    private double offset, rotationI, rotationQ;
    private final int factor;
    private final double[] taps, historyI, historyQ;
    private int position, outputPhase;
    private double oscillatorI = 1, oscillatorQ;
    private int oscillatorSamples;
    private long expectedIndex;
    private long processedSamples;
    private boolean anchored;

    /**
     * Creates a Blackman-windowed sinc filter. The caller must qualify the
     * chosen tap count and transition band for its attenuation requirements.
     * @param sampleRate input complex samples/s
     * @param offset channel centre offset from input centre in Hz
     * @param factor integer decimation in [1,64]
     * @param cutoffHz filter half-bandwidth at the windowed-sinc cutoff, Hz
     * @param tapCount odd FIR length in [31,4095]
     */
    public ChannelExtractor(double sampleRate, double offset, int factor, double cutoffHz, int tapCount) {
        if (!Double.isFinite(sampleRate) || sampleRate <= 0 || !Double.isFinite(offset)
                || factor < 1 || factor > 64 || !Double.isFinite(cutoffHz) || cutoffHz <= 0
                || cutoffHz >= sampleRate / (2 * factor) || Math.abs(offset) + cutoffHz >= sampleRate / 2
                || tapCount < 31 || tapCount > 4095 || tapCount % 2 == 0)
            throw new IllegalArgumentException("Invalid channel extraction parameters");
        this.sampleRate = sampleRate;
        this.cutoffHz = cutoffHz;
        this.offset = offset;
        this.factor = factor;
        double phaseStep = -2 * Math.PI * offset / sampleRate;
        rotationI = Math.cos(phaseStep); rotationQ = Math.sin(phaseStep);
        taps = new double[tapCount];
        // Duplicate the ring so a convolution reads a contiguous history without
        // a wrap branch for every tap. The FIR is symmetric about its centre.
        historyI = new double[tapCount * 2];
        historyQ = new double[tapCount * 2];
        int middle = tapCount / 2;
        double normalized = cutoffHz / sampleRate, sum = 0;
        for (int n = 0; n < tapCount; n++) {
            int d = n - middle;
            double sinc = d == 0 ? 2 * normalized : Math.sin(2 * Math.PI * normalized * d) / (Math.PI * d);
            double window = 0.42 - 0.5 * Math.cos(2 * Math.PI * n / (tapCount - 1))
                    + 0.08 * Math.cos(4 * Math.PI * n / (tapCount - 1));
            sum += taps[n] = sinc * window;
        }
        for (int n = 0; n < tapCount; n++) taps[n] /= sum;
    }

    /**
     * Changes the mixer offset at the next input sample while retaining NCO
     * phase. FIR history is cleared and output decimation restarts; the new
     * output segment has startup transients and a new caller-managed epoch.
     * The extractor remains anchored to the next contiguous input index.
     * @param newOffset channel centre offset in Hz
     */
    public void retuneOffset(double newOffset) {
        if (!Double.isFinite(newOffset) || Math.abs(newOffset) + cutoffHz >= sampleRate / 2)
            throw new IllegalArgumentException("Channel offset outside input Nyquist span");
        if (newOffset == offset) return;
        double phaseStep = -2 * Math.PI * newOffset / sampleRate;
        offset = newOffset; rotationI = Math.cos(phaseStep); rotationQ = Math.sin(phaseStep);
        java.util.Arrays.fill(historyI, 0); java.util.Arrays.fill(historyQ, 0);
        position = 0; outputPhase = 0; processedSamples = 0;
    }

    /**
     * Evaluates the FIR magnitude at a baseband frequency, independent of mixer
     * state. This is a point measurement, not a proof over a frequency interval.
     * @param frequencyHz filter frequency in Hz, within input Nyquist
     * @return linear amplitude response
     */
    public double filterMagnitude(double frequencyHz) {
        if (!Double.isFinite(frequencyHz) || Math.abs(frequencyHz) > sampleRate / 2)
            throw new IllegalArgumentException("Filter frequency outside input Nyquist");
        double i = 0, q = 0;
        for (int n = 0; n < taps.length; n++) {
            double phase = -2 * Math.PI * frequencyHz * n / sampleRate;
            i += taps[n] * Math.cos(phase);
            q += taps[n] * Math.sin(phase);
        }
        return Math.hypot(i, q);
    }

    /**
     * Processes one contiguous block synchronously. Discontinuity or a changed
     * rate is rejected before state changes. Results own their compact samples.
     * The output index maps to input index firstInputIndex + index * factor;
     * causal FIR group delay is reported separately in input samples.
     * @param input borrowed input block, at most 131072 complex samples
     * @return independently owned channel samples
     */
    public Block process(IqSampleView input) {
        Objects.requireNonNull(input);
        int count = input.complexSamples();
        if (count > 131072 || input.sampleRate() != sampleRate || anchored && input.sampleIndex() != expectedIndex)
            throw new IllegalArgumentException("Input block too large, rate changed, or sample index is discontinuous");
        for (int n = 0; n < count; n++) {
            if (!Float.isFinite(input.i(n)) || !Float.isFinite(input.q(n)))
                throw new IllegalArgumentException("Non-finite IQ sample");
        }
        long nextIndex = Math.addExact(input.sampleIndex(), count);
        long nextProcessed = Math.addExact(processedSamples, count);
        int first = (factor - outputPhase) % factor;
        int outCount = first >= count ? 0 : 1 + (count - 1 - first) / factor;
        int transientCount = 0;
        while (transientCount < outCount && processedSamples + first + (long) transientCount * factor < taps.length - 1)
            transientCount++;
        float[] output = new float[Math.multiplyExact(outCount, 2)];
        int written = 0;
        for (int n = 0; n < count; n++) {
            double i = input.i(n), q = input.q(n);
            double mixedI = i * oscillatorI - q * oscillatorQ;
            double mixedQ = i * oscillatorQ + q * oscillatorI;
            historyI[position] = historyI[position + taps.length] = mixedI;
            historyQ[position] = historyQ[position + taps.length] = mixedQ;
            if (outputPhase == 0) {
                double oi = 0, oq = 0;
                int base = position + taps.length, middle = taps.length / 2;
                for (int k = 0; k < middle; k++) {
                    int newest = base - k, oldest = base - (taps.length - 1 - k);
                    oi += taps[k] * (historyI[newest] + historyI[oldest]);
                    oq += taps[k] * (historyQ[newest] + historyQ[oldest]);
                }
                oi += taps[middle] * historyI[base - middle];
                oq += taps[middle] * historyQ[base - middle];
                output[2 * written] = (float) oi;
                output[2 * written++ + 1] = (float) oq;
            }
            if (++position == taps.length) position = 0;
            if (++outputPhase == factor) outputPhase = 0;
            double nextI = oscillatorI * rotationI - oscillatorQ * rotationQ;
            oscillatorQ = oscillatorI * rotationQ + oscillatorQ * rotationI;
            oscillatorI = nextI;
            if (++oscillatorSamples == 4096) {
                double norm = Math.hypot(oscillatorI, oscillatorQ);
                oscillatorI /= norm; oscillatorQ /= norm; oscillatorSamples = 0;
            }
        }
        anchored = true;
        expectedIndex = nextIndex;
        processedSamples = nextProcessed;
        return new Block(output, outCount == 0 ? input.sampleIndex() : Math.addExact(input.sampleIndex(), first),
                sampleRate / factor, factor, taps.length / 2, offset, transientCount);
    }

    /** Clears FIR, mixer and decimation state before an unrelated observation. */
    public void reset() {
        java.util.Arrays.fill(historyI, 0);
        java.util.Arrays.fill(historyQ, 0);
        position = 0; outputPhase = 0; oscillatorI = 1; oscillatorQ = 0; oscillatorSamples = 0;
        anchored = false; processedSamples = 0;
    }

    /** Immutable output with input-index mapping; initial FIR output is transient. */
    public static final class Block {
        private final float[] iq;
        private final long firstInputIndex;
        private final double rate, offset;
        private final int factor, delay, transientCount;
        private Block(float[] iq, long firstInputIndex, double rate, int factor, int delay, double offset, int transientCount) {
            this.iq = iq; this.firstInputIndex = firstInputIndex; this.rate = rate;
            this.factor = factor; this.delay = delay; this.offset = offset; this.transientCount = transientCount;
        }
        /** Output complex sample count. */ public int size() { return iq.length / 2; }
        /** In-phase output sample. */ public float i(int index) { return iq[2 * Objects.checkIndex(index, size())]; }
        /** Quadrature output sample. */ public float q(int index) { return iq[2 * Objects.checkIndex(index, size()) + 1]; }
        /** Input index at which the first output was emitted; meaningful for nonempty blocks. */ public long firstInputIndex() { return firstInputIndex; }
        /** Output complex samples per second. */ public double sampleRate() { return rate; }
        /** Input samples between adjacent output samples. */ public int decimation() { return factor; }
        /** FIR group delay in input samples. */ public int groupDelayInputSamples() { return delay; }
        /** Number of leading outputs affected by zero-filled startup history. */ public int transientSamples() { return transientCount; }
        /** Mixer centre offset from input centre in Hz. */ public double offsetHz() { return offset; }
    }
}
