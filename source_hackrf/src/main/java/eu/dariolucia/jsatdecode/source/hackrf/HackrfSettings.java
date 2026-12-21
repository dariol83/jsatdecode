package eu.dariolucia.jsatdecode.source.hackrf;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;

import java.util.Set;

/** Common HackRF One/Pro, signed 8-bit IQ receive settings. */
record HackrfSettings(String library, String serial, long frequency, int sampleRate, int bandwidth,
                      int lnaGain, int vgaGain, boolean amp, boolean biasTee,
                      int blockSamples, int queueBlocks, long poolBytes, int timeoutMs) {
    static final Set<String> RUNTIME_KEYS = Set.of("frequency", "lna_gain", "vga_gain", "amp_enable", "bias_tee");
    private static final Set<String> KEYS = Set.of("type", "library", "serial", "frequency", "sample_rate",
            "bandwidth", "lna_gain", "vga_gain", "amp_enable", "bias_tee", "block_samples",
            "queue_blocks", "pool_bytes", "read_timeout_ms");
    private static final Set<Integer> FILTERS = Set.of(0, 1750000, 2500000, 3500000, 5000000, 5500000,
            6000000, 7000000, 8000000, 9000000, 10000000, 12000000, 14000000,
            15000000, 20000000);

    static HackrfSettings read(Configuration c) {
        for (String key : c.asMap().keySet()) {
            if (!KEYS.contains(key)) throw new ConfigurationException("Unknown HackRF setting: " + key);
        }
        if (!string(c, "type", "hackrf").equals("hackrf")) throw new ConfigurationException("source.type must be hackrf");
        int rate = integer(c, "sample_rate", 8000000, 2000000, 20000000);
        int bw = integer(c, "bandwidth", 0, 0, 20000000);
        if (!FILTERS.contains(bw) || bw > rate)
            throw new ConfigurationException("bandwidth must be 0 (automatic) or a supported filter bandwidth <= sample_rate");
        int lna = integer(c, "lna_gain", 16, 0, 40);
        int vga = integer(c, "vga_gain", 16, 0, 62);
        if (lna % 8 != 0) throw new ConfigurationException("lna_gain must be a multiple of 8 dB");
        if (vga % 2 != 0) throw new ConfigurationException("vga_gain must be a multiple of 2 dB");
        int block = integer(c, "block_samples", 16384, 256, 262144);
        int queue = integer(c, "queue_blocks", 64, 4, 1024);
        if ((long) block * 2 * queue > 64L * 1024 * 1024)
            throw new ConfigurationException("Raw IQ queue cannot exceed 64 MiB");
        long pool = number(c, "pool_bytes", 64L * 1024 * 1024, 8, 1024L * 1024 * 1024);
        if (pool < (long) (Integer.highestOneBit(block - 1) << 1) * 2 * Float.BYTES)
            throw new ConfigurationException("pool_bytes does not fit one pooled block");
        return new HackrfSettings(string(c, "library", ""), string(c, "serial", ""),
                number(c, "frequency", 1675800000L, 100000, 6000000000L), rate, bw,
                lna, vga, bool(c, "amp_enable"), bool(c, "bias_tee"), block, queue,
                pool, integer(c, "read_timeout_ms", 5000, 500, 120000));
    }

    private static boolean has(Configuration c, String key) { return c.asMap().containsKey(key); }
    private static boolean bool(Configuration c, String key) { return has(c, key) && c.getBoolean(key); }
    private static String string(Configuration c, String key, String fallback) {
        String value = has(c, key) ? c.getString(key).trim() : fallback;
        if (value.indexOf(0) >= 0) throw new ConfigurationException(key + " cannot contain NUL");
        return value;
    }
    private static int integer(Configuration c, String key, int fallback, int min, int max) {
        return (int) number(c, key, fallback, min, max);
    }
    private static long number(Configuration c, String key, long fallback, long min, long max) {
        long value = has(c, key) ? c.getLong(key) : fallback;
        if (value < min || value > max) throw new ConfigurationException(key + " must be in [" + min + "," + max + "]");
        return value;
    }
}
