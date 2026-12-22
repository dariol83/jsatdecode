package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import java.time.Duration;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the public scanner provider with bounded synthetic IQ input. */
class StandardScannerFactoryTest {
    @Test void createsSessionAndReportsRelativeTone() {
        var factory = new StandardScannerFactory();
        assertEquals(SignalScannerFactory.SPI_VERSION, factory.descriptor().spiVersion());
        int samples = 8192;
        float[] iq = new float[samples * 2];
        var random = new Random(4302);
        for (int n = 0; n < samples; n++) {
            double phase = 2 * Math.PI * 120 * n / 4096;
            iq[2 * n] = (float) (Math.cos(phase) + 0.02 * random.nextGaussian());
            iq[2 * n + 1] = (float) (Math.sin(phase) + 0.02 * random.nextGaussian());
        }
        try (var session = factory.open(8192)) {
            assertTrue(session.offer(new ComplexSampleBlock(iq, samples, 0, 0, 8192)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.latest() == null && session.failure() == null) Thread.sleep(5);
            });
            assertNull(session.failure());
            var snapshot = session.latest();
            assertEquals(4096, snapshot.firstSample());
            assertEquals(1, snapshot.candidates().size());
            assertEquals(240, snapshot.candidates().getFirst().peakOffsetHz(), 2);
            assertEquals("NEW", snapshot.candidates().getFirst().status());
            assertEquals(2, snapshot.candidates().getFirst().evidence().observedWindows());
            assertEquals(2, snapshot.candidates().getFirst().evidence().detectedWindows());
        }
        assertThrows(IllegalArgumentException.class, () -> factory.open(Double.NaN));
        try (var session = factory.open(8192)) {
            int oversized = 131073;
            assertFalse(session.offer(new ComplexSampleBlock(new float[oversized * 2], oversized, 0, 0, 8192)));
            assertEquals(1, session.dropCounts().total());
            assertEquals(1, session.dropCounts().budgetOrSize());
        }
    }

    @Test void channelsContinueIndependentlyWhileScannerIsOff() {
        try (var session = new StandardScannerFactory().open(8000)) {
            session.setScanning(false);
            long first = session.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 128));
            long second = session.openChannel(new SignalScannerFactory.ChannelRequest(-1000, 600, 4, 127, 128));
            float[] iq = new float[8192];
            for (int n = 0; n < 4096; n++) iq[2 * n] = (float) Math.cos(2 * Math.PI * 1000 * n / 8000);
            assertTrue(session.offer(new ComplexSampleBlock(iq, 4096, 0, 0, 8000)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.channels().stream().anyMatch(c -> c.retainedSamples() < 128) && session.failure() == null)
                    Thread.sleep(5);
            });
            assertNull(session.failure());
            assertNull(session.latest());
            assertEquals(2, session.channels().size());
            var history = session.channelData(first);
            assertEquals(128, history.size());
            assertEquals(3584, history.firstInputIndex());
            assertEquals(0.5, history.i(127), 0.001);
            assertTrue(session.resetChannel(first));
            assertEquals(0, session.channelData(first).size());
            assertEquals(1, session.channels().getFirst().generation());
            assertEquals(0, session.channels().getLast().generation());
            assertEquals(128, session.channelData(second).size());
            assertTrue(session.closeChannel(first));
            assertEquals(second, session.channels().getFirst().id());
            session.setScanning(true);
            assertTrue(session.offer(new ComplexSampleBlock(iq, 4096, 4096, 512_000_000L, 8000)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.latest() == null && session.failure() == null) Thread.sleep(5);
            });
            assertNull(session.failure());
            assertEquals(1, session.channels().size());
        }
    }

    @Test void channelSpectrumUsesValidExtractedSamplesAndDiscardsOldGeneration() {
        try (var session = new StandardScannerFactory().open(8000)) {
            session.setScanning(false);
            long id = session.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 2048));
            session.monitorChannel(id);
            assertNull(session.latestChannelSpectrum());
            int count = 8192;
            float[] iq = new float[count * 2];
            for (int n = 0; n < count; n++) {
                double phase = 2 * Math.PI * 1125 * n / 8000;
                iq[2 * n] = (float) Math.cos(phase); iq[2 * n + 1] = (float) Math.sin(phase);
            }
            assertTrue(session.offer(new ComplexSampleBlock(iq, count, 0, 0, 8000)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.latestChannelSpectrum() == null && session.failure() == null) Thread.sleep(5);
            });
            assertNull(session.failure());
            var spectrum = session.latestChannelSpectrum();
            assertEquals(id, spectrum.channelId());
            assertEquals(1024, spectrum.size());
            assertEquals(4096, spectrum.firstInputIndex());
            assertEquals(2000, spectrum.sampleRate());
            int peak = 0;
            double integrated = 0;
            for (int bin = 0; bin < spectrum.size(); bin++) {
                if (spectrum.power(bin) > spectrum.power(peak)) peak = bin;
                integrated += spectrum.power(bin);
            }
            assertEquals(125, (peak - spectrum.size() / 2.0) * spectrum.sampleRate() / spectrum.size(), 2);
            assertEquals(1, integrated, 0.01);
            assertTrue(session.offer(new ComplexSampleBlock(new float[256], 128, 9000, 0, 8000)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.channels().getFirst().generation() == 0 && session.failure() == null) Thread.sleep(5);
            });
            assertNull(session.failure());
            assertNull(session.latestChannelSpectrum());
            session.monitorChannel(-1);
            assertNull(session.latestChannelSpectrum());
        }
    }

    @Test void configurableOverlapKeepsFrequencyBoundsInCorrectCoordinates() {
        var settings = new SignalScannerFactory.ScannerSettings(8192, 4096, 25, 1, 2, 4, 64,
                java.util.List.of(new SignalScannerFactory.FrequencyMask(110, 130, "suspect")), 0.5);
        int count = 16384;
        float[] iq = new float[count * 2];
        var random = new Random(4302);
        for (int n = 0; n < count; n++) {
            double phase = 2 * Math.PI * 120 * n / 8192;
            iq[2 * n] = (float) (Math.cos(phase) + 0.02 * random.nextGaussian());
            iq[2 * n + 1] = (float) (Math.sin(phase) + 0.02 * random.nextGaussian());
        }
        try (var session = new StandardScannerFactory().open(8192, settings)) {
            assertTrue(session.offer(new ComplexSampleBlock(iq, count, 0, 0, 8192)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.latest() == null && session.failure() == null) Thread.sleep(5);
            });
            assertNull(session.failure());
            var snapshot = session.latest();
            assertEquals(8192, snapshot.firstSample());
            assertEquals(8192, snapshot.inputLevel().samplesExamined());
            assertEquals(8192, snapshot.inputLevel().samplesAtOrAbove());
            assertEquals(0.5, snapshot.inputLevel().threshold());
            var candidate = snapshot.candidates().getFirst();
            assertEquals(120, candidate.peakOffsetHz(), 1);
            assertTrue(candidate.lowerOffsetHz() <= 120 && candidate.upperOffsetHz() >= 120);
            assertEquals(java.util.List.of("suspect"), candidate.suspectMasks());
        }
        assertThrows(IllegalArgumentException.class,
                () -> new SignalScannerFactory.ScannerSettings(8192, 2048, 25, 1, 2, 4, 64));
        var outside = new SignalScannerFactory.ScannerSettings(8192, 4096, 25, 1, 2, 4, 64,
                java.util.List.of(new SignalScannerFactory.FrequencyMask(4000, 5000, "outside")));
        assertThrows(IllegalArgumentException.class, () -> new StandardScannerFactory().open(8192, outside));
    }
}
