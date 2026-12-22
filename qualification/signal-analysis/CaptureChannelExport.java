import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleSource;
import eu.dariolucia.jsatdecode.api.source.ManagedSampleSource;
import eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;

import java.io.BufferedOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.ServiceLoader;

/** Local, opt-in qualification export through the ordinary source and scanner services. */
public final class CaptureChannelExport {
    private CaptureChannelExport() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 8) throw new IllegalArgumentException(
                "Usage: CaptureChannelExport cs16-file output-cf32 start count offset-hz bandwidth-hz decimation taps");
        Path input = Path.of(args[0]), output = Path.of(args[1]);
        long start = Long.parseLong(args[2]);
        int count = Integer.parseInt(args[3]);
        double offset = Double.parseDouble(args[4]), bandwidth = Double.parseDouble(args[5]);
        int factor = Integer.parseInt(args[6]), taps = Integer.parseInt(args[7]);
        double rate = 1_000_000; // User-reported capture rate; not inferred from the file name.
        if (start < 0 || count < 1 || count > 1_000_000 || factor < 1 || factor > 64)
            throw new IllegalArgumentException("Invalid bounded capture selection");
        int expected = (count + factor - 1) / factor;
        var sourceFactory = ServiceLoader.load(SampleSourceFactory.class).stream().map(ServiceLoader.Provider::get)
                .filter(factory -> factory.descriptor().id().equals("cs16")).findFirst().orElseThrow();
        var scannerFactory = ServiceLoader.load(SignalScannerFactory.class).stream().map(ServiceLoader.Provider::get)
                .filter(factory -> factory.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow();
        var configuration = new Configuration(Map.of("file", input.toString(), "sample_rate", rate,
                "start_offset", start, "length", count, "block_samples", 4096, "realtime", true));
        try (var source = sourceFactory.create(configuration); var scanner = scannerFactory.open(rate)) {
            scanner.setScanning(false);
            long id = scanner.openChannel(new SignalScannerFactory.ChannelRequest(offset, bandwidth, factor, taps, expected));
            if (source instanceof LeasedSampleSource leased) leased.setLeasedSampleSink(scanner::offer);
            else source.setSampleSink(scanner::offer);
            source.start();
            long deadline = System.nanoTime() + 30_000_000_000L;
            while (true) {
                if (scanner.failure() != null) throw new IllegalStateException("Analysis failed", scanner.failure());
                if (scanner.droppedBlocks() != 0) throw new IllegalStateException("Analysis blocks dropped: " + scanner.droppedBlocks());
                if (source instanceof ManagedSampleSource managed && managed.failure().isPresent())
                    throw new IllegalStateException("Source failed", managed.failure().orElseThrow());
                var status = scanner.channels().getFirst();
                if (source.state() == ComponentState.STOPPED && status.retainedSamples() == expected) break;
                if (System.nanoTime() >= deadline) throw new IllegalStateException("Timed out waiting for extracted samples");
                Thread.sleep(5);
            }
            var data = scanner.channelData(id);
            if (data.size() != expected || data.firstInputIndex() != start || data.generation() != 0)
                throw new IllegalStateException("Unexpected extraction extent or continuity");
            try (var file = new BufferedOutputStream(Files.newOutputStream(output,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))) {
                var buffer = ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN);
                for (int i = 0; i < data.size(); i++) {
                    if (buffer.remaining() < 8) { file.write(buffer.array(), 0, buffer.position()); buffer.clear(); }
                    buffer.putFloat(data.i(i)).putFloat(data.q(i));
                }
                file.write(buffer.array(), 0, buffer.position());
            }
            System.out.printf("input_start=%d,input_samples=%d,output_samples=%d,first_input=%d,delay=%d,transient=%d,generation=%d,drops=%d%n",
                    start, count, data.size(), data.firstInputIndex(), data.delayInputSamples(), data.transientSamples(),
                    data.generation(), scanner.droppedBlocks());
        }
    }
}
