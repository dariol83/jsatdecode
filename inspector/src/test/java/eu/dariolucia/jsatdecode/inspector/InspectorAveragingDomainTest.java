package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.dsp.fft.SpectrumAveragingDomain;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumFrame;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies legacy and new Inspector preference compatibility. */
class InspectorAveragingDomainTest {
    @Test void roundTripAndInvalidValues(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.properties");
        var preferences = new InspectorPreferences(file);
        Files.writeString(file, "gain=55\n");
        assertEquals(SpectrumAveragingDomain.LINEAR_POWER, preferences.load().averagingDomain());
        Files.writeString(file, "gain=55\nfft_averaging_domain=DB_POWER\n");
        var settings = preferences.load();
        assertEquals(55, settings.gain());
        assertEquals(SpectrumAveragingDomain.DB_POWER, settings.averagingDomain());
        preferences.save(settings);
        assertEquals(settings, preferences.load());
        Files.writeString(file, "fft_averaging_domain=db_power\n");
        assertEquals(InspectorSettings.defaults(), preferences.load());
    }

    @Test void liveChangeKeepsFrameAndSeedsNextObservation() throws Exception {
        var defaults = InspectorSettings.defaults();
        var linear = settings(defaults, SpectrumAveragingDomain.LINEAR_POWER);
        var db = settings(defaults, SpectrumAveragingDomain.DB_POWER);
        try (var analysis = new InspectorAnalysis(linear)) {
            analysis.start();
            analysis.accept(samples(1, 1, linear.effectiveSampleRate()));
            await(analysis, 1);
            analysis.accept(samples(10, 2, linear.effectiveSampleRate()));
            var before = await(analysis, 2);
            assertEquals(10 * Math.log10(1024.0 * 1024 * 25.75), before.dbAt(512), 1e-6);
            analysis.updateSettings(db);
            Thread.sleep(100);
            assertEquals(before.dbAt(512), analysis.latest().dbAt(512), 0);
            analysis.accept(samples(1, 3, linear.effectiveSampleRate()));
            assertEquals(20 * Math.log10(1024), await(analysis, 3).dbAt(512), 1e-6);
            analysis.accept(samples(10, 4, linear.effectiveSampleRate()));
            assertEquals(20 * Math.log10(1024) + 5, await(analysis, 4).dbAt(512), 1e-6);
        }
    }

    private static InspectorSettings settings(InspectorSettings d, SpectrumAveragingDomain domain) {
        return new InspectorSettings(d.ipAddress(), d.frequencyHz(), d.bandwidth(), d.sampleRate(), d.decimation(), d.gain(),
                d.rxBufferSamples(), d.minDb(), d.maxDb(), WindowFunction.RECTANGULAR, 30, 1024, 2, d.waterfallRate(),
                d.storageFolder(), d.storageFormat(), d.sidebarCollapsed(), d.windowWidth(), d.windowHeight(), d.source(), domain);
    }

    private static ComplexSampleBlock samples(float amplitude, long timestamp, double rate) {
        float[] iq = new float[2048];
        for (int i = 0; i < 1024; i++) iq[2 * i] = amplitude;
        return new ComplexSampleBlock(iq, 1024, (timestamp - 1) * 1024, timestamp, rate);
    }

    private static SpectrumFrame await(InspectorAnalysis analysis, long timestamp) throws InterruptedException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        SpectrumFrame frame;
        while ((frame = analysis.latest()).timestampNanos() != timestamp && System.nanoTime() < deadline) Thread.sleep(5);
        assertEquals(timestamp, frame.timestampNanos());
        return frame;
    }
}
