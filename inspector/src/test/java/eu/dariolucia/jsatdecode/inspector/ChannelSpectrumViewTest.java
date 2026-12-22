package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelSpectrum;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies relative channel frequency, power conversion and immutable spectrum ownership. */
class ChannelSpectrumViewTest {
    @Test void presentsRelativeFrequencyAndPowerWithoutRetainingInputArray() {
        double[] power = new double[1024];
        power[576] = 0.25;
        var spectrum = new ChannelSpectrum(7, 4000, 123, 2, 2000, WindowFunction.HANN, power);
        power[576] = 1;
        var frame = ChannelSpectrumView.frame(spectrum);
        assertFalse(frame.absoluteFrequency());
        assertEquals(125, frame.frequencyAtColumn(576));
        assertEquals(10 * Math.log10(0.25), frame.dbAt(576), 1e-12);
        assertEquals(0.25, spectrum.power(576));
        assertNull(ChannelSpectrumView.frame(null));
        power[20] = Double.NaN;
        assertThrows(IllegalArgumentException.class,
                () -> new ChannelSpectrum(7, 0, 0, 0, 2000, WindowFunction.HANN, power));
    }
}
