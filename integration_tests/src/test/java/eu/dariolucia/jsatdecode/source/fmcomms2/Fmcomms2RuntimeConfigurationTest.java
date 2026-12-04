package eu.dariolucia.jsatdecode.source.fmcomms2;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.SourceException;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Real local IIOD transactions, including a streaming socket blocked in READBUF. */
class Fmcomms2RuntimeConfigurationTest {
    /** Verifies W1C framing and cached observations while streaming is blocked. */
    @Test
    void overflowDiagnosticsUseSeparateConnectionAndClearOnlyOverflow() throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = diagnosticSource(peer, true)) {
            peer.debug = true;
            source.setSampleSink(block -> { });
            source.start();
            assertTrue(peer.readPending.await(5, TimeUnit.SECONDS));
            await(() -> "ACTIVE".equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.state")));
            peer.status.set("0x80000002");
            await(() -> Long.valueOf(0x80000002L).equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.last_status")));
            assertEquals(0L, source.monitoringSnapshot().values().get("source.rx_fifo_overflow.observations"));
            peer.status.set("0x80000006");
            await(() -> Long.valueOf(1).equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.clears")));
            assertEquals(1L, source.monitoringSnapshot().values().get("source.rx_fifo_overflow.observations"));
            assertEquals(List.of("0x80000088 0x00000004"), peer.clears);
            source.updateConfiguration(new Configuration(Map.of("frequency", 145000000L)));
            source.stop();
            assertEquals(1L, source.monitoringSnapshot().values().get("source.rx_fifo_overflow.observations"));
        }
    }

    /** Reporting-only mode counts a sticky assertion once and rearms on zero. */
    @Test
    void overflowReportingOnlyAndFailure() throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = diagnosticSource(peer, false)) {
            peer.debug = true;
            source.setSampleSink(block -> { });
            source.start();
            await(() -> "ACTIVE".equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.state")));
            peer.status.set("4");
            await(() -> Long.valueOf(1).equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.observations")));
            Thread.sleep(200);
            assertEquals(1L, source.monitoringSnapshot().values().get("source.rx_fifo_overflow.observations"));
            assertTrue(peer.clears.isEmpty());
            peer.status.set("0");
            await(() -> Long.valueOf(0).equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.last_status")));
            peer.status.set("6");
            await(() -> Long.valueOf(2).equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.observations")));
            peer.status.set("invalid");
            await(() -> "ERROR".equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.state")));
            assertEquals(1L, source.monitoringSnapshot().values().get("source.rx_fifo_overflow.errors"));
            assertEquals(ComponentState.RUNNING, source.state());
        }
    }

    /** Unsupported firmware never receives a debug transaction. */
    @Test
    void missingDebugCapabilityIsUnavailable() throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = diagnosticSource(peer, true)) {
            source.setSampleSink(block -> { });
            source.start();
            assertEquals("UNAVAILABLE", source.monitoringSnapshot().values().get("source.rx_fifo_overflow.state"));
            assertEquals(1, peer.connections.get());
            assertTrue(peer.requests.stream().noneMatch(s -> s.contains("DEBUG")));
        }
    }

    /** A failed W1C retains the observation and does not increment clears. */
    @Test
    void failedClearIsReportedWithoutFailingAcquisition() throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = diagnosticSource(peer, true)) {
            peer.debug = true;
            source.setSampleSink(block -> { });
            source.start();
            await(() -> "ACTIVE".equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.state")));
            peer.failClear = true;
            peer.status.set("4");
            await(() -> "ERROR".equals(source.monitoringSnapshot().values().get("source.rx_fifo_overflow.state")));
            assertEquals(1L, source.monitoringSnapshot().values().get("source.rx_fifo_overflow.observations"));
            assertEquals(0L, source.monitoringSnapshot().values().get("source.rx_fifo_overflow.clears"));
            assertEquals(ComponentState.RUNNING, source.state());
        }
    }

    /** Cancelling closes a diagnostic connection blocked on a response. */
    @Test
    void stopCancelsBlockedDiagnosticConnection() throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = diagnosticSource(peer, true)) {
            peer.debug = true;
            peer.pauseDebug = true;
            source.setSampleSink(block -> { });
            source.start();
            assertTrue(peer.debugPending.await(5, TimeUnit.SECONDS));
            source.requestStop();
            source.stop();
            assertTrue(source.failure().isEmpty());
            assertFalse(Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.isAlive() && t.getName().equals("jsatdecode-fmcomms2-overflow-diagnostics")));
        }
    }

    private static Fmcomms2SampleSource diagnosticSource(Peer peer, boolean clear) {
        return new Fmcomms2SourceFactory().create(new Configuration(Map.of("uri", "ip:127.0.0.1:" + peer.port(),
                "frequency", 137100000L, "buffer_size", 8, "block_samples", 8,
                "diagnostics.rx_overflow.enabled", true, "diagnostics.rx_overflow.poll_ms", 50,
                "diagnostics.rx_overflow.clear", clear)));
    }

    private static void await(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(10);
        assertTrue(condition.getAsBoolean(), "Timed out waiting for diagnostics");
    }
    @Test
    void runtimeUpdatesUseIndependentControlAndPreserveTheSampleClock() throws Exception {
        runtimeUpdates(false);
    }

    @Test
    void leasedRuntimeUpdatesPreserveTheSampleClock() throws Exception {
        runtimeUpdates(true);
    }

    private void runtimeUpdates(boolean leased) throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = source(peer)) {
            BlockingQueue<ComplexSampleBlock> blocks = new LinkedBlockingQueue<>();
            if (leased) source.setLeasedSampleSink(block -> blocks.add(block.toComplexSampleBlock()));
            else source.setSampleSink(blocks::add);
            assertThrows(IllegalStateException.class, () -> source.updateConfiguration(new Configuration(Map.of("frequency", 145000000L))));
            source.start();
            assertTrue(peer.readPending.await(5, TimeUnit.SECONDS));
            assertEquals(1, peer.connections.get());
            assertThrows(ConfigurationException.class, () -> source.updateConfiguration(new Configuration(Map.of("sample_rate", 4000000))));
            assertThrows(ConfigurationException.class, () -> source.updateConfiguration(new Configuration(Map.of("manual_gain1", 74))));
            assertThrows(ConfigurationException.class, () -> source.updateConfiguration(new Configuration(Map.of("frequency", 1L, "bandwidth", 1000000))));
            assertEquals(1, peer.connections.get(), "Invalid requests must not open a control connection");
            assertEquals(ComponentState.RUNNING, source.state());
            peer.permits.release();
            ComplexSampleBlock first = blocks.poll(5, TimeUnit.SECONDS);
            assertNotNull(first);
            source.updateConfiguration(new Configuration(Map.of("frequency", 145000000L, "bandwidth", 1000000,
                    "gain1", "manual", "manual_gain1", 42.5)));
            assertEquals(2, peer.connections.get());
            assertEquals("145000000", peer.value("iio:device0 OUTPUT altvoltage0 frequency"));
            assertEquals("1000000", peer.value("iio:device0 INPUT voltage0 rf_bandwidth"));
            assertEquals("manual", peer.value("iio:device0 INPUT voltage0 gain_control_mode"));
            assertEquals("42.5", peer.value("iio:device0 INPUT voltage0 hardwaregain"));
            assertEquals(145000000.0, source.monitoringSnapshot().values().get("source.center_frequency"));
            assertEquals(1, peer.requests.stream().filter(s -> s.contains(" OPEN ")).count());
            assertFalse(peer.requests.stream().anyMatch(s -> s.startsWith("1 READBUF") || s.startsWith("1 OPEN")));
            source.updateConfiguration(new Configuration(Map.of("manual_gain2", 50, "gain2", "manual")));
            assertNull(peer.attributes.get("iio:device0 INPUT voltage1 hardwaregain"), "Inactive receiver must not be written");
            peer.permits.release();
            ComplexSampleBlock second = blocks.poll(5, TimeUnit.SECONDS);
            assertNotNull(second);
            assertEquals(first.sampleIndex() + first.complexSamples(), second.sampleIndex());
            assertEquals((long) (second.sampleIndex() / 3000000.0 * 1e9), second.timestampNanos() - first.timestampNanos());
            assertEquals(first.sampleRate(), second.sampleRate());
            assertEquals(first.i(0), second.i(0));
            assertEquals(first.q(0), second.q(0));
            source.stop();
            assertTrue(source.failure().isEmpty());
            if (leased) assertEquals(0, source.leasedStatistics().orElseThrow().pool().outstandingLeases());
            assertThrows(IllegalStateException.class, () -> source.updateConfiguration(new Configuration(Map.of("frequency", 146000000L))));
        }
    }

    @Test
    void hardwareFailureFailsAndCancelsAcquisitionInsteadOfAcknowledgingPartialChanges() throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = source(peer)) {
            source.setLeasedSampleSink(block -> { });
            source.start();
            assertTrue(peer.readPending.await(5, TimeUnit.SECONDS));
            peer.rejectAttribute = "rf_bandwidth";
            assertThrows(SourceException.class, () -> source.updateConfiguration(new Configuration(Map.of("frequency", 145000000L, "bandwidth", 1000000))));
            assertTrue(source.awaitCompletion(Duration.ofSeconds(5)));
            assertEquals(ComponentState.FAILED, source.state());
            assertTrue(source.failure().isPresent());
        }
    }

    @Test
    void cancellationAlsoClosesABlockedRuntimeControlConnection() throws Exception {
        try (Peer peer = new Peer(); Fmcomms2SampleSource source = source(peer);
             ExecutorService owner = Executors.newSingleThreadExecutor()) {
            source.setLeasedSampleSink(block -> { });
            source.start();
            peer.pauseControl = true;
            Future<?> update = owner.submit(() -> source.updateConfiguration(new Configuration(Map.of("frequency", 145000000L))));
            assertTrue(peer.controlPending.await(5, TimeUnit.SECONDS));
            source.requestStop();
            ExecutionException failure = assertThrows(ExecutionException.class, () -> update.get(5, TimeUnit.SECONDS));
            assertInstanceOf(SourceException.class, failure.getCause());
            source.stop();
            assertTrue(source.failure().isEmpty(), "Intentional cancellation must not fail acquisition");
        }
    }

    private static Fmcomms2SampleSource source(Peer peer) {
        return new Fmcomms2SourceFactory().create(new Configuration(Map.of("uri", "ip:127.0.0.1:" + peer.port(),
                "frequency", 137100000L, "buffer_size", 8, "block_samples", 8)));
    }

    private static final class Peer implements AutoCloseable {
        final ServerSocket server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
        final ExecutorService clients = Executors.newCachedThreadPool();
        final List<Socket> sockets = new CopyOnWriteArrayList<>();
        final List<String> requests = new CopyOnWriteArrayList<>();
        final Map<String, byte[]> attributes = new ConcurrentHashMap<>();
        final AtomicInteger connections = new AtomicInteger();
        final CountDownLatch readPending = new CountDownLatch(1), controlPending = new CountDownLatch(1);
        final Semaphore permits = new Semaphore(0);
        final Thread acceptor;
        volatile String rejectAttribute;
        volatile boolean pauseControl, closing;
        volatile boolean debug, failClear, pauseDebug;
        final CountDownLatch debugPending = new CountDownLatch(1);
        final AtomicReference<String> status = new AtomicReference<>("0");
        final List<String> clears = new CopyOnWriteArrayList<>();
        volatile Throwable failure;

        Peer() throws IOException {
            acceptor = new Thread(() -> {
                try {
                    while (!closing) {
                        Socket socket = server.accept();
                        sockets.add(socket);
                        int id = connections.getAndIncrement();
                        clients.submit(() -> serve(socket, id));
                    }
                } catch (SocketException e) { if (!closing) failure = e; }
                catch (Throwable e) { failure = e; }
            }, "runtime-iiod-test");
            acceptor.start();
        }

        int port() { return server.getLocalPort(); }
        String value(String name) { return new String(attributes.get(name), StandardCharsets.US_ASCII).replace("\0", ""); }

        void serve(Socket socket, int id) {
            try (socket) {
                socket.setTcpNoDelay(true);
                InputStream input = socket.getInputStream();
                OutputStream output = socket.getOutputStream();
                String mask = "";
                for (String command; (command = line(input)) != null;) {
                    requests.add(id + " " + command);
                    if (id > 0 && pauseControl) {
                        controlPending.countDown();
                        input.read();
                        return;
                    }
                    if (command.startsWith("TIMEOUT ") || command.startsWith("SET ")) send(output, "0\n");
                    else if (command.equals("PRINT")) {
                        String description = Fmcomms2SourceTest.xml("le:S12/16>>0", 0);
                        if (debug) description = description.replace("name='cf-ad9361-lpc'>", "name='cf-ad9361-lpc'><debug-attribute name='direct_reg_access'/>");
                        byte[] xml = description.getBytes(StandardCharsets.UTF_8);
                        send(output, xml.length + "\n"); output.write(xml); send(output, "\n");
                    } else if (command.startsWith("WRITE ")) {
                        int split = command.lastIndexOf(' ');
                        int count = Integer.parseInt(command.substring(split + 1));
                        byte[] bytes = input.readNBytes(count);
                        if (bytes.length != count) throw new EOFException();
                        String attribute = command.substring(6, split);
                        if (attribute.endsWith(" DEBUG direct_reg_access")) {
                            String value = new String(bytes, StandardCharsets.US_ASCII).replace("\0", "");
                            if (pauseDebug) { debugPending.countDown(); input.read(); return; }
                            if (!value.equals("0x80000088")) {
                                clears.add(value);
                                if (failClear) { send(output, "-5\n"); continue; }
                                status.set("0x80000002");
                            }
                            send(output, count + "\n");
                        } else if (rejectAttribute != null && attribute.endsWith(rejectAttribute)) send(output, "-22\n");
                        else { attributes.put(attribute, bytes); send(output, count + "\n"); }
                    } else if (command.startsWith("READ ")) {
                        byte[] bytes = command.endsWith(" DEBUG direct_reg_access") ? status.get().getBytes(StandardCharsets.US_ASCII) : attributes.get(command.substring(5));
                        send(output, bytes.length + "\n"); output.write(bytes); send(output, "\n");
                    } else if (command.startsWith("OPEN ")) { mask = command.split(" ")[3]; send(output, "0\n"); }
                    else if (command.startsWith("READBUF ")) {
                        readPending.countDown();
                        if (!permits.tryAcquire(5, TimeUnit.SECONDS)) throw new IOException("Test did not release a pending read");
                        int count = Integer.parseInt(command.substring(command.lastIndexOf(' ') + 1));
                        ByteBuffer data = ByteBuffer.allocate(count).order(ByteOrder.LITTLE_ENDIAN);
                        while (data.hasRemaining()) data.putShort((short) 256).putShort((short) -128);
                        send(output, count + "\n" + mask + "\n"); output.write(data.array()); output.flush();
                    } else throw new IOException("Unexpected IIOD command: " + command);
                }
            } catch (SocketException e) { /* Source cancellation closes pending reads. */ }
            catch (Throwable e) { if (!closing) failure = e; }
        }

        private static String line(InputStream input) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            for (int value; (value = input.read()) >= 0;) {
                if (value == '\n') return bytes.toString(StandardCharsets.US_ASCII).strip();
                bytes.write(value);
            }
            return null;
        }

        private static void send(OutputStream output, String text) throws IOException {
            output.write(text.getBytes(StandardCharsets.US_ASCII)); output.flush();
        }

        @Override public void close() throws Exception {
            closing = true;
            server.close();
            for (Socket socket : sockets) socket.close();
            permits.release(100);
            clients.shutdownNow();
            assertTrue(clients.awaitTermination(5, TimeUnit.SECONDS));
            acceptor.join(5000);
            assertFalse(acceptor.isAlive());
            if (failure != null) throw new AssertionError("IIOD peer failed", failure);
        }
    }
}
