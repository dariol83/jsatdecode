package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import java.time.Duration;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the public scanner provider with bounded synthetic IQ input. */
class StandardScannerFactoryTest {
    @Test void simultaneousSessionsKeepEpochsAndChannelLifecyclesIndependent() {
        int size = 4096, rate = 8192;
        var settings = new SignalScannerFactory.ScannerSettings(size, size, 25, 1, 1, 1, 16);
        try (var first = new StandardScannerFactory().open(rate, settings);
             var second = new StandardScannerFactory().open(rate, settings)) {
            long firstChannel = first.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 1024));
            long secondChannel = second.openChannel(new SignalScannerFactory.ChannelRequest(-1000, 600, 4, 127, 1024));
            assertTrue(first.offer(noisyTone(size, rate, 0, 1000, 318)));
            assertTrue(second.offer(noisyTone(size, rate, 0, -1000, 319)));
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                while ((first.latest() == null || second.latest() == null) && first.failure() == null && second.failure() == null) Thread.sleep(5);
            });
            assertNull(first.failure()); assertNull(second.failure());
            assertTrue(first.latest().candidates().stream().anyMatch(c -> Math.abs(c.peakOffsetHz() - 1000) < 3));
            assertTrue(second.latest().candidates().stream().anyMatch(c -> Math.abs(c.peakOffsetHz() + 1000) < 3));
            long firstGeneration = first.latest().generation();
            long secondGeneration = second.latest().generation();
            first.setScanning(false);
            assertTrue(first.offer(noisyTone(size, rate, size, 1000, 320)));
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                while (first.load().processedBlocks() < 2 && first.failure() == null) Thread.sleep(5);
            });
            assertNull(first.latest(), "disabled scanner must not expose old results");
            assertNotNull(first.channelData(firstChannel));
            first.setScanning(true);
            assertTrue(first.offer(noisyTone(size, rate, 2 * size, 1000, 321)));
            assertTrue(second.offer(noisyTone(size, rate, size, -1000, 322)));
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                while ((first.latest() == null || first.latest().firstSample() < 2L * size
                        || second.latest().firstSample() < size) && first.failure() == null && second.failure() == null) Thread.sleep(5);
            });
            assertNull(first.failure()); assertNull(second.failure());
            assertTrue(first.latest().generation() > firstGeneration);
            assertEquals(secondGeneration, second.latest().generation());
            assertTrue(first.closeChannel(firstChannel));
            assertTrue(first.channels().isEmpty());
            assertEquals(secondChannel, second.channels().getFirst().id());
            first.close();
            assertTrue(second.offer(noisyTone(size, rate, 2 * size, -1000, 323)));
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                while (second.latest().firstSample() < 2L * size && second.failure() == null) Thread.sleep(5);
            });
            assertNull(second.failure());
            assertTrue(second.latest().candidates().stream().anyMatch(c -> Math.abs(c.peakOffsetHz() + 1000) < 3));
        }
    }

    @Test void streamedBlocksPreserveContinuityAndReportOverflow() {
        int size=4096, rate=8192;
        var settings=new SignalScannerFactory.ScannerSettings(size,size,25,1,1,1,16);
        try(var session=new StandardScannerFactory().open(rate,settings)) {
            session.setScanning(false);
            long id=session.openChannel(new SignalScannerFactory.ChannelRequest(1000,600,4,127,1024));
            try(var stream=session.subscribeChannel(id)) {
                assertThrows(IllegalStateException.class,()->session.subscribeChannel(id));
                assertTrue(session.offer(noisyTone(size,rate,0,1000,501)));
                assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(session.load().processedBlocks()<1 && session.failure()==null)Thread.sleep(2);});
                var first=stream.poll();assertNotNull(first);assertEquals(1024,first.size());
                assertEquals(0,first.firstInputIndex());assertEquals(0,first.timestampNanos());
                assertEquals(2048,first.sampleRate());assertEquals(4,first.decimation());
                var history=session.channelData(id);assertEquals(history.generation(),first.generation());
                assertEquals(history.i(1000),first.i(1000),1e-6);
                for(int n=1;n<=20;n++) {
                    assertTrue(session.offer(noisyTone(size,rate,(long)n*size,1000,501+n)));
                    final int expected=n+1;
                    assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(session.load().processedBlocks()<expected && session.failure()==null)Thread.sleep(1);});
                }
                assertNull(session.failure());assertEquals(4,stream.droppedBlocks());
                int received=0;while(stream.poll()!=null)received++;assertEquals(16,received);
                assertTrue(session.offer(noisyTone(size,rate,21L*size,1000,600)));
                assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(session.load().processedBlocks()<22 && session.failure()==null)Thread.sleep(1);});
                var resumed=stream.poll();assertNotNull(resumed);assertEquals(21L*size,resumed.firstInputIndex());
                assertTrue(session.retuneChannel(id,-1000));
                assertTrue(session.offer(noisyTone(size,rate,22L*size,-1000,601)));
                assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(session.load().processedBlocks()<23 && session.failure()==null)Thread.sleep(1);});
                var retuned=stream.poll();assertNotNull(retuned);assertTrue(retuned.generation()>first.generation());
                assertTrue(session.closeChannel(id));assertTrue(stream.isClosed());assertNull(stream.poll());
            }
        }
    }

    private static ComplexSampleBlock noisyTone(int size, int rate, long first, int frequency, long seed) {
        float[] iq = new float[size * 2];
        var random = new Random(seed);
        for (int n = 0; n < size; n++) {
            double phase = 2 * Math.PI * frequency * (first + n) / rate;
            iq[2*n] = (float) (Math.cos(phase) + 0.02 * random.nextGaussian());
            iq[2*n+1] = (float) (Math.sin(phase) + 0.02 * random.nextGaussian());
        }
        return new ComplexSampleBlock(iq, size, first, Math.round(first * 1e9 / rate), rate);
    }

    @Test void repeatedStartRetuneStopCyclesReleaseScannerWorkers() {
        int size = 4096, rate = 8192;
        var settings = new SignalScannerFactory.ScannerSettings(size, size, 25, 1, 1, 1, 16);
        long baselineWorkers = scannerWorkers();
        for (int cycle = 0; cycle < 16; cycle++) {
            try (var session = new StandardScannerFactory().open(rate, settings)) {
                session.setScanning(false);
                long id = session.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 1024));
                assertTrue(session.offer(noisyTone(size, rate, 0, 1000, 41000 + cycle)));
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (session.load().processedBlocks() < 1 && session.failure() == null) Thread.sleep(5);
                });
                assertNull(session.failure());
                assertTrue(session.retuneChannel(id, -1000));
                session.setScanning(true);
                assertTrue(session.offer(noisyTone(size, rate, size, -1000, 42000 + cycle)));
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (session.latest() == null && session.failure() == null) Thread.sleep(5);
                });
                assertNull(session.failure());
                assertTrue(session.latest().candidates().stream().anyMatch(c -> Math.abs(c.peakOffsetHz() + 1000) < 3));
            }
        }
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            while (scannerWorkers() > baselineWorkers) Thread.sleep(5);
        });
    }

    private static long scannerWorkers() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.isAlive() && t.getName().equals("signal-scanner")).count();
    }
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
            assertNotNull(snapshot.candidates().getFirst().peakToLocalMedianDb());
            assertNotNull(snapshot.candidates().getFirst().excessToLocalMedianDb());
            assertTrue(snapshot.candidates().getFirst().peakToLocalMedianDb() > 25);
            Double snr = snapshot.candidates().getFirst().estimatedSnrAssumingGaussianNoiseDb();
            assertNotNull(snr);
            assertTrue(snr > 50 && snr < 75, "Gaussian-model threshold-band SNR: " + snr);
        }
        assertThrows(IllegalArgumentException.class, () -> factory.open(Double.NaN));
        try (var session = factory.open(8192)) {
            int oversized = 131073;
            assertFalse(session.offer(new ComplexSampleBlock(new float[oversized * 2], oversized, 0, 0, 8192)));
            assertEquals(1, session.dropCounts().total());
            assertEquals(1, session.dropCounts().budgetOrSize());
        }
    }

    @Test void suspectBroadReferenceIsExposedWithoutSnr() {
        int size = 4096;
        double[] i = new double[size], q = new double[size];
        Random random = new Random(77201);
        for (int bin = 0; bin < size; bin++) {
            double scale = bin >= 128 && bin < 768 ? 8 : 1;
            i[bin] = scale * random.nextGaussian(); q[bin] = scale * random.nextGaussian();
        }
        i[400] += 20000;
        new eu.dariolucia.jsatdecode.dsp.fft.ComplexFft(size).inverse(i, q);
        float[] iq = new float[size * 2];
        for (int n = 0; n < size; n++) { iq[2*n] = (float)i[n]; iq[2*n+1] = (float)q[n]; }
        var settings = new SignalScannerFactory.ScannerSettings(size, size, 25, 1, 1, 1, 32);
        try (var session = new StandardScannerFactory().open(size, settings)) {
            assertTrue(session.offer(new ComplexSampleBlock(iq, size, 0, 0, size)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.latest() == null && session.failure() == null) Thread.sleep(5);
            });
            assertNull(session.failure());
            var candidate = session.latest().candidates().stream().filter(c -> c.method().equals("LOCAL_MEDIAN")
                    && Math.abs(c.peakOffsetHz() - 400) < 1).findFirst().orElseThrow();
            assertTrue(candidate.qualityFlags().contains("NOISE_REFERENCE_SUSPECT"));
            assertNull(candidate.peakToLocalMedianDb());
            assertNull(candidate.estimatedSnrAssumingGaussianNoiseDb());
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

    @Test void syntheticCandidateChannelTracksOccupancyAndExpires() {
        int size = 4096, rate = 8000;
        var settings = new SignalScannerFactory.ScannerSettings(size, size, 25, 1, 1, 2, 32);
        var random = new Random(9517);
        try (var session = new StandardScannerFactory().open(rate, settings)) {
            for (int window = 0; window < 4; window++) {
                if (window == 1) {
                    var candidate = session.latest().candidates().stream()
                            .filter(c -> c.method().equals("LOCAL_MEDIAN") && Math.abs(c.peakOffsetHz() - 1000) < 3)
                            .findFirst().orElseThrow();
                    session.openCandidateChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 1024), candidate.id(), 2);
                }
                float[] iq = new float[size * 2];
                for (int n = 0; n < size; n++) {
                    double phase = 2 * Math.PI * 1000 * (window * size + n) / rate;
                    iq[2 * n] = (float) (0.03 * random.nextGaussian() + (window < 2 ? Math.cos(phase) : 0));
                    iq[2 * n + 1] = (float) (0.03 * random.nextGaussian() + (window < 2 ? Math.sin(phase) : 0));
                }
                assertTrue(session.offer(new ComplexSampleBlock(iq, size, (long) window * size,
                        Math.round(window * size * 1e9 / rate), rate)));
                long expected = (long) window * size;
                assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                    while ((session.latest() == null || session.latest().firstSample() < expected) && session.failure() == null) Thread.sleep(5);
                });
                assertNull(session.failure());
                if (window == 1) {
                    assertEquals(1, session.channels().getFirst().observedWindows());
                    assertEquals(1.0, session.channels().getFirst().sampledOccupancy());
                } else if (window == 2) {
                    assertEquals(0.5, session.channels().getFirst().sampledOccupancy());
                }
            }
            assertTrue(session.channels().isEmpty());
        }
    }

    @Test void retuneUpdatesOneChannelAndRejectsOutOfSpanWithoutChangingIt() {
        try (var session = new StandardScannerFactory().open(8000)) {
            session.setScanning(false);
            long first = session.openChannel(new SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 128));
            long second = session.openChannel(new SignalScannerFactory.ChannelRequest(-1000, 600, 4, 127, 128));
            assertTrue(session.offer(new ComplexSampleBlock(new float[2048], 1024, 0, 0, 8000)));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (session.channels().stream().anyMatch(c -> c.retainedSamples() == 0) && session.failure() == null) Thread.sleep(5);
            });
            assertTrue(session.retuneChannel(first, 1500));
            assertEquals(1500, session.channels().getFirst().request().offsetHz());
            assertEquals(1, session.channels().getFirst().generation());
            assertEquals(0, session.channelData(first).size());
            assertEquals(128, session.channelData(second).size());
            assertThrows(IllegalArgumentException.class, () -> session.retuneChannel(first, 3500));
            assertEquals(1500, session.channels().getFirst().request().offsetHz());
            assertFalse(session.retuneChannel(12345, 0));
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
