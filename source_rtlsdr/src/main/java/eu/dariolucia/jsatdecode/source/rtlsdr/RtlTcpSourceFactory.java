package eu.dariolucia.jsatdecode.source.rtlsdr;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
import eu.dariolucia.jsatdecode.api.source.SourceDescriptor;
import eu.dariolucia.jsatdecode.api.source.SourcePropertyDescriptor;

import java.util.List;

/** ServiceLoader provider for RTL2832U-compatible receivers via a local or remote rtl_tcp server. */
public final class RtlTcpSourceFactory implements SampleSourceFactory {
    /** Creates an inert provider; hardware is contacted only when its source starts. */
    public RtlTcpSourceFactory() { }

    @Override public SourceDescriptor descriptor() { return RtlTcpSampleSource.DESCRIPTOR; }

    @Override public RtlTcpSampleSource create(Configuration configuration) {
        return new RtlTcpSampleSource(configuration);
    }

    @Override public List<SourcePropertyDescriptor> configurationProperties() { return PROPERTIES; }

    private static SourcePropertyDescriptor property(String key, String label, SourcePropertyDescriptor.Type type,
            String unit, String defaultValue, Double min, Double max, List<String> values,
            boolean runtime, String description, boolean advanced) {
        return new SourcePropertyDescriptor(key, label, type, unit, defaultValue, false,
                min, max, values, runtime, description, advanced);
    }

    private static final List<SourcePropertyDescriptor> PROPERTIES = List.of(
            property("host", "rtl_tcp host", SourcePropertyDescriptor.Type.STRING, "", "127.0.0.1", null, null,
                    List.of(), false, "Host running the rtl_tcp USB bridge", false),
            property("port", "rtl_tcp port", SourcePropertyDescriptor.Type.INTEGER, "", "1234", 1d, 65535d,
                    List.of(), false, "Server TCP port", false),
            property("frequency", "Center frequency", SourcePropertyDescriptor.Type.LONG, "Hz", "100000000",
                    1d, 4294967295d, List.of(), true, "Actual tuner frequency range is device-specific; rtl_tcp does not acknowledge tuning", false),
            property("sample_rate", "Sample rate", SourcePropertyDescriptor.Type.INTEGER, "Hz", "2048000",
                    225000d, 3200000d, List.of(), false, "Complex IQ samples per second; fixed for one session", false),
            property("gain_mode", "Tuner gain mode", SourcePropertyDescriptor.Type.STRING, "", "auto",
                    null, null, List.of("auto", "manual"), true, "Automatic or manual tuner gain", false),
            property("gain_db", "Manual tuner gain", SourcePropertyDescriptor.Type.DOUBLE, "dB", "25.0",
                    -50d, 100d, List.of(), true, "Applied only in manual mode; hardware quantizes to supported gains", false),
            property("ppm", "Frequency correction", SourcePropertyDescriptor.Type.INTEGER, "ppm", "0",
                    -1000d, 1000d, List.of(), true, "Signed crystal-frequency correction", false),
            property("rtl_agc", "Digital AGC", SourcePropertyDescriptor.Type.BOOLEAN, "", "false",
                    null, null, List.of(), true, "RTL2832U AGC, separate from tuner gain mode", true),
            property("bias_tee", "Bias tee", SourcePropertyDescriptor.Type.STRING, "", "unchanged",
                    null, null, List.of("unchanged", "on", "off"), true,
                    "Optional command for switchable devices. Nooelec SMArTee models have always-on bias power", true),
            property("block_samples", "Block samples", SourcePropertyDescriptor.Type.INTEGER, "samples", "8192",
                    1d, 262144d, List.of(), false, "Complex samples delivered per callback", true),
            property("pool_bytes", "IQ pool budget", SourcePropertyDescriptor.Type.LONG, "bytes", "67108864",
                    8d, 1073741824d, List.of(), false, "Maximum retained and active lease payload bytes", true),
            property("connect_timeout_ms", "Connect timeout", SourcePropertyDescriptor.Type.INTEGER, "ms", "5000",
                    1d, 120000d, List.of(), false, "TCP connection deadline", true),
            property("read_timeout_ms", "Read timeout", SourcePropertyDescriptor.Type.INTEGER, "ms", "5000",
                    1d, 120000d, List.of(), false, "Disconnected or stalled streams fail instead of hanging", true),
            property("server.mode", "rtl_tcp process policy", SourcePropertyDescriptor.Type.STRING, "", "external",
                    null, null, List.of("external", "auto"), false,
                    "external connects only; auto reuses a local server or starts a child when connection is refused", false),
            property("server.executable", "rtl_tcp executable / path", SourcePropertyDescriptor.Type.STRING, "", null,
                    null, null, List.of(), false,
                    "Optional executable path; defaults to rtl_tcp.exe on Windows or rtl_tcp on Linux/PATH", false),
            property("server.arguments", "rtl_tcp arguments", SourcePropertyDescriptor.Type.STRING, "", "-a {host} -p {port} -d 0",
                    null, null, List.of(), false,
                    "Quoted argument string, no shell; supports {host}, {port}, {frequency}, {sample_rate} placeholders", true),
            property("server.working_directory", "rtl_tcp working directory", SourcePropertyDescriptor.Type.PATH, "", null,
                    null, null, List.of(), false, "Optional child working directory; executable may be absolute or from PATH", true),
            property("server.log_file", "rtl_tcp log file", SourcePropertyDescriptor.Type.PATH, "", null,
                    null, null, List.of(), false, "Optional merged stdout/stderr append file for startup diagnostics", true),
            property("server.startup_timeout_ms", "rtl_tcp startup deadline", SourcePropertyDescriptor.Type.INTEGER, "ms", "10000",
                    100d, 120000d, List.of(), false, "Maximum wait for a newly launched server to listen and complete RTL0 handshake", true),
            property("server.shutdown_timeout_ms", "rtl_tcp shutdown deadline", SourcePropertyDescriptor.Type.INTEGER, "ms", "2000",
                    0d, 30000d, List.of(), false, "Graceful shutdown grace period before forced termination of owned process", true));
}
