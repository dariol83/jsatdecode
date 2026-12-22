package eu.dariolucia.jsatdecode.analysis;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.time.Duration;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises paced replay through the discovered file source with generated IQ. */
class ReplayScannerTest {
    @Test void replaysGeneratedCs16Segment(@TempDir Path directory) throws Exception {
        int samples = 8192;
        ByteBuffer bytes = ByteBuffer.allocate(samples * 4).order(ByteOrder.LITTLE_ENDIAN);
        Random random = new Random(4302);
        for (int n = 0; n < samples; n++) {
            double phase = 2 * Math.PI * 120 * n / 4096;
            bytes.putShort((short) Math.round(10000 * Math.cos(phase) + 100 * random.nextGaussian()));
            bytes.putShort((short) Math.round(10000 * Math.sin(phase) + 100 * random.nextGaussian()));
        }
        Path recording = directory.resolve("generated.cs16");
        Files.write(recording, bytes.array());
        var original = System.out;
        var output = new ByteArrayOutputStream();
        try (var capture = new PrintStream(output, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setOut(capture);
            assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
                    ReplayScanner.main(new String[]{"cs16", recording.toString(), "8192", "0", "8192"}));
        } finally { System.setOut(original); }
        assertTrue(output.toString(java.nio.charset.StandardCharsets.UTF_8).contains(",240.000000,"), output.toString());
    }
}
