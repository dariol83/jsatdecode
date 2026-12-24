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

    @Test void symmetricRingMatchesIndependentDirectConvolutionOnComplexNoise() {
        int taps = 127, factor = 4, count = 2048;
        double rate = 8000, offset = -1200, cutoff = 600;
        double[] h = new double[taps];
        double sum = 0;
        for (int k = 0; k < taps; k++) {
            int d = k - taps / 2;
            double sinc = d == 0 ? 2 * cutoff / rate : Math.sin(2 * Math.PI * cutoff / rate * d) / (Math.PI * d);
            h[k] = sinc * (0.42 - 0.5 * Math.cos(2 * Math.PI * k / (taps - 1))
                    + 0.08 * Math.cos(4 * Math.PI * k / (taps - 1)));
            sum += h[k];
        }
        for (int k = 0; k < taps; k++) h[k] /= sum;
        var random = new java.util.Random(97114);
        float[] iq = new float[count * 2];
        for (int n = 0; n < iq.length; n++) iq[n] = (float) (0.3 * random.nextGaussian());
        var output = new ChannelExtractor(rate, offset, factor, cutoff, taps)
                .process(new ComplexSampleBlock(iq, count, 0, 0, rate));
        double maxError = 0;
        for (int n = 0; n < count; n += factor) {
            double expectedI = 0, expectedQ = 0;
            for (int k = 0; k < taps && k <= n; k++) {
                int sample = n - k;
                double phase = -2 * Math.PI * offset * sample / rate;
                double c = Math.cos(phase), s = Math.sin(phase);
                expectedI += h[k] * (iq[2*sample] * c - iq[2*sample+1] * s);
                expectedQ += h[k] * (iq[2*sample] * s + iq[2*sample+1] * c);
            }
            maxError = Math.max(maxError, Math.hypot(output.i(n / factor) - expectedI, output.q(n / factor) - expectedQ));
        }
        System.out.printf(java.util.Locale.ROOT, "Direct complex convolution max error=%.9g%n", maxError);
        assertTrue(maxError < 1e-6, "Independent direct convolution error " + maxError);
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

    @Test void decimationFactorsRejectTonesThatWouldAliasIntoPassband() {
        for (int factor : new int[]{2, 4, 8}) {
            double outputRate = 8000.0 / factor;
            double cutoff = outputRate * 0.30;
            for (int offset : new int[]{-1000, 1000}) {
                double wanted = outputRate * 0.10;
                var pass = new ChannelExtractor(8000, offset, factor, cutoff, 511)
                        .process(tone(0, 8192, offset + wanted));
                var alias = new ChannelExtractor(8000, offset, factor, cutoff, 511)
                        .process(tone(0, 8192, offset + outputRate - wanted));
                double passPower = 0, aliasPower = 0;
                int first = Math.max(pass.transientSamples(), alias.transientSamples());
                for (int n = first; n < pass.size(); n++) {
                    passPower += pass.i(n) * pass.i(n) + pass.q(n) * pass.q(n);
                    aliasPower += alias.i(n) * alias.i(n) + alias.q(n) * alias.q(n);
                }
                passPower /= pass.size() - first;
                aliasPower /= alias.size() - first;
                assertEquals(1, passPower, 0.06, "factor " + factor + " offset " + offset);
                assertTrue(aliasPower < 1e-6, "alias factor " + factor + " offset " + offset + ": " + aliasPower);
            }
        }
    }

    @Test void independentTonesNearBothInputEdgesRemainCorrectAcrossRatesAndFactors() {
        int cases = 0;
        double maxAlias = 0, maxPassError = 0;
        for (double rate : new double[]{48000, 500000, 2_000_000}) for (int factor : new int[]{4, 8, 16, 32}) {
            double outputRate = rate / factor, cutoff = outputRate * 0.30;
            int taps = 64 * factor + 1;
            for (int sign : new int[]{-1, 1}) {
                double offset = sign * (rate / 2 - outputRate * 0.65);
                double wanted = offset + sign * outputRate * 0.10;
                double aliased = offset - sign * outputRate * 0.90;
                var pass = new ChannelExtractor(rate, offset, factor, cutoff, taps).process(toneAtRate(rate, 8192, wanted));
                var stop = new ChannelExtractor(rate, offset, factor, cutoff, taps).process(toneAtRate(rate, 8192, aliased));
                double passPower = 0, stopPower = 0;
                for (int n = pass.transientSamples(); n < pass.size(); n++) {
                    passPower += pass.i(n) * pass.i(n) + pass.q(n) * pass.q(n);
                    stopPower += stop.i(n) * stop.i(n) + stop.q(n) * stop.q(n);
                }
                passPower /= pass.size() - pass.transientSamples();
                stopPower /= stop.size() - stop.transientSamples();
                maxPassError = Math.max(maxPassError, Math.abs(1 - passPower));
                maxAlias = Math.max(maxAlias, stopPower);
                assertEquals(1, passPower, 0.06, "rate=" + rate + " factor=" + factor + " sign=" + sign);
                assertTrue(stopPower < 1e-6, "rate=" + rate + " factor=" + factor + " sign=" + sign + " alias=" + stopPower);
                cases++;
            }
        }
        System.out.printf(java.util.Locale.ROOT, "Channel edge matrix %d cases: max pass power error=%.9g, max aliased power=%.9g%n",
                cases, maxPassError, maxAlias);
    }

    private static ComplexSampleBlock toneAtRate(double rate, int count, double frequency) {
        float[] iq = new float[count * 2];
        for (int n = 0; n < count; n++) {
            double phase = 2 * Math.PI * frequency * n / rate;
            iq[2*n] = (float) Math.cos(phase); iq[2*n+1] = (float) Math.sin(phase);
        }
        return new ComplexSampleBlock(iq, count, 0, 0, rate);
    }

    @Test void referenceTwoMspsChannelMeetsDensePassAndStopSweep() {
        double rate = 2_000_000, pass = 12_500, stop = 28_125;
        var filter = new ChannelExtractor(rate, 200_000, 32, (pass + stop) / 2, 1025);
        double minimum = 1, maximum = 0, maximumStop = 0;
        for (int n = 0; n <= 2048; n++) {
            double gain = filter.filterMagnitude(pass * n / 2048);
            minimum = Math.min(minimum, gain); maximum = Math.max(maximum, gain);
        }
        for (int n = 0; n <= 4096; n++)
            maximumStop = Math.max(maximumStop, filter.filterMagnitude(stop + (rate / 2 - stop) * n / 4096));
        System.out.printf(java.util.Locale.ROOT, "2 Msps reference filter: pass=%.5f..%.5f dB; max stop=%.5f dB%n",
                20 * Math.log10(minimum), 20 * Math.log10(maximum), 20 * Math.log10(maximumStop));
        assertTrue(minimum >= Math.pow(10, -0.5 / 20) && maximum <= Math.pow(10, 0.5 / 20));
        assertTrue(maximumStop <= 0.001);
    }

    @Test void retunePreservesMixerPhaseAndStartsNewFilterTransient() {
        int firstCount = 1001, secondCount = 4096;
        var extractor = new ChannelExtractor(8000, 1000, 4, 600, 127);
        extractor.process(tone(0, firstCount, 1000));
        extractor.retuneOffset(1500);
        float[] iq = new float[secondCount * 2];
        for (int n = 0; n < secondCount; n++) {
            double phase = 2 * Math.PI * (1000.0 * firstCount + 1500.0 * n) / 8000;
            iq[2*n] = (float) Math.cos(phase); iq[2*n+1] = (float) Math.sin(phase);
        }
        var output = extractor.process(new ComplexSampleBlock(iq, secondCount, firstCount, 0, 8000));
        assertEquals(firstCount, output.firstInputIndex());
        assertEquals(32, output.transientSamples());
        assertEquals(1500, output.offsetHz());
        assertEquals(1, output.i(output.size()-1), 1e-5);
        assertEquals(0, output.q(output.size()-1), 1e-5);
        var partitioned = new ChannelExtractor(8000, 1000, 4, 600, 127);
        partitioned.process(tone(0, firstCount, 1000));
        partitioned.retuneOffset(1500);
        int written = 0, transientCount = 0;
        for (int start = 0; start < secondCount;) {
            int count = Math.min(37, secondCount - start);
            float[] part = java.util.Arrays.copyOfRange(iq, 2 * start, 2 * (start + count));
            var actual = partitioned.process(new ComplexSampleBlock(part, count, firstCount + start, 0, 8000));
            transientCount += actual.transientSamples();
            for (int n = 0; n < actual.size(); n++) {
                assertEquals(output.firstInputIndex() + written * 4L, actual.firstInputIndex() + n * 4L);
                assertEquals(output.i(written), actual.i(n), 0);
                assertEquals(output.q(written++), actual.q(n), 0);
            }
            start += count;
        }
        assertEquals(output.size(), written);
        assertEquals(output.transientSamples(), transientCount);
        assertThrows(IllegalArgumentException.class, () -> extractor.retuneOffset(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> extractor.retuneOffset(3500));
    }
}
