package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import eu.dariolucia.jsatdecode.dsp.fft.Window;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.util.Objects;

/**
 * Fixed-size complex periodogram. Instances are thread-confined and reuse their
 * scratch arrays; they do not retain the input view. The result is a two-sided,
 * FFT-shifted relative power spectral density in squared input units per Hz.
 */
public final class PowerSpectrum {
    private final ComplexFft fft;
    private final Window window;
    private final double[] real, imaginary;
    private final double energy, sum;

    /** Creates a plan for a power-of-two sample count from 8 through 131072. */
    public PowerSpectrum(int size, WindowFunction function) {
        if (size < 8 || size > 131072 || Integer.bitCount(size) != 1)
            throw new IllegalArgumentException("FFT size must be a power of two in [8, 131072]");
        fft = new ComplexFft(size);
        window = new Window(Objects.requireNonNull(function), size);
        real = new double[size];
        imaginary = new double[size];
        double e = 0, s = 0;
        for (int n = 0; n < size; n++) {
            double w = window.coefficient(n);
            e += w * w;
            s += w;
        }
        energy = e;
        sum = s;
    }

    /**
     * Analyses exactly one contiguous input window synchronously. A leased
     * input is read only during this call. Non-finite samples are rejected.
     * The caller must ensure stream continuity and serialize calls on this plan.
     * @param input read-only IQ view with exactly the configured sample count
     * @return independently owned immutable spectrum and input metadata
     */
    public Result analyse(IqSampleView input) {
        Objects.requireNonNull(input);
        int size = real.length;
        if (input.complexSamples() != size || !Double.isFinite(input.sampleRate()) || input.sampleRate() <= 0)
            throw new IllegalArgumentException("Input size or sample rate is invalid");
        for (int n = 0; n < size; n++) {
            double i = input.i(n), q = input.q(n);
            if (!Double.isFinite(i) || !Double.isFinite(q)) throw new IllegalArgumentException("Non-finite IQ sample");
            real[n] = i;
            imaginary[n] = q;
        }
        window.apply(real, imaginary);
        fft.forward(real, imaginary);
        double[] density = new double[size];
        double scale = 1 / (input.sampleRate() * energy);
        for (int n = 0; n < size; n++) {
            int bin = (n + size / 2) % size;
            density[n] = (real[bin] * real[bin] + imaginary[bin] * imaginary[bin]) * scale;
        }
        return new Result(density, input.sampleIndex(), input.timestampNanos(), input.sampleRate(), window.function(),
                input.sampleRate() * energy / (sum * sum));
    }

    /** Immutable FFT-shifted periodogram; frequencies are offsets from input centre. */
    public static final class Result {
        private final double[] density;
        private final long sampleIndex, timestampNanos;
        private final double sampleRate, equivalentNoiseBandwidth;
        private final WindowFunction window;
        private Result(double[] density, long sampleIndex, long timestampNanos, double sampleRate,
                       WindowFunction window, double equivalentNoiseBandwidth) {
            this.density = density; this.sampleIndex = sampleIndex; this.timestampNanos = timestampNanos;
            this.sampleRate = sampleRate; this.window = window; this.equivalentNoiseBandwidth = equivalentNoiseBandwidth;
        }
        /** Number of complex FFT bins. */ public int size() { return density.length; }
        /** Two-sided density in squared input units per Hz. */ public double density(int bin) { return density[Objects.checkIndex(bin, size())]; }
        /** Signed frequency offset in Hz. */ public double frequencyOffset(int bin) { Objects.checkIndex(bin, size()); return (bin - size() / 2) * sampleRate / size(); }
        /** Input sample index. */ public long sampleIndex() { return sampleIndex; }
        /** Input timestamp in epoch nanoseconds, subject to source accuracy. */ public long timestampNanos() { return timestampNanos; }
        /** Input complex sample rate in Hz. */ public double sampleRate() { return sampleRate; }
        /** Symmetric window convention. */ public WindowFunction window() { return window; }
        /** Equivalent noise bandwidth in Hz. */ public double equivalentNoiseBandwidth() { return equivalentNoiseBandwidth; }
    }
}
