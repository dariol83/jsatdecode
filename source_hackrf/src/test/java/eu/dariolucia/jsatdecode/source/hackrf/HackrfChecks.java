package eu.dariolucia.jsatdecode.source.hackrf;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.source.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Standalone checks, runnable with or without the Maven/JUnit adapter. */
public final class HackrfChecks {
    private static Configuration config(Map<String, ?> values) { return new Configuration(values); }
    private static void check(boolean condition, String detail) { if (!condition) throw new AssertionError(detail); }
    private static void expect(Class<? extends Throwable> type, Runnable task) {
        try { task.run(); } catch (Throwable e) {
            if (type.isInstance(e)) return;
            throw new AssertionError("Expected " + type + ", got " + e, e);
        }
        throw new AssertionError("Expected " + type);
    }

    static void configuration() {
        var factory = new HackrfSourceFactory();
        check(factory.descriptor().id().equals("hackrf"), "source id");
        check(ServiceLoader.load(SampleSourceFactory.class).stream().anyMatch(p -> p.get().descriptor().id().equals("hackrf")), "SPI");
        try (var source = factory.create(config(Map.of()))) {
            check(source.state() == ComponentState.CONFIGURED, "inert factory");
            source.close();
            check(source.state() == ComponentState.CLOSED, "close before start");
        }
        for (var entry : Map.of("lna_gain", 17, "vga_gain", 3, "frequency", 0, "sample_rate", 21000000,
                "bandwidth", 1234567, "queue_blocks", 1, "pool_bytes", 8).entrySet())
            expect(ConfigurationException.class, () -> factory.create(config(Map.of(entry.getKey(), entry.getValue()))));
        expect(ConfigurationException.class, () -> factory.create(config(Map.of("unknown", true))));
        expect(ConfigurationException.class, () -> factory.create(config(Map.of("bandwidth", 10000000))));
        expect(ConfigurationException.class, () -> factory.create(config(Map.of("queue_blocks", 1024, "block_samples", 262144))));
        System.out.println("Configuration, discovery and pre-start lifecycle passed");
    }

