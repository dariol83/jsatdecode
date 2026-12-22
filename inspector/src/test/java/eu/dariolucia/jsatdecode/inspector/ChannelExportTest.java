package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Verifies channel IQ encoding, provenance and no-overwrite cleanup. */
class ChannelExportTest {
    @Test void writesLittleEndianIqAndMappingMetadata(@TempDir Path directory) throws Exception {
        var request = new SignalScannerFactory.ChannelRequest(-1000, 600, 4, 127, 128);
        var status = new SignalScannerFactory.ChannelStatus(8, request, 2000, 2, 1, 1, 0.25);
        var data = new SignalScannerFactory.ChannelData(new float[]{0.25f, -0.5f, 1, -1}, 100, 123, 1, 2000, 4, 63, 1);
        Path file = directory.resolve("channel.cf32");
        ChannelExport.write(file, data, status, "file\"source");
        byte[] expected = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putFloat(0.25f).putFloat(-0.5f).putFloat(1).putFloat(-1).array();
        assertArrayEquals(expected, Files.readAllBytes(file));
        String metadata = Files.readString(directory.resolve("channel.cf32.json"));
        assertTrue(metadata.contains("\"source_id\": \"file\\\"source\""));
        assertTrue(metadata.contains("\"first_input_sample\": 100"));
        assertTrue(metadata.contains("\"fir_delay_input_samples\": 63"));
        assertTrue(metadata.contains("\"startup_transient_samples\": 1"));
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> ChannelExport.write(file, data, status, "file"));
        assertArrayEquals(expected, Files.readAllBytes(file));
    }

    @Test void preservesExistingSidecarAndRemovesNewIqOnFailure(@TempDir Path directory) throws Exception {
        var request = new SignalScannerFactory.ChannelRequest(0, 600, 4, 127, 128);
        var status = new SignalScannerFactory.ChannelStatus(1, request, 2000, 1, 0, 0, 1);
        var data = new SignalScannerFactory.ChannelData(new float[]{1, 0}, 0, 0, 0, 2000, 4, 63, 1);
        Path file = directory.resolve("channel.cf32"), sidecar = directory.resolve("channel.cf32.json");
        Files.writeString(sidecar, "existing");
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> ChannelExport.write(file, data, status, "file"));
        assertFalse(Files.exists(file));
        assertEquals("existing", Files.readString(sidecar));
    }
}
