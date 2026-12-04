package eu.dariolucia.jsatdecode.ui.swing;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;
import eu.dariolucia.jsatdecode.dsp.fft.ExponentialAverager;
import eu.dariolucia.jsatdecode.dsp.fft.Spectrum;
import eu.dariolucia.jsatdecode.dsp.fft.SpectrumAveragingDomain;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import eu.dariolucia.jsatdecode.api.taps.ComplexSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Deterministic checks of shared power-domain ordering and configuration. */
class SpectrumAveragingDomainTest {
    @Test void impulseAndRecoveryUseSelectedDomain() {
        for (SpectrumAveragingDomain domain : SpectrumAveragingDomain.values()) {
            var average = new ExponentialAverager(1, 0.25);
            double[] input = {1}, output = new double[1];
            Spectrum.averagePowerToDb(input, input, output, -140, average, domain);
            assertEquals(0, output[0], 1e-12);
            input[0] = 100;
            Spectrum.averagePowerToDb(input, input, output, -140, average, domain);
            assertEquals(domain == SpectrumAveragingDomain.LINEAR_POWER ? 10 * Math.log10(25.75) : 5, output[0], 1e-12);
            input[0] = 1;
            Spectrum.averagePowerToDb(input, input, output, -140, average, domain);
            assertEquals(domain == SpectrumAveragingDomain.LINEAR_POWER ? 10 * Math.log10(0.75 * 25.75 + 0.25) : 3.75, output[0], 1e-12);
            average.reset();
            input[0] = 1;
            Spectrum.averagePowerToDb(input, input, output, -140, average, domain);
            assertEquals(0, output[0], 1e-12);
        }
    }

    @Test void unityAndNoAveragingAgreeIncludingFloorAndNan() {
        for (double value : new double[]{0, 0.01, 1, 100, Double.NaN}) {
            double[] outputs = new double[2];
            for (var domain : SpectrumAveragingDomain.values()) {
                double[] input = {value}, output = new double[1];
                Spectrum.averagePowerToDb(input, input, output, -30, new ExponentialAverager(1, 1), domain);
                outputs[domain.ordinal()] = output[0];
                input[0] = value;
                Spectrum.averagePowerToDb(input, input, output, -30, null, domain);
                assertEquals(outputs[domain.ordinal()], output[0]);
            }
            assertEquals(outputs[0], outputs[1]);
        }
    }

    @Test void validatesConfiguredDomain() {
        assertEquals(SpectrumAveragingDomain.LINEAR_POWER, SpectrumSettings.read(new Configuration(Map.of())).averagingDomain());
        assertEquals(SpectrumAveragingDomain.DB_POWER, SpectrumSettings.read(new Configuration(Map.of("spectrum.averaging_domain", "DB_POWER"))).averagingDomain());
        assertThrows(ConfigurationException.class, () -> SpectrumSettings.read(new Configuration(Map.of("spectrum.averaging_domain", "db_power"))));
    }

    @Test void infinityHandlingMatchesExistingAveragerContract() {
        for (var domain : SpectrumAveragingDomain.values()) {
            double[] input = {Double.POSITIVE_INFINITY}, output = new double[1];
            Spectrum.averagePowerToDb(input, input, output, -140, null, domain);
            assertEquals(Double.POSITIVE_INFINITY, output[0]);
            input[0] = Double.POSITIVE_INFINITY;
            assertThrows(IllegalArgumentException.class,
                    () -> Spectrum.averagePowerToDb(input, input, output, -140, new ExponentialAverager(1, 0.25), domain));
        }
    }

    @Test void liveChangeWaitsForNewSnapshotAndResetsOnlySmoothing() {
        int size = 512;
        var settings = new SpectrumSettings(size, WindowFunction.RECTANGULAR, 15, 15, 0.25, -140, 80, size, Double.NaN);
        var analysis = new SpectrumAnalysis("RF", settings);
        var quiet = snapshot(size, 1, 1);
        var burst = snapshot(size, 10, 2);
        analysis.analyze(Optional.of(max -> quiet), size, 0, false);
        var linear = analysis.analyze(Optional.of(max -> burst), size, 0, false);
        assertEquals(10 * Math.log10(size * (double) size * 25.75), linear.dbAt(size / 2), 1e-8);
        assertEquals(linear.dbAt(size / 2), analysis.analyze(Optional.of(max -> burst), size, 0, false).dbAt(size / 2), 1e-8);
        analysis.averagingDomain(SpectrumAveragingDomain.DB_POWER);
        assertEquals(linear.dbAt(size / 2), analysis.analyze(Optional.of(max -> burst), size, 0, false).dbAt(size / 2), 1e-8);
        var next = snapshot(size, 1, 3);
        var seed = analysis.analyze(Optional.of(max -> next), size, 0, false);
        assertEquals(20 * Math.log10(size), seed.dbAt(size / 2), 1e-8);
        var burst2 = snapshot(size, 10, 4);
        var db = analysis.analyze(Optional.of(max -> burst2), size, 0, false);
        assertEquals(20 * Math.log10(size) + 5, db.dbAt(size / 2), 1e-8);
    }

    private static ComplexSnapshot snapshot(int size, float amplitude, long timestamp) {
        float[] iq = new float[size * 2];
        for (int i = 0; i < size; i++) iq[2 * i] = amplitude;
        return new ComplexSnapshot(iq, size, 48000, timestamp);
    }
}
