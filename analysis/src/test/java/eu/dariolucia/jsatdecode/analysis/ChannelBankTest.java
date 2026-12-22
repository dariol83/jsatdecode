package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks independent channels, bounded history, input mapping and resets. */
class ChannelBankTest {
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
