package eu.dariolucia.jsatdecode.source.rtlsdr;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
import eu.dariolucia.jsatdecode.core.registry.FactoryRegistry;
import eu.dariolucia.jsatdecode.core.runtime.JSatDecodeRuntime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.UncheckedIOException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises service discovery and the RTL-SDR-to-decoder pipeline using a local rtl_tcp peer. */
class RtlSdrRuntimeIntegrationTest {
    /** Verifies leased CU8 delivery, optional runtime frequency translation and decoded-frame storage. */
    @Test
    void runtimeDiscoversRtlSdrAndProcessesIq(@TempDir Path directory) throws Exception {
        var factories = FactoryRegistry.discover(SampleSourceFactory.class, factory -> factory.descriptor().id());
        assertEquals("rtlsdr", factories.require("rtlsdr").descriptor().id());
        for (int offset : new int[]{0, 512000}) {
            Path output = directory.resolve("frames-" + offset);
            try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                server.setSoTimeout(5000);
                var peer = CompletableFuture.runAsync(() -> {
                    try (var socket = server.accept()) {
                        socket.setSoTimeout(5000);
                        var commands = new DataInputStream(socket.getInputStream());
                        var stream = new DataOutputStream(socket.getOutputStream());
                        stream.writeBytes("RTL0");
                        stream.writeInt(5);
                        stream.writeInt(29);
                        stream.flush();
                        for (int i = 0; i < 5; i++) {
                            commands.readUnsignedByte();
                            commands.readInt();
                        }
                        stream.write(new byte[]{0, (byte) 255, (byte) 255, 0});
                        stream.flush();
                        assertEquals(-1, commands.read(), "Runtime stop must close the acquisition connection");
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
                var configuration = new Configuration(Map.of(
                        "source.type", "rtlsdr", "source.host", "127.0.0.1", "source.port", server.getLocalPort(),
                        "source.block_samples", 2, "source.output_frequency_offset", offset,
                        "decoder.type", "dummy", "distribution.frames.type", "synthetic",
                        "distribution.monitoring.type", "synthetic", "storage.folder", output.toString()));
                try (var runtime = JSatDecodeRuntime.create(configuration)) {
                    runtime.start();
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                    while (!Long.valueOf(2).equals(runtime.monitoringSnapshot().values().get("source.samples"))
                            && System.nanoTime() < deadline) Thread.sleep(5);
                    assertEquals(2L, runtime.monitoringSnapshot().values().get("source.samples"));
                    runtime.stop();
                    assertEquals(ComponentState.STOPPED, runtime.state());
                    assertTrue(runtime.failure().isEmpty());
                }
                peer.get(5, TimeUnit.SECONDS);
            }
            try (var files = Files.list(output)) {
                var recordings = files.toList();
                assertEquals(1, recordings.size());
                try (var input = new DataInputStream(Files.newInputStream(recordings.getFirst()))) {
                    input.skipNBytes(input.readInt()); // Frame topic.
                    input.skipNBytes(input.readInt()); // CBOR metadata.
                    assertEquals(16, input.readInt());
                    var iq = ByteBuffer.wrap(input.readNBytes(16)).order(ByteOrder.LITTLE_ENDIAN);
                    assertEquals(-1f, iq.getFloat(), 1e-6f);
                    assertEquals(1f, iq.getFloat(), 1e-6f);
                    assertEquals(1f, iq.getFloat(), 1e-6f);
                    assertEquals(offset == 0 ? -1f : 1f, iq.getFloat(), 1e-6f);
                    assertEquals(-1, input.read(), "Exactly one complete IQ block is recorded");
                }
            }
        }
    }
}
