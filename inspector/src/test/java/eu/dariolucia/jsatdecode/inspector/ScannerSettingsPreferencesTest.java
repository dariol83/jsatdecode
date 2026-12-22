package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ScannerSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/** Checks versioned scanner settings and recovery without changing older preferences. */
class ScannerSettingsPreferencesTest {
    @TempDir Path directory;

    @Test void savesExplicitSettingsAndPreservesLegacyDefaults() throws Exception {
        var path = directory.resolve("settings.properties");
        var preferences = new InspectorPreferences(path);
        var original = InspectorSettings.defaults();
        preferences.save(original);
        assertNull(preferences.load().scannerSettings());
        var scanner = new ScannerSettings(8192, 4096, 18.5, 2, 3, 5, 32,
                java.util.List.of(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask(-100, 100, "DC")), 0.9);
        var configured = original.withScannerSettings(scanner);
        preferences.save(configured);
        assertEquals(configured, preferences.load());
        var values = new Properties();
        try (var reader = Files.newBufferedReader(path)) { values.load(reader); }
        values.setProperty("scanner.hop_samples", "-1");
        try (var writer = Files.newBufferedWriter(path)) { values.store(writer, "corrupt scanner setting"); }
        assertEquals(original, preferences.load());
    }
}
