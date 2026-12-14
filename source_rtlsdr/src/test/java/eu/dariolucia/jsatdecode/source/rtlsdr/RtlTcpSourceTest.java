package eu.dariolucia.jsatdecode.source.rtlsdr;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Deterministic rtl_tcp protocol and managed-process checks without radio hardware or native drivers. */
class RtlTcpSourceTest {
    @TempDir
    Path temporaryDirectory;

    /** Rejects unknown settings, invalid ranges and inconsistent pool sizes before startup. */
    @Test
    void invalidConfiguration() {
        expect(ConfigurationException.class, () -> new RtlTcpSampleSource(new Configuration(Map.of("sample_rate", 1))));
        expect(ConfigurationException.class, () -> new RtlTcpSampleSource(new Configuration(Map.of("typo", 1))));
        expect(ConfigurationException.class, () -> new RtlTcpSampleSource(new Configuration(Map.of("bias_tee", "enabled"))));
        expect(ConfigurationException.class, () -> new RtlTcpSampleSource(new Configuration(Map.of("pool_bytes", 8, "block_samples", 8192))));
        expect(ConfigurationException.class, () -> new RtlTcpSampleSource(new Configuration(Map.of("server.mode", "unmanaged"))));
        expect(ConfigurationException.class, () -> new RtlTcpSampleSource(new Configuration(Map.of("server.arguments", "-a \"bad"))));
        expect(ConfigurationException.class, () -> new RtlTcpSampleSource(new Configuration(Map.of("server.startup_timeout_ms", 1))));
    }

