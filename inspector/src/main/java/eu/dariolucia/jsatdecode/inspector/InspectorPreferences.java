package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import eu.dariolucia.jsatdecode.dsp.fft.SpectrumAveragingDomain;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ScannerSettings;

import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;
import java.util.Properties;
import java.util.LinkedHashMap;
import java.util.Map;

/* Management-thread persistence. A failed/corrupt preferences file cannot prevent startup. */
final class InspectorPreferences {
    private static final System.Logger LOG = System.getLogger(InspectorPreferences.class.getName());
    private final Path file;

    InspectorPreferences(Path file) {
        this.file = file;
    }

    static InspectorPreferences forUser() {
        Path home = Path.of(System.getProperty("user.home"));
        String appData = System.getenv("APPDATA");
        Path folder = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                && appData != null && !appData.isBlank() ? Path.of(appData).resolve("JSatInspector") : home.resolve(".jsatinspector");
        return new InspectorPreferences(folder.resolve("settings.properties"));
    }

    InspectorSettings load() {
        InspectorSettings d = InspectorSettings.defaults();
        if (!Files.exists(file)) return d;
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(file)) {
            p.load(in);
            InspectorSettings restored = new InspectorSettings(p.getProperty("ip", d.ipAddress()), number(p, "frequency_hz", d.frequencyHz()),
                    integer(p, "bandwidth", d.bandwidth()), integer(p, "sample_rate", d.sampleRate()),
                    integer(p, "decimation", d.decimation()), integer(p, "gain", d.gain()), rxBufferSamples(p, d.rxBufferSamples()),
                    number(p, "min_db", d.minDb()), number(p, "max_db", d.maxDb()),
                    WindowFunction.valueOf(p.getProperty("window", d.window().name())), number(p, "fft_rate", d.fftRate()),
                    integer(p, "fft_size", d.fftSize()), integer(p, "averaging", d.averaging()),
                    integer(p, "waterfall_rate", d.waterfallRate()),
                    Path.of(p.getProperty("storage_folder", d.storageFolder().toString())),
                    RecordingFormat.valueOf(p.getProperty("storage_format", d.storageFormat().name())),
                    Boolean.parseBoolean(p.getProperty("sidebar_collapsed", Boolean.toString(d.sidebarCollapsed()))),
                    integer(p, "width", d.windowWidth()), integer(p, "height", d.windowHeight()), source(p),
                    SpectrumAveragingDomain.valueOf(p.getProperty("fft_averaging_domain", "LINEAR_POWER")), scannerSettings(p));
            if (!Double.isFinite(restored.effectiveSampleRate()) || restored.effectiveSampleRate() <= 0 || restored.centerFrequency() < 0)
                throw new IllegalArgumentException("Invalid source sample rate or center frequency");
            return restored;
        } catch (IOException | RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Cannot restore JSatInspector settings from " + file + "; using defaults", e);
            return d;
        }
    }

    void save(InspectorSettings s) throws IOException {
        Properties p = new Properties();
        p.setProperty("ip", s.ipAddress());
        p.setProperty("frequency_hz", Double.toString(s.frequencyHz()));
        p.setProperty("bandwidth", Integer.toString(s.bandwidth()));
        p.setProperty("sample_rate", Integer.toString(s.sampleRate()));
        p.setProperty("decimation", Integer.toString(s.decimation()));
        p.setProperty("gain", Integer.toString(s.gain()));
        p.setProperty("rx_buffer_samples", Integer.toString(s.rxBufferSamples()));
        p.setProperty("min_db", Double.toString(s.minDb()));
        p.setProperty("max_db", Double.toString(s.maxDb()));
        p.setProperty("window", s.window().name());
        p.setProperty("fft_rate", Double.toString(s.fftRate()));
        p.setProperty("fft_size", Integer.toString(s.fftSize()));
        p.setProperty("averaging", Integer.toString(s.averaging()));
        p.setProperty("fft_averaging_domain", s.averagingDomain().name());
        p.setProperty("waterfall_rate", Integer.toString(s.waterfallRate()));
        p.setProperty("storage_folder", s.storageFolder().toString());
        p.setProperty("storage_format", s.storageFormat().name());
        p.setProperty("sidebar_collapsed", Boolean.toString(s.sidebarCollapsed()));
        p.setProperty("width", Integer.toString(s.windowWidth()));
        p.setProperty("height", Integer.toString(s.windowHeight()));
        if (s.source() != null) {
            p.setProperty("source.id", s.source().id());
            p.setProperty("source.software_decimation", Integer.toString(s.source().softwareDecimation()));
            s.source().properties().forEach((key, value) -> p.setProperty("source.property." + key, value));
        }
        if (s.scannerSettings() != null) {
            var scanner = s.scannerSettings();
            p.setProperty("scanner.version", "1");
            p.setProperty("scanner.fft_size", Integer.toString(scanner.fftSize()));
            p.setProperty("scanner.hop_samples", Integer.toString(scanner.hopSamples()));
            p.setProperty("scanner.threshold_db", Double.toString(scanner.thresholdDb()));
            p.setProperty("scanner.min_bins", Integer.toString(scanner.minBins()));
            p.setProperty("scanner.persistence", Integer.toString(scanner.persistence()));
            p.setProperty("scanner.max_misses", Integer.toString(scanner.maxMisses()));
            p.setProperty("scanner.max_candidates", Integer.toString(scanner.maxCandidates()));
            if (scanner.inputLevelThreshold() != null)
                p.setProperty("scanner.input_level_threshold", Double.toString(scanner.inputLevelThreshold()));
            p.setProperty("scanner.mask_count", Integer.toString(scanner.masks().size()));
            for (int i = 0; i < scanner.masks().size(); i++) {
                var mask = scanner.masks().get(i);
                p.setProperty("scanner.mask." + i + ".lower_hz", Double.toString(mask.lowerHz()));
                p.setProperty("scanner.mask." + i + ".upper_hz", Double.toString(mask.upperHz()));
                p.setProperty("scanner.mask." + i + ".label", mask.label());
            }
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temporary = Files.createTempFile(file.toAbsolutePath().getParent(), "settings-", ".tmp");
        try {
            try (var out = Files.newBufferedWriter(temporary)) { p.store(out, "JSatInspector"); }
            try { Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static InspectorSourceSettings source(Properties p) {
        if (!p.containsKey("source.id")) return null;
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : p.stringPropertyNames()) {
            if (key.startsWith("source.property.")) values.put(key.substring("source.property.".length()), p.getProperty(key));
        }
        return new InspectorSourceSettings(p.getProperty("source.id"), values, integer(p, "source.software_decimation", 1));
    }

    private static ScannerSettings scannerSettings(Properties p) {
        if (!p.containsKey("scanner.version")) return null;
        try {
            if (!"1".equals(p.getProperty("scanner.version"))) throw new IllegalArgumentException("Unsupported scanner settings version");
            int count = integer(p, "scanner.mask_count", 0);
            if (count < 0 || count > 16) throw new IllegalArgumentException("Invalid scanner mask count");
            var masks = new java.util.ArrayList<eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask>();
            for (int i = 0; i < count; i++) masks.add(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask(
                    Double.parseDouble(p.getProperty("scanner.mask." + i + ".lower_hz")),
                    Double.parseDouble(p.getProperty("scanner.mask." + i + ".upper_hz")),
                    p.getProperty("scanner.mask." + i + ".label")));
            return new ScannerSettings(Integer.parseInt(p.getProperty("scanner.fft_size")),
                    Integer.parseInt(p.getProperty("scanner.hop_samples")), Double.parseDouble(p.getProperty("scanner.threshold_db")),
                    Integer.parseInt(p.getProperty("scanner.min_bins")), Integer.parseInt(p.getProperty("scanner.persistence")),
                    Integer.parseInt(p.getProperty("scanner.max_misses")), Integer.parseInt(p.getProperty("scanner.max_candidates")), masks,
                    p.containsKey("scanner.input_level_threshold") ? Double.valueOf(p.getProperty("scanner.input_level_threshold")) : null);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Invalid scanner settings; using automatic scanner defaults", e);
            return null;
        }
    }

    private static double number(Properties p, String key, double fallback) {
        return Double.parseDouble(p.getProperty(key, Double.toString(fallback)));
    }

    private static int integer(Properties p, String key, int fallback) {
        return Integer.parseInt(p.getProperty(key, Integer.toString(fallback)));
    }

    private static int rxBufferSamples(Properties p, int fallback) {
        if (p.containsKey("rx_buffer_samples")) return integer(p, "rx_buffer_samples", fallback);
        if (!p.containsKey("rx_buffer_bytes")) return fallback;
        int bytes = integer(p, "rx_buffer_bytes", 0);
        // Migrate only valid former settings, preserving their exact complex-sample capacity.
        if (bytes < 4 || bytes > 4 * 1_048_576 || bytes % 4 != 0)
            throw new IllegalArgumentException("Invalid legacy RX buffer byte count");
        return bytes / 4;
    }
}
