package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleSource;
import eu.dariolucia.jsatdecode.api.source.ManagedSampleSource;
import eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/** Local paced replay through existing file-source services, without Swing. */
public final class ReplayScanner {
    private ReplayScanner() { }

    /**
     * Replays a bounded CS16 or CF32 segment and prints relative-frequency
     * observations as CSV. Usage: format file sampleRate startSample length,
     * followed by zero to four groups of offsetHz bandwidthHz decimation taps
     * historySamples. Channel status is reported separately on stderr.
     * Processing runs asynchronously and analysis drops are reported; this is
     * not a lossless offline qualification harness. No file is written.
     * @param args five positional arguments as described above
     * @throws Exception for invalid settings, source failure or interrupted replay
     */
    public static void main(String[] args) throws Exception {
        if (args.length < 5 || (args.length - 5) % 5 != 0 || args.length > 25
                || !(args[0].equals("cs16") || args[0].equals("cf32")))
            throw new IllegalArgumentException("Usage: ReplayScanner cs16|cf32 file sampleRate startSample length [offsetHz bandwidthHz decimation taps historySamples]...");
        double rate = Double.parseDouble(args[2]);
        long start = Long.parseLong(args[3]), length = Long.parseLong(args[4]);
        if (!Double.isFinite(rate) || rate <= 0 || start < 0 || length < 1 || length > 100_000_000
                || length / rate > 120)
            throw new IllegalArgumentException("Invalid replay bounds; maximum length is 100 million samples or 120 seconds");
        List<SampleSourceFactory> matches = ServiceLoader.load(SampleSourceFactory.class).stream()
                .map(ServiceLoader.Provider::get).filter(f -> f.descriptor().id().equals(args[0])).toList();
        if (matches.size() != 1) throw new IllegalStateException("Expected exactly one " + args[0] + " source provider");
        var config = new Configuration(Map.of("file", args[1], "sample_rate", rate, "start_offset", start,
                "length", length, "block_samples", 4096, "realtime", true));
        try (var source = matches.getFirst().create(config); var ingress = StandardScannerFactory.openIngress(rate)) {
            for (int i = 5; i < args.length; i += 5) {
                var channel = new ChannelBank.Config(Double.parseDouble(args[i]), Double.parseDouble(args[i + 1]),
                        Integer.parseInt(args[i + 2]), Integer.parseInt(args[i + 3]), Integer.parseInt(args[i + 4]));
                System.err.println("channel_opened=" + ingress.openChannel(channel) + ",offset_hz=" + channel.offsetHz()
                        + ",bandwidth_hz=" + channel.bandwidthHz());
            }
            if (source instanceof LeasedSampleSource leased) leased.setLeasedSampleSink(ingress::offer);
            else source.setSampleSink(ingress::offer);
            source.start();
            System.out.println("first_sample,generation,id,state,center_offset_hz,peak_offset_hz,threshold_width_hz,relative_excess_power,edge,method");
            long[] last = {-1, -1};
            while (true) {
                if (ingress.failure() != null) throw new IllegalStateException("Scanner worker failed", ingress.failure());
                printLatest(ingress.latest(), last);
                if (source.state() != ComponentState.RUNNING && source.state() != ComponentState.STARTING
                        && ingress.retainedBytes() == 0) {
                    // The final publication can occur between the first read and the drain check.
                    printLatest(ingress.latest(), last);
                    break;
                }
                Thread.sleep(100);
            }
            if (source instanceof ManagedSampleSource managed && managed.failure().isPresent())
                throw new IllegalStateException("Source failed", managed.failure().orElseThrow());
            if (ingress.failure() != null) throw new IllegalStateException("Scanner worker failed", ingress.failure());
            System.err.println("analysis_dropped_blocks=" + ingress.droppedBlocks());
            System.err.println("analysis_drop_lock=" + ingress.lockDrops() + ",queue=" + ingress.queueDrops()
                    + ",bytes=" + ingress.budgetDrops());
            System.err.println("analysis_accepted_blocks=" + ingress.acceptedBlocks() + ",processed_blocks="
                    + ingress.processedBlocks() + ",fft_windows=" + ingress.observedWindows()
                    + ",track_events=" + ingress.candidateEvents());
            for (var channel : ingress.channels())
                System.err.println("channel_id=" + channel.id() + ",retained_samples=" + channel.retainedSamples()
                        + ",valid_samples=" + channel.validSamples() + ",generation=" + channel.generation()
                        + ",relative_power=" + channel.latestMeanPower());
        }
    }

    private static void printLatest(StreamingScanner.Batch batch, long[] last) {
        if (batch == null || batch.observations().isEmpty()) return;
        var observation = batch.observations().getLast();
        if (observation.firstSample() == last[0] && observation.generation() == last[1]) return;
        for (var track : observation.tracks().tracks()) {
            var r = track.region();
            System.out.printf(java.util.Locale.ROOT, "%d,%d,%d,%s,%.6f,%.6f,%.6f,%.12g,%s,%s%n",
                    observation.firstSample(), observation.generation(), track.id(), track.status(),
                    r.centerOffsetHz(), r.peakOffsetHz(), r.thresholdWidthHz(), r.excessPower(), r.touchesEdge(), r.method());
        }
        last[0] = observation.firstSample(); last[1] = observation.generation();
    }
}
