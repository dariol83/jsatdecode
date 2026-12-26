package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks independent channels, bounded history, input mapping and resets. */
class ChannelBankTest {
    @Test void invalidInputCannotPartiallyAdvanceAnyChannel() {
        var bank = new ChannelBank(8000, 2, 16384);
        long first = bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024));
        long second = bank.add(new ChannelBank.Config(-1000, 600, 4, 127, 1024));
        bank.process(new ComplexSampleBlock(new float[2048], 1024, 0, 0, 8000));
        var before = bank.statuses();
        float[] invalid = new float[2048];
        invalid[invalid.length - 1] = Float.NaN;
        assertThrows(IllegalArgumentException.class,
                () -> bank.process(new ComplexSampleBlock(invalid, 1024, 1024, 0, 8000)));
        assertEquals(before, bank.statuses());
        assertEquals(256, bank.history(first).size());
        assertEquals(256, bank.history(second).size());
        bank.process(new ComplexSampleBlock(new float[2048], 1024, 1024, 0, 8000));
        assertEquals(512, bank.history(first).size());
        assertEquals(512, bank.history(second).size());
    }

    @Test void unreliableBroadbandReferenceDoesNotFreezeAnUnrelatedChannel() {
        int size = 1024;
        double[] i = new double[size], q = new double[size];
        var noise = new java.util.Random(72041);
        for (int bin = 0; bin < size; bin++) {
            double amplitude = bin >= 128 && bin < 192 ? 8 : 1;
            i[bin] = amplitude * noise.nextGaussian();
            q[bin] = amplitude * noise.nextGaussian();
        }
        i[768] += 2000; // -2 kHz, well separated from the contaminated +1 to +1.5 kHz reference
        new eu.dariolucia.jsatdecode.dsp.fft.ComplexFft(size).inverse(i, q);
        float[] iq = new float[size * 2];
        for (int n = 0; n < size; n++) { iq[2*n] = (float) i[n]; iq[2*n+1] = (float) q[n]; }
        var psd = new PowerSpectrum(size, eu.dariolucia.jsatdecode.dsp.fft.WindowFunction.RECTANGULAR)
                .analyse(new ComplexSampleBlock(iq, size, 0, 0, 8000));
        var detection = new SpectralDetector(32, 3, 25, 1, 16).detect(psd);
        assertTrue(detection.unreliableBins() > 0);
        assertFalse(detection.coarseReferenceUnreliable());
        assertTrue(detection.regions().stream().anyMatch(r -> Math.abs(r.peakOffsetHz() + 2000) < 1));
        var tracker = new CandidateTracker(30, 1, 1, 16);
        var bank = new ChannelBank(8000, 2, 16384);
        bank.add(new ChannelBank.Config(-2000, 600, 4, 127, 1024));
        bank.add(new ChannelBank.Config(1250, 600, 4, 127, 1024));
        bank.observe(new StreamingScanner.Observation(0, 0, 0, detection, tracker.update(0, detection), 0), size);
        assertEquals(1, bank.statuses().getFirst().observedWindows(), "unrelated clean band must remain observable");
        assertEquals(1, bank.statuses().getFirst().occupiedWindows());
        assertEquals(0, bank.statuses().getLast().observedWindows(), "contaminated band must remain unknown");
    }
    @Test void occupancyAndCandidateHoldUseOnlyReliableWindowsAndNeverFollowAnotherId() {
        var bank = new ChannelBank(8000, 2, 16384);
        var cfg = new ChannelBank.Config(1000, 600, 4, 127, 1024);
        long candidateChannel = bank.add(cfg, 1, 2), manual = bank.add(cfg);
        var tracker = new CandidateTracker(2, 1, 0, 8);
        var region = new SpectralDetector.Region(1000, 1000, 8, 1, 640, 640, false, SpectralDetector.Method.LOCAL_MEDIAN);
        var detected = new SpectralDetector.Detection(java.util.List.of(region), 0, 1);
        bank.observe(new StreamingScanner.Observation(0, 0, 0, detected, tracker.update(0, detected), 0), 1024);
        assertEquals(1, bank.statuses().getFirst().observedWindows());
        assertEquals(1, bank.statuses().getFirst().occupiedWindows());
        var bad = new SpectralDetector.Detection(java.util.List.of(), 1024, 0, true);
        bank.observe(new StreamingScanner.Observation(1024, 0, 0, bad, tracker.unobserved(), 0), 1024);
        assertEquals(0, bank.statuses().getFirst().missedWindows());
        var absent = new SpectralDetector.Detection(java.util.List.of(), 0, 0);
        bank.observe(new StreamingScanner.Observation(2048, 0, 0, absent, tracker.update(2048, absent), 0), 1024);
        assertEquals(1, bank.statuses().getFirst().missedWindows());
        var otherRegion = new SpectralDetector.Region(1016, 1016, 8, 1, 642, 642, false, SpectralDetector.Method.LOCAL_MEDIAN);
        var other = new SpectralDetector.Detection(java.util.List.of(otherRegion), 0, 1);
        bank.observe(new StreamingScanner.Observation(3072, 0, 0, other, tracker.update(3072, other), 0), 1024);
        assertEquals(1, bank.statuses().size());
        assertEquals(manual, bank.statuses().getFirst().id());
        assertEquals(3, bank.statuses().getFirst().observedWindows());
        assertEquals(2, bank.statuses().getFirst().occupiedWindows());
        assertThrows(IllegalArgumentException.class, () -> bank.history(candidateChannel));
    }

    @Test void changingBandwidthChangesActualExtractedTonePower() {
        int rate = 64000, n = 16384;
        var bank = new ChannelBank(rate, 1, 131072);
        long id = bank.add(new ChannelBank.Config(0, 4000, 4, 255, 8192));
        float[] iq = new float[n * 2];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * 2000 * i / rate, b = 2 * Math.PI * 8000 * i / rate;
            iq[2*i] = (float) (Math.cos(a) + Math.cos(b));
            iq[2*i+1] = (float) (Math.sin(a) + Math.sin(b));
        }
        bank.process(new ComplexSampleBlock(iq, n, 0, 0, rate));
        double narrow = bank.statuses().getFirst().latestMeanPower();
        assertEquals(1, narrow, .03, "narrow filter rejects the 8 kHz tone");
        assertTrue(bank.reconfigureChannel(id, new ChannelBank.Config(0, 20000, 1, 127, 8192)));
        bank.process(new ComplexSampleBlock(iq, n, n, 250_000_000L, rate));
        double wide = bank.statuses().getFirst().latestMeanPower();
        assertEquals(2, wide, .03, "wide filter passes both tones");
        assertEquals(20000, bank.statuses().getFirst().config().bandwidthHz());
    }

    @Test void reconfigureKeepsIdAndCandidateBindingAndRestartsHistory() {
        var bank = new ChannelBank(8000, 2, 32768);
        long manual = bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024));
        long candidate = bank.add(new ChannelBank.Config(-1000, 600, 4, 127, 1024), 7, 3);
        // Feed some input so histories are nonempty.
        bank.process(tones(0, 2048));
        long generation = bank.statuses().stream().filter(s -> s.id() == candidate).findFirst().orElseThrow().generation();
        assertTrue(bank.reconfigureChannel(candidate, new ChannelBank.Config(-1000, 800, 4, 255, 512)));
        var statuses = bank.statuses();
        var changed = statuses.stream().filter(s -> s.id() == candidate).findFirst().orElseThrow();
        assertEquals(7, changed.candidateId(), "candidate binding must survive reconfiguration");
        assertEquals(3, changed.holdWindows());
        assertEquals(-1000, changed.config().offsetHz());
        assertEquals(800, changed.config().bandwidthHz());
        assertEquals(4, changed.config().decimation());
        assertEquals(generation + 1, changed.generation(), "reconfiguration must advance the generation");
        assertEquals(0, changed.retainedSamples(), "history must restart on reconfiguration");
        var other = statuses.stream().filter(s -> s.id() == manual).findFirst().orElseThrow();
        assertTrue(other.retainedSamples() > 0, "other channels are unaffected");
        assertFalse(bank.reconfigureChannel(999, new ChannelBank.Config(0, 600, 4, 127, 1024)));
        assertThrows(IllegalArgumentException.class,
                () -> bank.reconfigureChannel(candidate, new ChannelBank.Config(3900, 600, 4, 127, 1024)));
        // Channel still processes contiguous input after reconfiguration.
        bank.process(tones(2048, 1024));
        assertTrue(bank.statuses().stream().filter(s -> s.id() == candidate).findFirst().orElseThrow().retainedSamples() > 0);
    }

    @Test void indefiniteHoldCandidateChannelIsNeverDroppedOnSignalLoss() {
        var bank = new ChannelBank(8000, 1, 8192);
        long id = bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024), 1, 0);
        var tracker = new CandidateTracker(2, 1, 2, 8);
        var region = new SpectralDetector.Region(1000, 1000, 8, 1, 640, 640, false, SpectralDetector.Method.LOCAL_MEDIAN);
        var signal = new SpectralDetector.Detection(java.util.List.of(region), 0, 1);
        var empty = new SpectralDetector.Detection(java.util.List.of(), 0, 0);
        bank.observe(new StreamingScanner.Observation(0, 0, 0, signal, tracker.update(0, signal), 0), 1024);
        for (int window = 1; window <= 10; window++)
            bank.observe(new StreamingScanner.Observation(window * 1024L, 0, 0, empty, tracker.update(window * 1024L, empty), 0), 1024);
        assertEquals(1, bank.statuses().size(), "indefinite-hold channel must survive signal loss");
        assertEquals(id, bank.statuses().getFirst().id());
        assertEquals(0, bank.statuses().getFirst().missedWindows());
        assertEquals(11, bank.statuses().getFirst().observedWindows());
    }

    @Test void holdResetsWhenTheSameCandidateReturns() {
        var bank = new ChannelBank(8000, 1, 8192);
        long id = bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024), 1, 2);
        var tracker = new CandidateTracker(2, 1, 2, 8);
        var region = new SpectralDetector.Region(1000, 1000, 8, 1, 640, 640, false, SpectralDetector.Method.LOCAL_MEDIAN);
        var signal = new SpectralDetector.Detection(java.util.List.of(region), 0, 1);
        var empty = new SpectralDetector.Detection(java.util.List.of(), 0, 0);
        bank.observe(new StreamingScanner.Observation(0, 0, 0, signal, tracker.update(0, signal), 0), 1024);
        bank.observe(new StreamingScanner.Observation(1024, 0, 0, empty, tracker.update(1024, empty), 0), 1024);
        bank.observe(new StreamingScanner.Observation(2048, 0, 0, signal, tracker.update(2048, signal), 0), 1024);
        assertEquals(id, bank.statuses().getFirst().id());
        assertEquals(0, bank.statuses().getFirst().missedWindows());
        assertEquals(2, bank.statuses().getFirst().occupiedWindows());
        assertEquals(3, bank.statuses().getFirst().observedWindows());
    }

    @Test void truncatedDetectionsPauseOccupancyAndExpiry() {
        var bank = new ChannelBank(8000, 1, 8192);
        bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024), 1, 1);
        var tracker = new CandidateTracker(2, 1, 2, 8);
        var incomplete = new SpectralDetector.Detection(java.util.List.of(), 0, 1);
        bank.observe(new StreamingScanner.Observation(0, 0, 0, incomplete, tracker.update(0, incomplete), 0), 1024);
        assertEquals(1, bank.statuses().size());
        assertEquals(0, bank.statuses().getFirst().observedWindows());
        var empty = new SpectralDetector.Detection(java.util.List.of(), 0, 0);
        bank.observe(new StreamingScanner.Observation(1024, 0, 0, empty, tracker.update(1024, empty), 0), 1024);
        assertTrue(bank.statuses().isEmpty());
    }

    @Test void holdAdvancesOnlyForItsOwnReliablePassband() {
        var bank = new ChannelBank(8000, 2, 16384);
        bank.add(new ChannelBank.Config(-2000, 600, 4, 127, 1024), 1, 1);
        bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024), 2, 1);
        var tracker = new CandidateTracker(2, 1, 0, 8);
        var unreliable = new java.util.BitSet();
        unreliable.set(640); // +1 kHz only
        var detection = new SpectralDetector.Detection(java.util.List.of(), 1, 0, false, unreliable);
        unreliable.clear();
        detection.unreliableBinMask().clear();
        bank.observe(new StreamingScanner.Observation(0, 0, 0, detection, tracker.update(0, detection), 0), 1024);
        assertEquals(1, bank.statuses().size());
        assertEquals(2, bank.statuses().getFirst().candidateId(), "only the clean channel's hold expires");
        assertEquals(0, bank.statuses().getFirst().observedWindows());
    }
    private static ComplexSampleBlock tones(int start, int count) {
        float[] iq = new float[count * 2];
        for (int n = 0; n < count; n++) {
            double phase = 2 * Math.PI * 1000 * (start + n) / 8000;
            iq[2 * n] = (float) Math.cos(phase);
        }
        return new ComplexSampleBlock(iq, count, start, 1_000_000_000L + start * 125_000L, 8000);
    }

    @Test void extractsTwoChannelsAndBoundsTheirHistories() {
        var bank = new ChannelBank(8000, 2, 2048);
        long plus = bank.add(new ChannelBank.Config(1000, 600, 4, 127, 128));
        long minus = bank.add(new ChannelBank.Config(-1000, 600, 4, 127, 128));
        bank.process(tones(0, 4096));
        for (long id : new long[]{plus, minus}) {
            var history = bank.history(id);
            assertEquals(128, history.size());
            assertEquals(3584, history.firstInputIndex());
            assertEquals(1_448_000_000L, history.timestampNanos());
            assertEquals(2000, history.sampleRate());
            assertEquals(63, history.delayInputSamples());
            assertEquals(0, history.transientSamples());
            assertEquals(0.5, history.i(127), 0.001);
            assertEquals(0, history.q(127), 0.001);
        }
        assertTrue(bank.resetChannel(plus));
        assertEquals(0, bank.history(plus).size());
        assertEquals(1, bank.history(plus).generation());
        assertEquals(128, bank.history(minus).size());
        assertEquals(0, bank.history(minus).generation());
        bank.process(tones(4096, 100));
        assertEquals(25, bank.history(plus).size());
        assertEquals(1, bank.history(plus).generation());
        assertEquals(128, bank.history(minus).size());
        assertTrue(bank.remove(plus));
        bank.process(tones(4196, 100));
        assertEquals(1, bank.statuses().size());
        assertEquals(minus, bank.statuses().getFirst().id());
    }

    @Test void gapsResetHistoryAndStartupAndLimitsAreEnforced() {
        var bank = new ChannelBank(8000, 1, 1024);
        long id = bank.add(new ChannelBank.Config(1000, 600, 4, 127, 128));
        bank.process(tones(0, 8));
        var startup = bank.history(id);
        assertEquals(2, startup.size());
        assertEquals(2, startup.transientSamples());
        assertEquals(0, bank.statuses().getFirst().latestMeanPower());
        bank.process(tones(10, 8));
        var afterGap = bank.history(id);
        assertEquals(1, afterGap.generation());
        assertEquals(10, afterGap.firstInputIndex());
        assertEquals(2, afterGap.transientSamples());
        assertThrows(IllegalStateException.class, () -> bank.add(new ChannelBank.Config(-1000, 600, 4, 127, 1)));
        assertTrue(bank.remove(id));
        assertThrows(IllegalArgumentException.class, () -> bank.history(id));
        assertThrows(IllegalArgumentException.class, () -> bank.add(new ChannelBank.Config(1000, 600, 4, 31, 128)));
    }

    @Test void powerMeasurementExcludesFirStartupSamples() {
        var bank = new ChannelBank(8000, 1, 8192);
        bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024));
        var status = bank.process(tones(0, 256)).getFirst();
        assertEquals(32, status.validSamples());
        assertEquals(0.25, status.latestMeanPower(), 0.005);
    }

    @Test void retuningOneChannelPreservesOtherChannelAndInvalidatesItsOldHistory() {
        var bank = new ChannelBank(8000, 2, 16384);
        long first = bank.add(new ChannelBank.Config(1000, 600, 4, 127, 1024));
        long second = bank.add(new ChannelBank.Config(-1000, 600, 4, 127, 1024));
        bank.process(tones(0, 512));
        int otherSamples = bank.history(second).size();
        assertTrue(bank.retuneChannel(first, 1000));
        assertEquals(128, bank.history(first).size());
        assertEquals(0, bank.history(first).generation());
        assertThrows(IllegalArgumentException.class, () -> bank.retuneChannel(first, 3500));
        assertEquals(1000, bank.statuses().getFirst().config().offsetHz());
        assertTrue(bank.retuneChannel(first, 1500));
        assertEquals(0, bank.history(first).size());
        assertEquals(1, bank.history(first).generation());
        assertEquals(otherSamples, bank.history(second).size());
        assertEquals(0, bank.history(second).generation());
        bank.process(tones(512, 16));
        assertEquals(4, bank.history(first).transientSamples());
        assertEquals(0, bank.statuses().getFirst().latestMeanPower());
        assertFalse(bank.retuneChannel(12345, 0));
    }

    @Test void fractionalInputRateAndIrregularPartitionsPreserveSamplesAndTimestamps() {
        double rate = 8000.5;
        int samples = 16384, origin = 100;
        long startTime = 1_000_000_000L;
        float[] iq = new float[samples * 2];
        for (int n = 0; n < samples; n++) {
            double phase = 2 * Math.PI * 1125 * n / rate;
            iq[2 * n] = (float) Math.cos(phase); iq[2 * n + 1] = (float) Math.sin(phase);
        }
        var config = new ChannelBank.Config(1000, 600, 4, 127, 1024);
        var whole = new ChannelBank(rate, 1, 8192);
        long wholeId = whole.add(config);
        whole.process(new ComplexSampleBlock(iq, samples, origin, startTime, rate));
        var split = new ChannelBank(rate, 1, 8192);
        long splitId = split.add(config);
        for (int start = 0; start < samples;) {
            int count = Math.min(137, samples - start);
            float[] part = java.util.Arrays.copyOfRange(iq, 2 * start, 2 * (start + count));
            split.process(new ComplexSampleBlock(part, count, origin + start,
                    startTime + Math.round(start * 1e9 / rate), rate));
            start += count;
        }
        var expected = whole.history(wholeId);
        var actual = split.history(splitId);
        assertEquals(1024, actual.size());
        assertEquals(origin + (4096 - 1024) * 4L, actual.firstInputIndex());
        assertEquals(startTime + Math.round((actual.firstInputIndex() - origin) * 1e9 / rate), actual.timestampNanos());
        assertEquals(rate / 4, actual.sampleRate());
        assertEquals(expected.firstInputIndex(), actual.firstInputIndex());
        assertEquals(expected.timestampNanos(), actual.timestampNanos());
        for (int n = 0; n < actual.size(); n++) {
            assertEquals(expected.i(n), actual.i(n), 0);
            assertEquals(expected.q(n), actual.q(n), 0);
        }
    }
}