    private static HackrfSampleSource source(String library, String serial, Map<String, ?> extra) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("library", library);
        values.put("serial", serial);
        values.put("block_samples", 256);
        values.put("queue_blocks", 512);
        values.put("bandwidth", 1750000);
        values.put("read_timeout_ms", 500);
        values.putAll(extra);
        return new HackrfSampleSource(config(values));
    }

    static void nativeChecks(String library) throws Exception {
        legacy(library);
        leased(library);
        startFailure(library, "fail_open");
        startFailure(library, "bad_config");
        startFailure(library, "bad_start");
        failedStream(library, "malformed", Map.of(), "transfer length");
        failedStream(library, "stall", Map.of(), "No HackRF USB data");
        failedStream(library, "disconnect", Map.of(), "stream stopped");
        failedStream(library, "flood", Map.of("queue_blocks", 4), "queue exhausted");
        runtimeFailure(library);
        poolExhaustion(library);
        sinkFailure(library);
        missingLibrary(library);
        legacy(library); // resources and global session reusable
        System.out.println("Native callback, lifecycle and failure checks passed");
    }

    private static void legacy(String library) throws Exception {
        try (var source = source(library, "", Map.of("bias_tee", true))) {
            CountDownLatch delivered = new CountDownLatch(3);
            List<ComplexSampleBlock> blocks = new ArrayList<>();
            source.setSampleSink(b -> {
                if (blocks.size() < 3) { blocks.add(b); delivered.countDown(); }
            });
            source.start();
            check(delivered.await(3, TimeUnit.SECONDS), "legacy delivery");
            // Another source must not tear down the active native session.
            try (var other = source(library, "", Map.of())) {
                other.setSampleSink(b -> {});
                expect(SourceException.class, other::start);
            }
            source.updateConfiguration(config(Map.of("frequency", 2256220000L, "lna_gain", 24, "vga_gain", 20, "amp_enable", true, "bias_tee", false)));
            expect(ConfigurationException.class, () -> source.updateConfiguration(config(Map.of("sample_rate", 4000000))));
            expect(ConfigurationException.class, () -> source.updateConfiguration(config(Map.of("lna_gain", 3, "frequency", 123456789))));
            check(source.failure().isEmpty(), "invalid batch must not perform native I/O");
            source.stop();
            check(source.state() == ComponentState.STOPPED, "normal stop " + source.failure());
            check(blocks.size() == 3, "blocks");
            for (int i=0;i<3;i++) {
                ComplexSampleBlock b=blocks.get(i);
                check(b.complexSamples()==256 && b.sampleIndex()==256L*i && b.sampleRate()==8000000, "block metadata");
                check(b.i(0)==-1 && b.q(0)==127/128f && b.i(1)==0 && b.q(1)==-1/128f, "CS8 normalization and copied data");
                check(b.timestampNanos()-blocks.getFirst().timestampNanos()==32000L*i, "sample clock");
            }
        }
        System.out.println("Legacy, cross-transfer assembly, runtime update, exclusive session and normal shutdown passed");
    }

    private static void leased(String library) throws Exception {
        AtomicReference<LeasedSampleBlock> retained = new AtomicReference<>();
        try (var source = source(library, "", Map.of())) {
            source.setLeasedSampleSink(b -> {
                retained.set(b.retain());
                source.requestStop();
            });
            source.start();
            check(source.awaitCompletion(Duration.ofSeconds(3)), "callback-safe stop");
            check(source.state() == ComponentState.STOPPED, "leased stop: " + source.failure());
            try (LeasedSampleBlock b=retained.get()) {
                check(b != null && b.sampleIndex()==0 && b.toComplexSampleBlock().i(0)==-1, "retained lease after source stop");
            }
            check(source.leasedStatistics().orElseThrow().deliveredBlocks()==1, "leased statistics");
        }
        System.out.println("Pooled delivery, retention and callback-safe stop passed");
    }

    private static void startFailure(String library, String serial) {
        try (var source = source(library, serial, Map.of())) {
            source.setSampleSink(b -> {});
            expect(SourceException.class, source::start);
            check(source.state()==ComponentState.FAILED && source.failure().isPresent(), "startup failure " + serial);
        }
    }

    private static void failedStream(String library, String serial, Map<String, ?> extra, String expected) throws Exception {
        try (var source = source(library, serial, extra)) {
            source.setSampleSink(b -> {
                if (serial.equals("flood")) {
                    try { Thread.sleep(100); } catch (InterruptedException e) { throw new AssertionError(e); }
                }
            });
            try { source.start(); } catch (SourceException e) { /* asynchronous failure may arrive during startup */ }
            check(source.awaitCompletion(Duration.ofSeconds(4)), "stream completion " + serial);
            check(source.state()==ComponentState.FAILED && source.failure().orElseThrow().getMessage().contains(expected),
                    "failure " + serial + ": " + source.failure());
        }
    }

    private static void runtimeFailure(String library) throws Exception {
        try (var source = source(library, "", Map.of())) {
            source.setSampleSink(b -> {});
            source.start();
            expect(SourceException.class, () -> source.updateConfiguration(config(Map.of("frequency", 123456789))));
            check(source.awaitCompletion(Duration.ofSeconds(3)) && source.state()==ComponentState.FAILED, "runtime hardware failure");
            check(source.failure().orElseThrow().getMessage().contains("hackrf_set_freq"), "failed command");
        }
    }

    private static void poolExhaustion(String library) throws Exception {
        AtomicReference<LeasedSampleBlock> retained = new AtomicReference<>();
        try (var source = source(library, "", Map.of("pool_bytes", 2048))) {
            source.setLeasedSampleSink(b -> retained.set(b.retain()));
            source.start();
            check(source.awaitCompletion(Duration.ofSeconds(3)) && source.state()==ComponentState.FAILED, "pool failure");
            check(source.failure().orElseThrow().getMessage().contains("pool exhausted"), "pool exhaustion diagnostic");
        } finally { if (retained.get()!=null) retained.get().close(); }
    }

    private static void sinkFailure(String library) throws Exception {
        try (var source = source(library, "", Map.of())) {
            source.setSampleSink(b -> { throw new IllegalStateException("test sink"); });
            source.start();
            check(source.awaitCompletion(Duration.ofSeconds(3)) && source.state()==ComponentState.FAILED, "sink failure");
            check(source.failure().orElseThrow().getMessage().equals("test sink"), "original sink error");
        }
    }

    private static void missingLibrary(String library) {
        try (var source = source(library + ".missing", "", Map.of())) {
            source.setSampleSink(b -> {});
            expect(SourceException.class, source::start);
            check(source.state()==ComponentState.FAILED, "missing native library");
        }
    }

    public static void main(String[] args) throws Exception {
        configuration();
        if (args.length == 1) nativeChecks(args[0]);
    }
}
