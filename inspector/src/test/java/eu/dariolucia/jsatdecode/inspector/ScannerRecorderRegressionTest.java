package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.IqBufferPool;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Compares recorder output for identical leased blocks with scanner off and on. */
class ScannerRecorderRegressionTest {
    @Test void scannerDoesNotChangeRecorderBytesOrLeakLeases(@TempDir Path directory) throws Exception {
        for (RecordingFormat format : RecordingFormat.values()) {
            byte[] baseline = record(directory.resolve("off-" + format), format, false);
            byte[] scanning = record(directory.resolve("on-" + format), format, true);
            assertEquals(16 * 1024 * format.bytesPerComplexSample(), baseline.length);
            assertArrayEquals(baseline, scanning);
        }
    }

    @Test void saturatedAnalysisDoesNotChangeRecorderBytes(@TempDir Path directory) throws Exception {
        for (RecordingFormat format : RecordingFormat.values()) {
            byte[] baseline = recordWithSaturatedScanner(directory.resolve("baseline-" + format), format, false);
            byte[] overloaded = recordWithSaturatedScanner(directory.resolve("overloaded-" + format), format, true);
            assertArrayEquals(baseline, overloaded);
        }
    }

    private static byte[] recordWithSaturatedScanner(Path directory, RecordingFormat format, boolean scanning) throws Exception {
        int samples = 131072;
        float[] iq = new float[samples * 2];
        for (int n = 0; n < samples; n++) {
            iq[2 * n] = (n % 1000 - 500) / 1000f;
            iq[2 * n + 1] = (n % 777 - 388) / 1000f;
        }
        var factory = DiscoveryProviders.discover().providers().stream()
                .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
        var settings = new SignalScannerFactory.ScannerSettings(samples, samples, 25, 1, 1, 1, 16);
        try (var pool = new IqBufferPool(4L * 1024 * 1024);
             var recorder = new IqRecorder(directory, 1000000, 1_000_000, 0, Instant.parse("2026-01-01T00:00:00Z"),
                     format, 8, 4L * 1024 * 1024, 8192,
                     path -> FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
             var ingress = scanning ? factory.open(1_000_000, settings) : null) {
            for (int blockIndex = 0; blockIndex < 2; blockIndex++) {
                try (var lease = pool.tryAcquire(samples).orElseThrow()) {
                    lease.putInterleaved(iq, 0, 0, samples);
                    lease.publish(0, samples);
                    try (var block = LeasedSampleBlock.from(lease, blockIndex * (long) samples, 0, 1_000_000)) {
                        recorder.offer(block);
                        if (ingress != null) {
                            boolean accepted = ingress.offer(block);
                            if (blockIndex == 0) assertTrue(accepted);
                            else assertFalse(accepted, "The bounded analysis ring must report saturation");
                        }
                    }
                }
            }
            recorder.close();
            if (ingress != null) {
                assertEquals(1, ingress.droppedBlocks());
                ingress.close();
            }
            assertNull(recorder.failure());
            assertTrue(recorder.complete());
            assertEquals(0, pool.statistics().outstandingLeases());
            byte[] result = Files.readAllBytes(recorder.file());
            assertEquals(2 * samples * format.bytesPerComplexSample(), result.length);
            return result;
        }
    }

    private static byte[] record(Path directory, RecordingFormat format, boolean scanning) throws Exception {
        var factory = DiscoveryProviders.discover().providers().stream()
                .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
        try (var pool = new IqBufferPool(4L * 1024 * 1024);
             var recorder = new IqRecorder(directory, 1000000, 8000, 0, Instant.parse("2026-01-01T00:00:00Z"),
                     format, 64, 1024 * 1024, 8192,
                     path -> FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
             SignalScannerFactory.Session scanner = scanning ? factory.open(8000) : null) {
            for (int blockIndex = 0; blockIndex < 16; blockIndex++) {
                float[] iq = new float[2048];
                for (int n = 0; n < 1024; n++) {
                    int sample = blockIndex * 1024 + n;
                    iq[2 * n] = (float) Math.cos(2 * Math.PI * 1000 * sample / 8000) * 0.5f;
                    iq[2 * n + 1] = (float) Math.sin(2 * Math.PI * 1000 * sample / 8000) * 0.5f;
                }
                try (var lease = pool.tryAcquire(1024).orElseThrow()) {
                    lease.putInterleaved(iq, 0, 0, 1024);
                    lease.publish(0, 1024);
                    try (var block = LeasedSampleBlock.from(lease, blockIndex * 1024L,
                            blockIndex * 128_000_000L, 8000)) {
                        recorder.offer(block);
                        if (scanner != null) scanner.offer(block);
                    }
                }
            }
            recorder.close();
            if (scanner != null) scanner.close();
            assertNull(recorder.failure());
            assertTrue(recorder.complete());
            assertEquals(0, pool.statistics().outstandingLeases());
            return Files.readAllBytes(recorder.file());
        }
    }
}
