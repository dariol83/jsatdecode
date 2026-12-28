package eu.dariolucia.jsatdecode.api.analysis;

import java.util.List;
import java.util.Objects;

/** ServiceLoader contract for bounded, stateful exploratory demodulation trials. */
public interface SignalDemodulatorFactory {
    int SPI_VERSION=1;
    enum Family { BPSK, QPSK, OQPSK, PSK8, FSK2, FSK4, MSK, GMSK, OOK, QAM16, QAM64, QAM256, RESIDUAL_CARRIER_PM }
    /** Provider identity, declared families and limits; support is not qualification. */
    record Descriptor(String id,String version,int spiVersion,List<Family> families,String limitations) {
        public Descriptor {
            Objects.requireNonNull(id);Objects.requireNonNull(version);Objects.requireNonNull(limitations);
            families=List.copyOf(families);
            if(id.isBlank()||version.isBlank()||spiVersion<1||families.isEmpty()||families.size()>32)throw new IllegalArgumentException("Invalid demodulator descriptor");
        }
    }
    /** Assisted parameters: all frequencies in Hz, phase in radians, timing relative to first valid channel sample.
     * Amplitude is the expected symbol amplitude in uncalibrated IQ units; threshold applies to OOK. */
    record Configuration(Family family,double sampleRate,double symbolRate,double carrierOffsetHz,
                         double phaseRadians,double timingOffsetSamples,double amplitude,double ookThreshold) {
        public Configuration {
            Objects.requireNonNull(family);
            if(!Double.isFinite(sampleRate)||sampleRate<=0||!Double.isFinite(symbolRate)||symbolRate<=0||symbolRate>sampleRate/2
                    ||!Double.isFinite(carrierOffsetHz)||Math.abs(carrierOffsetHz)>=sampleRate/2||!Double.isFinite(phaseRadians)
                    ||!Double.isFinite(sampleRate/symbolRate)||!Double.isFinite(timingOffsetSamples)||timingOffsetSamples<0||timingOffsetSamples>=sampleRate/symbolRate
                    ||!Double.isFinite(amplitude)||amplitude<=0||!Double.isFinite(ookThreshold)||ookThreshold<0)
                throw new IllegalArgumentException("Invalid assisted demodulation configuration");
        }
    }
    /** One tentative symbol. Source position is inputSampleIndex plus fractionalInputSamples at the channel output emission;
     * subtract filterDelayInputSamples for the nominal filter-centre input position. Positive soft metric favours bit 0.
     * The metric is a signed decision statistic, not a calibrated LLR; QPSK has I then Q bits.
     * For the initial OQPSK provider, Q is sampled half a symbol after the reported I position. */
    record Symbol(long inputSampleIndex,double fractionalInputSamples,double i,double q,List<Double> softMetrics) {
        public Symbol {
            softMetrics=List.copyOf(softMetrics);
            if(inputSampleIndex<0||!Double.isFinite(fractionalInputSamples)||fractionalInputSamples<0||fractionalInputSamples>=1
                    ||!Double.isFinite(i)||!Double.isFinite(q)||softMetrics.isEmpty()||softMetrics.size()>8
                    ||softMetrics.stream().anyMatch(x->!Double.isFinite(x)))throw new IllegalArgumentException("Invalid symbol");
        }
        /** Convenience constructor for the initial one- and two-bit profiles. */
        public Symbol(long position,double fraction,double i,double q,double soft0,Double soft1) {
            this(position,fraction,i,q,metrics(soft0,soft1,null,null));
        }
        /** Convenience constructor for profiles carrying up to four bits. */
        public Symbol(long position,double fraction,double i,double q,double soft0,Double soft1,Double soft2,Double soft3) {
            this(position,fraction,i,q,metrics(soft0,soft1,soft2,soft3));
        }
        private static List<Double> metrics(double a,Double b,Double c,Double d) {
            if(c!=null && b==null || d!=null && c==null)throw new IllegalArgumentException("Sparse bit metrics");
            var out=new java.util.ArrayList<Double>();out.add(a);if(b!=null)out.add(b);if(c!=null)out.add(c);if(d!=null)out.add(d);return out;
        }
        public double soft0(){return softMetrics.getFirst();}
        public Double soft1(){return softMetrics.size()>1?softMetrics.get(1):null;}
        public Double soft2(){return softMetrics.size()>2?softMetrics.get(2):null;}
        public Double soft3(){return softMetrics.size()>3?softMetrics.get(3):null;}
    }
    /** Immutable result for exactly one accepted block. No status asserts frame or timing lock. */
    record Output(String providerId,Family family,String status,String explanation,long generation,
                  int filterDelayInputSamples,int inputSamplesPerChannelSample,boolean reset,List<Symbol> symbols) {
        public Output {
            Objects.requireNonNull(providerId);Objects.requireNonNull(family);Objects.requireNonNull(status);Objects.requireNonNull(explanation);
            symbols=List.copyOf(symbols);
            if(generation<0||filterDelayInputSamples<0||inputSamplesPerChannelSample<1||symbols.size()>32768)throw new IllegalArgumentException("Invalid demodulator output");
        }
    }
    /** Optional provider-specific numeric parameter. Bounds are inclusive; units and defaults are explicit. */
    record Parameter(String id, String label, String unit, double defaultValue, double minimum, double maximum) {
        public Parameter {
            Objects.requireNonNull(id); Objects.requireNonNull(label); Objects.requireNonNull(unit);
            if(!id.matches("[a-z][a-z0-9_]{0,47}") || label.isBlank() || label.length()>120 || unit.length()>32
                    || !Double.isFinite(defaultValue) || !Double.isFinite(minimum) || !Double.isFinite(maximum)
                    || minimum>maximum || defaultValue<minimum || defaultValue>maximum)
                throw new IllegalArgumentException("Invalid provider parameter");
        }
    }
    Descriptor descriptor();
    /** Numeric parameters requested for the specified family; default providers need none. */
    default List<Parameter> parameters(Family family) { Objects.requireNonNull(family); return List.of(); }
    /** Create an independent trial, or throw UnsupportedOperationException for an unsupported family. */
    Trial create(Configuration configuration);
    /** Create with provider-specific values. Existing providers explicitly reject unexpected parameters. */
    default Trial create(Configuration configuration, java.util.Map<String,Double> parameters) {
        Objects.requireNonNull(parameters);
        if(!parameters.isEmpty()) throw new UnsupportedOperationException("Provider does not accept additional parameters");
        return create(configuration);
    }
    /** Single-thread-owned streaming state. Implementations must not retain an input buffer. */
    interface Trial extends AutoCloseable {
        /** Blocks are limited to 65536 samples. Gaps or generation changes reset state; overlap is rejected. */
        Output accept(SignalScannerFactory.ChannelData data);
        void reset();
        @Override default void close() { }
    }
}
