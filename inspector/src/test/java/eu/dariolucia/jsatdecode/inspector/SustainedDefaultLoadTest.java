package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/** Sustained paced default-load scanner run through the real receiver/recorder path. */
public final class SustainedDefaultLoadTest {
    private static int checks;

    /** Runs the sustained default-load OFF/ON comparison without contacting hardware. */
    public static void main(String[] arguments) throws Exception { run(); }

    /** Compares byte-exact recordings with the production scanner off and on. */
    public static void run() throws Exception {
        for (RecordingFormat format : RecordingFormat.values()) {
            byte[] off = record(format, false);
            byte[] on = record(format, true);
            check(Arrays.equals(off, on), "Sustained IIOD recording byte-identical with default scanner and four channels for " + format);
        }
        System.out.println("JSatInspector sustained default load: " + checks + " checks passed");
    }

    private static InspectorSettings settings() {
        return new InspectorSettings("127.0.0.1:0", 137100000, 2000000, 2_000_000, 1, 42, 16384,
                -140, 0, eu.dariolucia.jsatdecode.dsp.fft.WindowFunction.HANN, 15, 4096, 2, Path.of("."), false, 1280, 850);
    }

    private static byte[] record(RecordingFormat format, boolean scanning) throws Exception {
        int reads = 1024, inputPerRead = 16384, expectedSamples = reads * inputPerRead / 2;
        Path folder = Files.createTempDirectory("jsatinspector-iiod-default-");
        try (InspectorReceiverTest.IiodServer server = new InspectorReceiverTest.IiodServer(reads, true)) {
            InspectorSettings d = settings();
            InspectorSettings configuration = new InspectorSettings("127.0.0.1:" + server.port(), d.frequencyHz(), d.bandwidth(),
                    d.sampleRate(), d.decimation(), d.gain(), d.rxBufferSamples(), d.minDb(), d.maxDb(), d.window(),
                    d.fftRate(), d.fftSize(), d.averaging(), folder, false, d.windowWidth(), d.windowHeight());
            var factory = DiscoveryProviders.discover().providers().stream()
                    .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
            var scannerSettings = SignalScannerFactory.ScannerSettings.defaults(2_000_000);
            CountDownLatch received = new CountDownLatch(1);
            AtomicInteger samples = new AtomicInteger();
            AtomicLong offers = new AtomicLong();
            try (var scanner = scanning ? factory.open(2_000_000, scannerSettings) : null;
                 var receiver = InspectorReceiver.withBorrowedAnalysis(configuration, block -> {
                     if (samples.addAndGet(block.complexSamples()) == expectedSamples) received.countDown();
                 })) {
                long[] channelIds = new long[4];
                double[] offsets = {-300_000, -100_000, 100_000, 300_000};
                if (scanner != null)
                    for (int c = 0; c < 4; c++)
                        channelIds[c] = scanner.openChannel(new SignalScannerFactory.ChannelRequest(offsets[c], 25_000, 32, 1025, 62_500));
                receiver.start();
                Path recording = receiver.startRecording(folder, format);
                if (scanner != null) receiver.setDiscoveryTap(new InspectorReceiver.DiscoveryTap() {
                    public void offer(ComplexSampleBlock block) { offers.incrementAndGet(); scanner.offer(block); }
                    public void offer(eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock block) { offers.incrementAndGet(); scanner.offer(block); }
                    public void offer(eu.dariolucia.jsatdecode.api.source.IqSampleView view,
                                      eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock block) { offers.incrementAndGet(); scanner.offerBorrowed(view, block); }
                });
                server.release.countDown();
                check(received.await(60, TimeUnit.SECONDS), "Sustained default-load input delivers all effective samples: expected="
                        + expectedSamples + " received=" + samples.get() + " reads=" + server.readsSent
                        + " sourceFailure=" + receiver.failure() + " serverFailure=" + server.failure);
                receiver.setDiscoveryTap(null);
                receiver.stopRecording();
                check(receiver.recordingFailure() == null && receiver.failure() == null,
                        "Default scanner load does not disturb acquisition or recording");
                if (scanner != null) {
                    var load = scanner.load();
                    check(offers.get() == load.acceptedBlocks() + scanner.droppedBlocks(),
                            "Every tapped block is accounted: offers=" + offers.get()
                                    + " accepted=" + load.acceptedBlocks() + " dropped=" + scanner.droppedBlocks());
                    // Drop count is a measurement on this shared host, not a hard gate:
                    // a zero-drop claim needs a defined reference computer (P1-G06/G07).
                    check(load.acceptedBlocks() > 0, "Scanner accepted part of the sustained stream");
                    check(scanner.failure() == null, "Default-load scanner remains healthy");
                    check(scanner.channels().size() == 4, "Four channels remain open");
                    for (int c = 0; c < 4; c++) {
                        long id = channelIds[c];
                        var status = scanner.channels().stream().filter(s -> s.id() == id).findFirst().orElseThrow();
                        // Generation advances on analysis-dropped discontinuities; only the
                        // requested offset is stable here.
                        check(status.request().offsetHz() == offsets[c],
                                "Channel " + c + " keeps its requested offset");
                    }
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
                    while (scanner.load().bufferedBytes() != 0 && scanner.failure() == null && System.nanoTime() < deadline)
                        LockSupport.parkNanos(1_000_000);
                    check(scanner.failure() == null && scanner.load().processedBlocks() == scanner.load().acceptedBlocks(),
                            "All accepted analysis input is processed before close");
                }
                System.out.printf(java.util.Locale.ROOT, "IIOD paced default load %s scanner=%s: %d samples, offers=%d, accepted=%d, analysis drops=%d, max producer lag %.3f ms%n",
                        format, scanning, samples.get(), offers.get(), scanner == null ? 0 : scanner.load().acceptedBlocks(),
                        scanner == null ? 0 : scanner.droppedBlocks(), server.maximumLagNanos / 1e6);
                if (scanner != null) scanner.close();
                receiver.close();
                var sourceField = InspectorReceiver.class.getDeclaredField("source");
                sourceField.setAccessible(true);
                var source = (LeasedSampleSource) sourceField.get(receiver);
                var stats = source.leasedStatistics().orElseThrow().pool();
                check(stats.outstandingLeases() == 0 && stats.exhaustions() == 0 && stats.invalidReleases() == 0,
                        "Synthetic source pool drains without exhaustion or invalid release at default load");
                byte[] result = Files.readAllBytes(recording);
                check(result.length == expectedSamples * format.bytesPerComplexSample(), "Sustained default-load recording sample count");
                return result;
            }
        } finally {
            try (var paths = Files.walk(folder)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }
}
