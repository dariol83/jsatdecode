package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

/** Validates streaming mixer sign, decimation continuity and filter rejection. */
class ChannelExtractorTest {
    private static ComplexSampleBlock tone(int start, int count, double frequency) {
        float[] iq = new float[count * 2];
        for (int n = 0; n < count; n++) {
            double phase = 2 * Math.PI * frequency * (start + n) / 8000;
            iq[2 * n] = (float) Math.cos(phase);
            iq[2 * n + 1] = (float) Math.sin(phase);
        }
        return new ComplexSampleBlock(iq, count, start, 0, 8000);
    }

    @Test void partitionedBlocksMatchAndMixEitherSignToDc() {
        for (int offset : new int[]{-1500, 1500}) {
            var whole = new ChannelExtractor(8000, offset, 4, 600, 127)
                    .process(tone(0, 4096, offset));
            var stream = new ChannelExtractor(8000, offset, 4, 600, 127);
            var actual = new ArrayList<Float>();
            for (int start = 0; start < 4096;) {
                int count = Math.min(37, 4096 - start);
                var part = stream.process(tone(start, count, offset));
                for (int i = 0; i < part.size(); i++) {
                    assertEquals(whole.firstInputIndex() + actual.size() * 4L, part.firstInputIndex() + i * 4L);
                    actual.add(part.i(i));
                    assertEquals(whole.q(actual.size() - 1), part.q(i), 0);
                }
                start += count;
            }
            assertEquals(whole.size(), actual.size());
            for (int i = 0; i < whole.size(); i++) assertEquals(whole.i(i), actual.get(i), 0);
            assertEquals(1, whole.i(whole.size() - 1), 1e-6);
            assertEquals(0, whole.q(whole.size() - 1), 1e-6);
            assertEquals(63, whole.groupDelayInputSamples());
            assertEquals(32, whole.transientSamples());
            assertEquals(2000, whole.sampleRate());
        }
    }

    @Test void rejectsAliasingToneForDeclaredTestFilter() {
        var result = new ChannelExtractor(8000, 0, 4, 600, 127).process(tone(0, 4096, 1600));
        double power = 0;
        for (int i = 100; i < result.size(); i++) power += result.i(i) * result.i(i) + result.q(i) * result.q(i);
        assertTrue(power / (result.size() - 100) < 1e-6, "stopband power must be below -60 dB");
    }

    @Test void rejectsGapsUntilReset() {
        var extractor = new ChannelExtractor(8000, 1000, 4, 600, 127);
        extractor.process(tone(0, 100, 1000));
        assertThrows(IllegalArgumentException.class, () -> extractor.process(tone(101, 100, 1000)));
        extractor.reset();
        assertEquals(101, extractor.process(tone(101, 100, 1000)).firstInputIndex());
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 4, 1000, 127));
    }

    @Test void passbandPhaseAndStopbandAgreeWithToneReference() {
        double maximumPassError = 0, maximumStopPower = 0;
        for (int delta : new int[]{-200, -100, 0, 100, 200}) {
            var result = new ChannelExtractor(8000, 1000, 4, 600, 127).process(tone(0, 4096, 1000 + delta));
            for (int n = 64; n < result.size(); n++) {
                double phase = 2 * Math.PI * delta * (n * 4 - 63) / 8000;
                maximumPassError = Math.max(maximumPassError,
                        Math.hypot(result.i(n) - Math.cos(phase), result.q(n) - Math.sin(phase)));
            }
        }
        for (int frequency : new int[]{-3000, -1600, -1000, 1000, 1600, 3000}) {
            var result = new ChannelExtractor(8000, 0, 4, 600, 127).process(tone(0, 4096, frequency));
            double power = 0;
            for (int n = 64; n < result.size(); n++) power += result.i(n) * result.i(n) + result.q(n) * result.q(n);
            maximumStopPower = Math.max(maximumStopPower, power / (result.size() - 64));
        }
        System.out.printf(java.util.Locale.ROOT, "Channel fixture max pass complex error=%.9g, max stop power=%.9g%n",
                maximumPassError, maximumStopPower);
        assertTrue(maximumPassError < 0.001, "Passband tone amplitude and group-delay phase");
        assertTrue(maximumStopPower < 1e-6, "Sampled stopband tones below -60 dB power");
    }

    @Test void oscillatorRemainsStableAcrossLongPartitionedInput() {
        var extractor = new ChannelExtractor(8000, 1234, 4, 600, 127);
        double maximumError = 0;
        for (int start = 0; start < 524288; start += 4096) {
            var result = extractor.process(tone(start, 4096, 1234));
            if (start >= 4096) {
                for (int n = 0; n < result.size(); n++)
                    maximumError = Math.max(maximumError, Math.hypot(result.i(n) - 1, result.q(n)));
            }
        }
        assertTrue(maximumError < 1e-5, "NCO drift exceeded tolerance: " + maximumError);
    }
}
