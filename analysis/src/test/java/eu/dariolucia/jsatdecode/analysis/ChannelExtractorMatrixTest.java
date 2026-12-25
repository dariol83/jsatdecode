package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Broader deterministic P1-G04 channel-extraction matrix: additional decimation
 * factors with alias rejection, varied block partitions and parameter validation.
 * Finite configurations; not a bound for every supported parameter combination.
 */
class ChannelExtractorMatrixTest {

    private static ComplexSampleBlock tone(int start, int count, double frequency) {
        float[] iq = new float[count * 2];
        for (int n = 0; n < count; n++) {
            double phase = 2 * Math.PI * frequency * (start + n) / 8000;
            iq[2 * n] = (float) Math.cos(phase);
            iq[2 * n + 1] = (float) Math.sin(phase);
        }
        return new ComplexSampleBlock(iq, count, start, 0, 8000);
    }

    @Test void factors16And32RejectTonesThatWouldAliasIntoPassband() {
        double maximumAlias = 0, maximumPassError = 0;
        for (int factor : new int[]{16, 32}) {
            double outputRate = 8000.0 / factor;
            double cutoff = outputRate * 0.30;
            int taps = 64 * factor + 1;
            for (int offset : new int[]{-1000, 1000}) {
                double wanted = outputRate * 0.10;
                var pass = new ChannelExtractor(8000, offset, factor, cutoff, taps)
                        .process(tone(0, 8192, offset + wanted));
                var alias = new ChannelExtractor(8000, offset, factor, cutoff, taps)
                        .process(tone(0, 8192, offset + outputRate - wanted));
                double passPower = 0, aliasPower = 0;
                int first = Math.max(pass.transientSamples(), alias.transientSamples());
                for (int n = first; n < pass.size(); n++) {
                    passPower += pass.i(n) * pass.i(n) + pass.q(n) * pass.q(n);
                    aliasPower += alias.i(n) * alias.i(n) + alias.q(n) * alias.q(n);
                }
                passPower /= pass.size() - first;
                aliasPower /= alias.size() - first;
                maximumPassError = Math.max(maximumPassError, Math.abs(1 - passPower));
                maximumAlias = Math.max(maximumAlias, aliasPower);
                assertEquals(1, passPower, 0.06, "factor " + factor + " offset " + offset);
                assertTrue(aliasPower < 1e-6, "alias factor " + factor + " offset " + offset + ": " + aliasPower);
            }
        }
        System.out.printf(Locale.ROOT, "Alias matrix factors 16/32: max pass power error=%.9g, max aliased power=%.9g%n",
                maximumPassError, maximumAlias);
    }

    @Test void variedBlockPartitionsMatchWholeBlockOutputExactly() {
        int[] partitionSizes = {1, 2, 7, 37, 63, 64, 333};
        for (int offset : new int[]{-1500, 1500}) {
            var whole = new ChannelExtractor(8000, offset, 4, 600, 127)
                    .process(tone(0, 4096, offset));
            var stream = new ChannelExtractor(8000, offset, 4, 600, 127);
            var actual = new ArrayList<Float>();
            int start = 0, index = 0;
            while (start < 4096) {
                int count = Math.min(partitionSizes[index++ % partitionSizes.length], 4096 - start);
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
        }
    }

    @Test void invalidExtractorParametersAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(0, 0, 4, 600, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, Double.NaN, 4, 600, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 0, 600, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 65, 600, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 4, 0, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 4, Double.NaN, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 4, 2000, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 4, 600, 30));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 4, 600, 128));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 0, 4, 600, 4097));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, 3500, 4, 600, 127));
        assertThrows(IllegalArgumentException.class, () -> new ChannelExtractor(8000, -3500, 4, 600, 127));
    }
}
