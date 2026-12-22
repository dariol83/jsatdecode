package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks complex frequency sign, Parseval normalization and invalid input handling. */
class PowerSpectrumTest {
    @Test void toneHasCorrectFrequencyAndIntegratedPower() {
        int size = 1024;
        double rate = 8192;
        for (int tone : new int[]{-137, 0, 153}) {
            float[] iq = new float[size * 2];
            for (int n = 0; n < size; n++) {
                double phase = 2 * Math.PI * tone * n / size;
                iq[2 * n] = (float) Math.cos(phase);
                iq[2 * n + 1] = (float) Math.sin(phase);
            }
            var result = new PowerSpectrum(size, WindowFunction.RECTANGULAR)
                    .analyse(new ComplexSampleBlock(iq, size, 12, 34, rate));
            int peak = size / 2 + tone;
            assertEquals(tone * rate / size, result.frequencyOffset(peak), 0);
            assertEquals(1, result.density(peak) * rate / size, 1e-7);
            assertEquals(rate / size, result.equivalentNoiseBandwidth(), 1e-12);
            assertEquals(12, result.sampleIndex());
            assertEquals(34, result.timestampNanos());
        }
    }

    @Test void hannIntegratedPowerMatchesWindowWeightedReference() {
        int size = 256;
        float[] iq = new float[size * 2];
        for (int n = 0; n < size; n++) iq[2 * n] = 0.5f;
        var result = new PowerSpectrum(size, WindowFunction.HANN)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, 1000));
        double power = 0;
        for (int n = 0; n < size; n++) power += result.density(n) * 1000 / size;
        assertEquals(0.25, power, 1e-12);
        assertEquals(1000 * 1.5 / (size - 1), result.equivalentNoiseBandwidth(), 1e-12);
    }

    @Test void rejectsInvalidSamplesAndSize() {
        assertThrows(IllegalArgumentException.class, () -> new PowerSpectrum(7, WindowFunction.HANN));
        float[] iq = new float[16];
        iq[3] = Float.NaN;
        var block = new ComplexSampleBlock(iq, 8, 0, 0, 1000);
        assertThrows(IllegalArgumentException.class, () -> new PowerSpectrum(8, WindowFunction.HANN).analyse(block));
    }
}
