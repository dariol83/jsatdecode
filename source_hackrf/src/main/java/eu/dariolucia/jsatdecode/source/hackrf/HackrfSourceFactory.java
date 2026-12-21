package eu.dariolucia.jsatdecode.source.hackrf;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
import eu.dariolucia.jsatdecode.api.source.SourceDescriptor;
import eu.dariolucia.jsatdecode.api.source.SourcePropertyDescriptor;

import java.util.List;

import static eu.dariolucia.jsatdecode.api.source.SourcePropertyDescriptor.Type.*;

/** Inert ServiceLoader provider; libhackrf is loaded only during start(). */
public final class HackrfSourceFactory implements SampleSourceFactory {
    public HackrfSourceFactory() { }
    @Override public SourceDescriptor descriptor() { return HackrfSampleSource.DESCRIPTOR; }
    @Override public HackrfSampleSource create(Configuration configuration) { return new HackrfSampleSource(configuration); }
    @Override public List<SourcePropertyDescriptor> configurationProperties() { return PROPERTIES; }

    private static SourcePropertyDescriptor property(String key, String label, SourcePropertyDescriptor.Type type,
            String unit, String defaultValue, Double min, Double max, boolean runtime, String description, boolean advanced) {
        return new SourcePropertyDescriptor(key, label, type, unit, defaultValue, false, min, max,
                List.of(), runtime, description, advanced);
    }

    private static final List<SourcePropertyDescriptor> PROPERTIES = List.of(
            property("serial", "Device serial", STRING, "", null, null, null, false, "Optional serial; otherwise first HackRF", false),
            property("frequency", "Center frequency", LONG, "Hz", "1675800000", 100000d, 6000000000d, true, "Hardware-dependent operating range", false),
            property("sample_rate", "Sample rate", INTEGER, "samples/s", "8000000", 2000000d, 20000000d, false, "8 Msps or above recommended for HackRF One", false),
            property("bandwidth", "Baseband filter", INTEGER, "Hz", "0", 0d, 20000000d, false, "0 = libhackrf automatic; otherwise exact supported filter bandwidth", false),
            property("lna_gain", "IF LNA gain", INTEGER, "dB", "16", 0d, 40d, true, "8 dB steps", false),
            property("vga_gain", "Baseband VGA gain", INTEGER, "dB", "16", 0d, 62d, true, "2 dB steps", false),
            property("amp_enable", "RF amplifier", BOOLEAN, "", "false", null, null, true, "Enable only if needed; avoid front-end overload", false),
            property("bias_tee", "Antenna bias power", BOOLEAN, "", "false", null, null, true, "3.3 V; enable only with compatible equipment", false),
            property("library", "libhackrf library path", PATH, "", null, null, null, false, "Optional absolute .so/.dll/.dylib path", true),
            property("block_samples", "Block samples", INTEGER, "samples", "16384", 256d, 262144d, false, "Complex samples per delivered block", true),
            property("queue_blocks", "USB queue capacity", INTEGER, "blocks", "64", 4d, 1024d, false, "Bounded raw IQ storage; full queue terminates the stream", true),
            property("pool_bytes", "IQ pool budget", LONG, "bytes", "67108864", 8d, 1073741824d, false, "Maximum pooled IQ payload", true),
            property("read_timeout_ms", "Stream timeout", INTEGER, "ms", "5000", 500d, 120000d, false, "Failure deadline when no nonempty USB callback arrives", true));
}
