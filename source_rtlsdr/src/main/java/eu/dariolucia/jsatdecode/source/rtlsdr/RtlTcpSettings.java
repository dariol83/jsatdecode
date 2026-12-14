package eu.dariolucia.jsatdecode.source.rtlsdr;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;

import java.util.Set;

/** Validated, unprefixed settings for a single rtl_tcp connection. */
record RtlTcpSettings(String host, int port, long frequency, int sampleRate, String gainMode,
                      double gainDb, int ppm, boolean rtlAgc, String biasTee,
                      int blockSamples, int connectTimeoutMs, int readTimeoutMs, long poolBytes, RtlTcpLaunchSettings server) {
    private static final Set<String> KEYS = Set.of("type", "host", "port", "frequency", "sample_rate",
            "gain_mode", "gain_db", "ppm", "rtl_agc", "bias_tee", "block_samples",
            "connect_timeout_ms", "read_timeout_ms", "pool_bytes", "server.mode", "server.executable",
            "server.arguments", "server.working_directory", "server.log_file",
            "server.startup_timeout_ms", "server.shutdown_timeout_ms");

    static RtlTcpSettings read(Configuration c) {
        for (String key : c.asMap().keySet()) {
            if (!KEYS.contains(key)) throw new ConfigurationException("Unknown RTL-SDR setting: " + key);
        }
        if (has(c, "type") && !"rtlsdr".equals(c.getString("type")))
            throw new ConfigurationException("source.type must be rtlsdr");
        String host = string(c, "host", "127.0.0.1").trim();
        if (host.isEmpty()) throw new ConfigurationException("host must not be blank");
        int port = integer(c, "port", 1234, 1, 65535);
        // rtl_tcp uses an unsigned 32-bit frequency; the physical tuner may have a narrower range.
        long frequency = number(c, "frequency", 100_000_000L, 1L, 0xffff_ffffL);
        int rate = integer(c, "sample_rate", 2_048_000, 225_000, 3_200_000);
        String gainMode = string(c, "gain_mode", "auto");
        if (!Set.of("auto", "manual").contains(gainMode))
            throw new ConfigurationException("gain_mode must be auto or manual");
        double gain = has(c, "gain_db") ? c.getDouble("gain_db") : 25.0;
        if (gain < -50 || gain > 100) throw new ConfigurationException("gain_db must be in [-50,100] dB");
        int ppm = integer(c, "ppm", 0, -1000, 1000);
        String bias = string(c, "bias_tee", "unchanged");
        if (!Set.of("unchanged", "on", "off").contains(bias))
            throw new ConfigurationException("bias_tee must be unchanged, on or off");
        int block = integer(c, "block_samples", 8192, 1, 262144);
        long pool = number(c, "pool_bytes", 64L * 1024 * 1024, 8, 1024L * 1024 * 1024);
        int capacity = Integer.highestOneBit(block - 1) << 1;
        if (block == 1) capacity = 1;
        if (pool < (long) capacity * 2 * Float.BYTES)
            throw new ConfigurationException("pool_bytes is smaller than one block's size-class capacity");
        return new RtlTcpSettings(host, port, frequency, rate, gainMode, gain, ppm,
                has(c, "rtl_agc") && c.getBoolean("rtl_agc"), bias, block,
                integer(c, "connect_timeout_ms", 5000, 1, 120000),
                integer(c, "read_timeout_ms", 5000, 1, 120000), pool, RtlTcpLaunchSettings.read(c));
    }

    private static boolean has(Configuration c, String key) { return c.asMap().containsKey(key); }
    private static String string(Configuration c, String key, String fallback) { return has(c, key) ? c.getString(key) : fallback; }
    private static int integer(Configuration c, String key, int fallback, int min, int max) {
        int v = has(c, key) ? c.getInt(key) : fallback;
        if (v < min || v > max) throw new ConfigurationException(key + " must be in [" + min + "," + max + "]");
        return v;
    }
    private static long number(Configuration c, String key, long fallback, long min, long max) {
        long v = has(c, key) ? c.getLong(key) : fallback;
        if (v < min || v > max) throw new ConfigurationException(key + " must be in [" + min + "," + max + "]");
        return v;
    }
}