    /** Checks command encoding, CU8 conversion and live updates on the original connection. */
    @Test
    void legacyAndRuntime() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            List<String> commands = new ArrayList<>();
            CountDownLatch sent = new CountDownLatch(1), allowed = new CountDownLatch(1), commandsDone = new CountDownLatch(1);
            AtomicReference<Throwable> serverError = new AtomicReference<>();
            Thread daemon = new Thread(() -> {
                try (Socket client = server.accept()) {
                    client.setSoTimeout(2000);
                    DataOutputStream out = new DataOutputStream(client.getOutputStream());
                    out.writeBytes("RTL0"); out.writeInt(5); out.writeInt(29); out.flush();
                    DataInputStream in = new DataInputStream(client.getInputStream());
                    for (int i = 0; i < 6; i++) commands.add(in.readUnsignedByte() + ":" + in.readInt());
                    out.write(new byte[]{0, (byte) 255, (byte) 128, 127, 64, (byte) 192, 127, (byte) 128});
                    out.flush(); sent.countDown();
                    if (!allowed.await(3, TimeUnit.SECONDS)) throw new AssertionError("Runtime commands not released");
                    for (int i = 0; i < 5; i++) commands.add(in.readUnsignedByte() + ":" + in.readInt());
                    commandsDone.countDown();
                    // Keep the stream open until the test requests cancellation.
                    while (in.read() != -1) { /* wait for close */ }
                } catch (Throwable ex) { serverError.set(ex); sent.countDown(); }
            });
            daemon.start();
            RtlTcpSampleSource source = new RtlTcpSampleSource(new Configuration(Map.of(
                    "host", "127.0.0.1", "port", server.getLocalPort(), "block_samples", 4,
                    "frequency", 1_675_800_000L, "sample_rate", 1_024_000, "gain_mode", "manual",
                    "gain_db", 31.7, "ppm", -2)));
            AtomicReference<ComplexSampleBlock> received = new AtomicReference<>();
            CountDownLatch got = new CountDownLatch(1);
            source.setSampleSink(b -> { received.set(b); got.countDown(); });
            source.start();
            check(got.await(3, TimeUnit.SECONDS), "Missing legacy IQ");
            ComplexSampleBlock b = received.get();
            check(b.sampleIndex() == 0 && b.complexSamples() == 4 && b.sampleRate() == 1_024_000, "Block metadata");
            approx(-1, b.i(0)); approx(1, b.q(0));
            approx(0.5f / 127.5f, b.i(1)); approx(-0.5f / 127.5f, b.q(1));
            expect(ConfigurationException.class, () -> source.updateConfiguration(new Configuration(Map.of("sample_rate", 2_048_000))));
            source.updateConfiguration(new Configuration(Map.of("frequency", 1_675_281_000L,
                    "gain_mode", "auto", "ppm", 3, "rtl_agc", true, "bias_tee", "on")));
            allowed.countDown();
            check(commandsDone.await(3, TimeUnit.SECONDS), "Runtime commands did not arrive");
            check(sent.await(1, TimeUnit.SECONDS), "No payload sent");
            source.requestStop();
            source.stop();
            daemon.join(3000);
            check(!daemon.isAlive(), "Server did not terminate");
            check(serverError.get() == null, "Loopback server failed: " + serverError.get());
            check(commands.equals(List.of("2:1024000", "1:1675800000", "5:-2", "3:1", "4:317", "8:0",
                    "1:1675281000", "5:3", "3:0", "8:1", "14:1")), "Wire commands: " + commands);
            check(source.state() == ComponentState.STOPPED && source.failure().isEmpty(), "Normal stop");
            check(source.monitoringSnapshot().values().get("source.config_verified").equals(false), "No command acknowledgement");
            check(source.monitoringSnapshot().values().get("source.samples").equals(4L), "Sample count");
            source.close();
            check(source.state() == ComponentState.CLOSED, "Close must be terminal");
        }
    }

    /** Retains a leased block across callback-safe cancellation and source shutdown. */
    @Test
    void leasedDelivery() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<Throwable> serverError = new AtomicReference<>();
            Thread daemon = new Thread(() -> {
                try (Socket c = server.accept()) {
                    c.setSoTimeout(3000);
                    DataOutputStream out = new DataOutputStream(c.getOutputStream());
                    out.writeBytes("RTL0"); out.writeInt(1); out.writeInt(14); out.flush();
                    DataInputStream in = new DataInputStream(c.getInputStream());
                    for (int i = 0; i < 5; i++) { in.readUnsignedByte(); in.readInt(); }
                    out.write(new byte[]{0, (byte) 255, 127, (byte) 128}); out.flush();
                    while (in.read() != -1) { }
                } catch (Throwable e) { serverError.set(e); }
            });
            daemon.start();
            RtlTcpSampleSource source = new RtlTcpSampleSource(new Configuration(Map.of("port", server.getLocalPort(),
                    "block_samples", 2, "gain_mode", "auto")));
            AtomicReference<LeasedSampleBlock> retained = new AtomicReference<>();
            CountDownLatch delivered = new CountDownLatch(1);
            source.setLeasedSampleSink(block -> {
                retained.set(block.retain());
                source.requestStop();
                delivered.countDown();
            });
            source.start();
            check(delivered.await(3, TimeUnit.SECONDS), "Missing leased IQ");
            source.stop();
            check(source.failure().isEmpty(), "Intentional callback cancellation failed");
            try (LeasedSampleBlock block = retained.get()) {
                block.withView(view -> { approx(-1f, view.i(0)); approx(1f, view.q(0)); });
            }
            check(source.leasedStatistics().orElseThrow().deliveredBlocks() == 1, "Leased block accounting");
            source.close();
            daemon.join(3000);
            // Client close may race a server-side pending read, which is not an acquisition error.
            check(!daemon.isAlive(), "Server thread leaked");
        }
    }

    /** A malformed handshake fails acquisition without attempting to launch a replacement server. */
    @Test
    void invalidHandshake() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread daemon = new Thread(() -> {
                try (Socket c = server.accept()) {
                    DataOutputStream out = new DataOutputStream(c.getOutputStream());
                    out.writeBytes("BAD0"); out.writeInt(0); out.writeInt(0); out.flush();
                } catch (IOException ignored) { }
            });
            daemon.start();
            RtlTcpSampleSource source = new RtlTcpSampleSource(new Configuration(Map.of("port", server.getLocalPort(), "server.mode", "auto",
                    "server.executable", "nonexistent-on-purpose")));
            source.setSampleSink(b -> { });
            expect(RuntimeException.class, source::start);
            check(source.state() == ComponentState.FAILED && source.failure().isPresent(), "Bad handshake must fail");
            check(Boolean.FALSE.equals(source.monitoringSnapshot().values().get("source.server.owned")),
                    "Bad handshake must not launch another server");
            source.close(); daemon.join(3000);
        }
    }

    /** A truncated IQ pair fails the source without delivering a partial block. */
    @Test
    void unexpectedEof() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread daemon = new Thread(() -> {
                try (Socket c = server.accept()) {
                    DataOutputStream out = new DataOutputStream(c.getOutputStream());
                    out.writeBytes("RTL0"); out.writeInt(5); out.writeInt(29); out.flush();
                    DataInputStream in = new DataInputStream(c.getInputStream());
                    for (int i = 0; i < 5; i++) { in.readUnsignedByte(); in.readInt(); }
                    out.write(new byte[]{0, 0, 0}); out.flush();
                } catch (IOException ignored) { }
            });
            daemon.start();
            RtlTcpSampleSource source = new RtlTcpSampleSource(new Configuration(Map.of("port", server.getLocalPort(), "block_samples", 4)));
            source.setSampleSink(b -> { throw new AssertionError("No complete IQ available"); });
            source.start();
            check(source.awaitCompletion(Duration.ofSeconds(3)), "Truncated block did not terminate");
            check(source.state() == ComponentState.FAILED && source.failure().isPresent(), "Truncated pair must fail");
            source.close(); daemon.join(3000);
        }
    }

    /** Checks shell-free quoting, literal Windows paths and argument placeholder validation. */
    @Test
    void argumentParsing() {
        List<String> parsed = RtlTcpLaunchSettings.parseArguments("-a 127.0.0.1 -p {port} --name \"Nooelec Smart Tee\" --path 'C:\\Program Files\\rtl_tcp'");
        check(parsed.equals(List.of("-a", "127.0.0.1", "-p", "{port}", "--name", "Nooelec Smart Tee", "--path", "C:\\Program Files\\rtl_tcp")),
                "Quoting or backslash parsing: " + parsed);
        var cfg = RtlTcpLaunchSettings.read(new Configuration(Map.of("server.arguments", "-a {host} -p {port} -f {frequency} -s {sample_rate}")));
        check(cfg.command("127.0.0.1", 1234, 1675_000_000L, 2_048_000).equals(
                List.of(cfg.executable(), "-a", "127.0.0.1", "-p", "1234", "-f", "1675000000", "-s", "2048000")),
                "Placeholder expansion");
        expect(ConfigurationException.class, () -> RtlTcpLaunchSettings.read(new Configuration(Map.of(
                "server.arguments", "-p {unknown}"))).command("127.0.0.1", 1234, 100000000, 2048000));
    }

    /** Auto mode reuses an existing server without assuming ownership of its process. */
    @Test
    void attachExistingServer() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread daemon = new Thread(() -> {
                try (Socket client = server.accept()) {
                    var out = new DataOutputStream(client.getOutputStream());
                    out.writeBytes("RTL0"); out.writeInt(5); out.writeInt(29); out.flush();
                    var in = new DataInputStream(client.getInputStream());
                    for (int i = 0; i < 5; i++) { in.readUnsignedByte(); in.readInt(); }
                    out.write(new byte[]{0, (byte) 255}); out.flush();
                    while (in.read() != -1) { }
                } catch (IOException ignored) { }
            });
            daemon.start();
            // Deliberately nonexistent executable: attach must not attempt launch.
            var source = new RtlTcpSampleSource(new Configuration(Map.of(
                    "port", server.getLocalPort(), "server.mode", "auto", "server.executable", "nonexistent-rtl_tcp-executable",
                    "block_samples", 1)));
            CountDownLatch seen = new CountDownLatch(1);
            source.setSampleSink(b -> seen.countDown());
            source.start();
            check(seen.await(3, TimeUnit.SECONDS), "Existing server was not used");
            check(Boolean.FALSE.equals(source.monitoringSnapshot().values().get("source.server.owned")), "Attached server must not be owned");
            check(source.monitoringSnapshot().values().get("source.server.pid").equals(0L), "Attached server has no managed PID");
            source.stop(); source.close(); daemon.join(3000);
            check(!daemon.isAlive(), "Existing server was not disconnected cleanly");
        }
    }

    /** Starts a Java server fixture, receives IQ, captures logs and terminates the owned child. */
    @Test
    void autoLaunchAndShutdown() throws Exception {
        int port = freePort();
        Path work = Files.createDirectory(temporaryDirectory.resolve("managed startup with spaces"));
        Path log = work.resolve("server output.log");
        Map<String, Object> values = managedProperties(port, "normal", work, log);
        var source = new RtlTcpSampleSource(new Configuration(values));
        CountDownLatch got = new CountDownLatch(1);
        source.setSampleSink(b -> {
            check(b.complexSamples() == 4 && b.i(0) == -1f && b.q(0) == 1f, "Managed child sample conversion");
            got.countDown();
        });
        source.start();
        check(got.await(3, TimeUnit.SECONDS), "Child source did not deliver IQ");
        Map<String, Object> report = source.monitoringSnapshot().values();
        long pid = (Long) report.get("source.server.pid");
        check(pid > 0 && Boolean.TRUE.equals(report.get("source.server.owned")), "Missing owned child PID");
        source.stop();
        check(source.state() == ComponentState.STOPPED && source.failure().isEmpty(), "Clean managed shutdown");
        check(Boolean.FALSE.equals(source.monitoringSnapshot().values().get("source.server.alive")), "Owned child still running");
        check(!ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "Owned child leaked");
        check(Files.readString(log).contains("marker=two words"), "Quoted override arguments/logging not applied");
        source.close();
    }

    /** An early child exit reports its exit code and leaves no running owned process. */
    @Test
    void autoLaunchFailure() throws Exception {
        Path work = Files.createDirectory(temporaryDirectory.resolve("failure"));
        Path log = work.resolve("rtl_tcp.log");
        var source = new RtlTcpSampleSource(new Configuration(managedProperties(freePort(), "exit", work, log)));
        source.setSampleSink(b -> { });
        expect(RuntimeException.class, source::start);
        check(source.state() == ComponentState.FAILED && source.failure().isPresent(), "Premature process failure must surface");
        check(source.failure().get().getMessage().contains("exit code 17"), "Missing process exit diagnosis: " + source.failure());
        check(Boolean.FALSE.equals(source.monitoringSnapshot().values().get("source.server.alive")), "Failed child leaked");
        source.close();
    }

    /** A child that never listens is terminated when the startup deadline expires. */
    @Test
    void autoLaunchTimeout() throws Exception {
        Path work = Files.createDirectory(temporaryDirectory.resolve("timeout"));
        Map<String, Object> values = managedProperties(freePort(), "sleep", work, work.resolve("rtl_tcp.log"));
        values.put("server.startup_timeout_ms", 250);
        var source = new RtlTcpSampleSource(new Configuration(values));
        source.setSampleSink(b -> { });
        expect(RuntimeException.class, source::start);
        check(source.failure().isPresent() && source.failure().get().getMessage().contains("did not become available"),
                "Missing child startup timeout diagnosis: " + source.failure());
        long pid = (Long) source.monitoringSnapshot().values().get("source.server.pid");
        check(pid > 0 && !ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "Timed-out child leaked");
        source.close();
    }

    /** A missing executable fails startup without claiming process ownership. */
    @Test
    void missingExecutable() throws Exception {
        var cfg = new Configuration(Map.of("server.mode", "auto", "port", freePort(),
                "server.executable", "definitely-missing-rtl-tcp-8765", "server.startup_timeout_ms", 200));
        var source = new RtlTcpSampleSource(cfg);
        source.setSampleSink(b -> { });
        expect(RuntimeException.class, source::start);
        check(source.failure().isPresent() && !Boolean.TRUE.equals(source.monitoringSnapshot().values().get("source.server.owned")),
                "Missing executable must fail without ownership");
        source.close();
    }

    /** Cancelling asynchronous startup releases its worker and managed child. */
    @Test
    void cancelDuringLaunch() throws Exception {
        Path work = Files.createDirectory(temporaryDirectory.resolve("async cancel"));
        var cfg = new Configuration(managedProperties(freePort(), "sleep", work, work.resolve("server.log")));
        var source = new RtlTcpSampleSource(cfg);
        source.setSampleSink(b -> { });
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread starter = new Thread(() -> { try { source.start(); } catch (Throwable t) { error.set(t); } });
        starter.start();
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while ((Long) source.monitoringSnapshot().values().get("source.server.pid") == 0L && System.nanoTime() < until)
            Thread.sleep(10);
        source.requestStop();
        starter.join(3000);
        check(!starter.isAlive() && source.failure().isEmpty(), "Cancellation of startup did not complete: " + error.get());
        source.stop();
        check(!Boolean.TRUE.equals(source.monitoringSnapshot().values().get("source.server.alive")), "Cancelled launch left a live process");
        source.close();
    }

    private static Map<String, Object> managedProperties(int port, String mode, Path work, Path log) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java");
        Path fixture = Path.of(RtlTcpManagedTestServer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("host", "127.0.0.1");
        args.put("port", port);
        args.put("block_samples", 4);
        args.put("server.mode", "auto");
        args.put("server.executable", java.toString());
        args.put("server.arguments", "-cp \"" + fixture + "\" " + RtlTcpManagedTestServer.class.getName()
                + " --port {port} --mode " + mode + " --marker \"two words\"");
        args.put("server.working_directory", work.toString());
        args.put("server.log_file", log.toString());
        args.put("server.startup_timeout_ms", 3000);
        args.put("server.shutdown_timeout_ms", 1000);
        return args;
    }

    private static int freePort() throws IOException {
        try (var socket = new ServerSocket(0)) { return socket.getLocalPort(); }
    }

    private static void approx(float expected, float actual) {
        check(Math.abs(actual - expected) < 0.00001f, "Expected " + expected + ", got " + actual);
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void expect(Class<? extends Throwable> expected, Runnable action) {
        try { action.run(); } catch (Throwable e) {
            if (expected.isInstance(e)) return;
            throw new AssertionError("Wrong exception: " + e, e);
        }
        throw new AssertionError("Expected " + expected.getName());
    }
}
