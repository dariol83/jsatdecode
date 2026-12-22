package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelSpectrum;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumFrame;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumSettings;

/** Converts bounded, immutable channel observations into relative-frequency display frames. */
final class ChannelSpectrumView {
    private ChannelSpectrumView() { }

    static SpectrumFrame frame(ChannelSpectrum spectrum) {
        if (spectrum == null) return null;
        var settings = new SpectrumSettings(spectrum.size(), spectrum.window(), 4, 4, 1,
                -160, 20, spectrum.size(), Double.NaN);
        double[] db = new double[spectrum.size()];
        for (int bin = 0; bin < db.length; bin++) db[bin] = 10 * Math.log10(Math.max(1e-20, spectrum.power(bin)));
        return new SpectrumFrame("Selected channel", SpectrumFrame.State.READY, settings,
                spectrum.sampleRate(), 0, false, spectrum.timestampNanos(), db);
    }
}
