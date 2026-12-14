package eu.dariolucia.jsatdecode.source.rtlsdr;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;
import eu.dariolucia.jsatdecode.api.lifecycle.ComponentState;
import eu.dariolucia.jsatdecode.api.lifecycle.LifecycleException;
import eu.dariolucia.jsatdecode.api.monitoring.MonitoringDescriptor;
import eu.dariolucia.jsatdecode.api.monitoring.MonitoringSnapshot;
import eu.dariolucia.jsatdecode.api.monitoring.MonitoringType;
import eu.dariolucia.jsatdecode.api.source.*;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ConnectException;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Pure Java rtl_tcp source for RTL2832U-compatible receivers, including Nooelec
 * NESDR SMArt/SMArTee/XTR. An external rtl_tcp executable handles USB;
 * the optional local process manager launches it when no server is listening.
 * This provider opens one Java TCP socket, configures the dongle, and receives
 * unsigned 8-bit interleaved I/Q. No native libraries or JNI/JNA are loaded by
 * JSatDecode. The standard protocol has no command ACK, actual-parameter
 * readback, hardware timestamps, or dropped-sample counter. Requested settings
 * are not guarantees of successful hardware configuration.
 *
 * <p>One acquisition worker delivers blocks synchronously. An optional leased
 * sink receives a borrowed pooled block that must be retained for asynchronous
 * use; legacy sinks receive immutable copies. Source cancellation closes the
 * socket, interrupting a blocked read. A truncated pair, timeout, unexpected
 * disconnect, or sink exception fails the source rather than inventing samples.
 * Startup and stop are management operations; requestStop is callback-safe.</p>
 */
public final class RtlTcpSampleSource implements ManagedSampleSource, RuntimeConfigurableSampleSource, LeasedSampleSource {
    static final SourceDescriptor DESCRIPTOR = new SourceDescriptor("rtlsdr", "RTL-SDR via rtl_tcp", "1",
            "Pure Java rtl_tcp IQ source (external RTL-SDR USB server required)");
    private static final int HEADER_BYTES = 12;
    private static final int SET_FREQUENCY = 0x01, SET_SAMPLE_RATE = 0x02, SET_GAIN_MODE = 0x03,
            SET_GAIN = 0x04, SET_PPM = 0x05, SET_RTL_AGC = 0x08, SET_BIAS_TEE = 0x0e;
    private static final String TIMESTAMP_SOURCE = "host_anchored_sample_clock";
    private final Object lifecycle = new Object();
    private final Object commandLock = new Object();
    private final RtlTcpSettings settings;
    private final RtlTcpServerManager server;
    private final CountDownLatch completion = new CountDownLatch(1);
    private volatile ComponentState state = ComponentState.CONFIGURED;
    private volatile Socket socket;
    private volatile DataOutputStream commands;
    private volatile Thread worker;
    private volatile boolean stopRequested, connected;
    private volatile Throwable failure;
    private volatile long samples, blocks, lastTimestamp, startNanos, endNanos, leasedBlocks;
    private volatile long centerFrequency;
    private volatile String gainMode, biasTee;
    private volatile double gainDb;
    private volatile int ppm, tunerType, tunerGainCount;
    private volatile boolean rtlAgc;
    private volatile Configuration currentConfiguration;
    private volatile IqBufferPool pool;
    private SampleSink sink;
    private LeasedSampleSink leasedSink;

    /** Validates configuration without opening a socket or starting threads. */
    public RtlTcpSampleSource(Configuration configuration) {
        this.settings = RtlTcpSettings.read(Objects.requireNonNull(configuration));
        this.server = new RtlTcpServerManager(settings.server());
        this.currentConfiguration = configuration;
        this.centerFrequency = settings.frequency();
        this.gainMode = settings.gainMode();
        this.gainDb = settings.gainDb();
        this.ppm = settings.ppm();
        this.rtlAgc = settings.rtlAgc();
        this.biasTee = settings.biasTee();
    }

    @Override public SourceDescriptor descriptor() { return DESCRIPTOR; }
    @Override public SampleFormat sampleFormat() { return SampleFormat.COMPLEX_FLOAT32_INTERLEAVED; }

    @Override public void setSampleSink(SampleSink sampleSink) {
        synchronized (lifecycle) {
            if (state != ComponentState.CONFIGURED) throw new LifecycleException("Sink wiring requires CONFIGURED");
            sink = Objects.requireNonNull(sampleSink);
            leasedSink = null;
        }
    }

    @Override public void setLeasedSampleSink(LeasedSampleSink sampleSink) {
        synchronized (lifecycle) {
            if (state != ComponentState.CONFIGURED) throw new LifecycleException("Sink wiring requires CONFIGURED");
            leasedSink = Objects.requireNonNull(sampleSink);
            sink = null;
        }
    }

    @Override public Optional<LeasedSampleSource.Statistics> leasedStatistics() {
        IqBufferPool current = pool;
        return current == null ? Optional.empty() : Optional.of(new Statistics(leasedBlocks, current.statistics()));
    }

    @Override public void start() {
        synchronized (lifecycle) {
            if (state != ComponentState.CONFIGURED || sink == null && leasedSink == null)
                throw new LifecycleException("Start requires CONFIGURED and a sample sink");
            if (stopRequested) {
                state = ComponentState.STOPPED;
                completion.countDown();
                return;
            }
            state = ComponentState.STARTING;
            startNanos = System.nanoTime();
        }
        try {
            // Reuse the same protocol-validated socket for streaming;
            // never disrupt an existing rtl_tcp server with a separate probe.
            Connection connection;
            try {
                connection = connect(settings.connectTimeoutMs(), settings.readTimeoutMs());
            } catch (ConnectException refused) {
                if (stopRequested || settings.server().mode() != RtlTcpLaunchSettings.Mode.AUTO) throw refused;
                server.launch(settings.host(), settings.port(), settings.frequency(), settings.sampleRate());
                if (stopRequested) throw new IOException("Startup cancelled");
                connection = awaitLaunchedServer();
            }
            synchronized (commandLock) {
                if (stopRequested) throw new IOException("Startup cancelled");
                commands = connection.output();
                configureInitial(commands);
                commands.flush();
            }
            if (stopRequested) throw new IOException("Startup cancelled");
            if (leasedSink != null) pool = new IqBufferPool(settings.poolBytes());
            synchronized (lifecycle) {
                if (stopRequested) throw new IOException("Startup cancelled");
                tunerType = connection.tunerType();
                tunerGainCount = connection.tunerGainCount();
                connected = true;
                DataInputStream stream = connection.input();
                worker = new Thread(() -> receive(stream), "jsatdecode-source-rtlsdr");
                state = ComponentState.RUNNING;
                worker.start();
            }
        } catch (IOException | RuntimeException | Error e) {
            closeSocket();
            server.stopAndJoin();
            if (!stopRequested) recordFailure(e);
            finish();
            if (failure != null)
                throw new SourceException("Cannot start rtl_tcp at " + settings.host() + ":" + settings.port() + ": " + e.getMessage(), e);
        }
    }

    private record Connection(DataInputStream input, DataOutputStream output, int tunerType, int tunerGainCount) { }

    private Connection connect(int connectTimeout, int headerTimeout) throws IOException {
        Socket opened = new Socket();
        socket = opened; // requestStop can close a connecting or blocked socket.
        try {
            if (stopRequested) throw new IOException("Startup cancelled");
            opened.connect(new InetSocketAddress(settings.host(), settings.port()), connectTimeout);
            opened.setTcpNoDelay(true);
            opened.setSoTimeout(headerTimeout);
            DataInputStream input = new DataInputStream(opened.getInputStream());
            byte[] header = new byte[HEADER_BYTES];
            input.readFully(header);
            if (header[0] != 'R' || header[1] != 'T' || header[2] != 'L' || header[3] != '0')
                throw new IOException("Invalid rtl_tcp handshake (expected RTL0)");
            int type = be32(header, 4), gains = be32(header, 8);
            if (gains < 0 || gains > 4096) throw new IOException("Invalid tuner gain count in rtl_tcp header: " + gains);
            opened.setSoTimeout(settings.readTimeoutMs());
            if (stopRequested) throw new IOException("Startup cancelled");
            return new Connection(input, new DataOutputStream(opened.getOutputStream()), type, gains);
        } catch (IOException | RuntimeException | Error e) {
            try { opened.close(); } catch (IOException ignored) { /* preserve original */ }
            if (socket == opened) socket = null;
            throw e;
        }
    }

    private Connection awaitLaunchedServer() throws IOException {
        long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(settings.server().startupTimeoutMs());
        while (!stopRequested && System.nanoTime() < until) {
            String premature = server.prematureExit();
            if (!premature.isEmpty()) throw new IOException(premature);
            try {
                return connect(Math.min(250, settings.connectTimeoutMs()),
                        Math.min(1000, settings.readTimeoutMs()));
            } catch (ConnectException notReady) {
                if (stopRequested) throw new IOException("Startup cancelled", notReady);
            }
            try { Thread.sleep(50); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for rtl_tcp startup", interrupted);
            }
        }
        if (stopRequested) throw new IOException("Startup cancelled");
        throw new IOException("Launched rtl_tcp did not become available at " + settings.host() + ":" + settings.port()
                + " within " + settings.server().startupTimeoutMs() + " ms"
                + (settings.server().logFile() == null ? "; set server.log_file for diagnostics"
                   : "; see " + settings.server().logFile()));
    }

    private void configureInitial(DataOutputStream output) throws IOException {
        command(output, SET_SAMPLE_RATE, settings.sampleRate());
        command(output, SET_FREQUENCY, settings.frequency());
        command(output, SET_PPM, settings.ppm());
        command(output, SET_GAIN_MODE, settings.gainMode().equals("manual") ? 1 : 0);
        if (settings.gainMode().equals("manual")) command(output, SET_GAIN, gainTenths(settings.gainDb()));
        command(output, SET_RTL_AGC, settings.rtlAgc() ? 1 : 0);
        if (!settings.biasTee().equals("unchanged"))
            command(output, SET_BIAS_TEE, settings.biasTee().equals("on") ? 1 : 0);
    }

    /**
     * Writes an all-or-nothing validated set of supported runtime commands.
     * Sample rate, connection and block size remain fixed for one session.
     * The wire protocol has no acknowledgements: a successful write only means
     * bytes were delivered to TCP, not that the hardware accepted the request.
     * Any write error fails and cancels acquisition; previously written commands
     * cannot be rolled back.
     */
    @Override public void updateConfiguration(Configuration changes) {
        Objects.requireNonNull(changes);
        if (state != ComponentState.RUNNING || stopRequested)
            throw new IllegalStateException("Runtime update requires RUNNING");
        for (String key : changes.asMap().keySet()) {
            if (!List.of("frequency", "gain_mode", "gain_db", "ppm", "rtl_agc", "bias_tee").contains(key))
                throw new ConfigurationException("RTL-SDR setting is not runtime-updatable: " + key);
        }
        if (changes.asMap().isEmpty()) return;
        Map<String, Object> merged = new LinkedHashMap<>(currentConfiguration.asMap());
        merged.putAll(changes.asMap());
        Configuration next = new Configuration(merged);
        RtlTcpSettings updated = RtlTcpSettings.read(next);
        try {
            synchronized (commandLock) {
                if (state != ComponentState.RUNNING || stopRequested || commands == null)
                    throw new IOException("Connection no longer running");
                if (changes.asMap().containsKey("frequency")) command(commands, SET_FREQUENCY, updated.frequency());
                if (changes.asMap().containsKey("ppm")) command(commands, SET_PPM, updated.ppm());
                if (changes.asMap().containsKey("gain_mode"))
                    command(commands, SET_GAIN_MODE, updated.gainMode().equals("manual") ? 1 : 0);
                if (updated.gainMode().equals("manual") && (changes.asMap().containsKey("gain_db") ||
                        changes.asMap().containsKey("gain_mode")))
                    command(commands, SET_GAIN, gainTenths(updated.gainDb()));
                if (changes.asMap().containsKey("rtl_agc")) command(commands, SET_RTL_AGC, updated.rtlAgc() ? 1 : 0);
                if (changes.asMap().containsKey("bias_tee") && !updated.biasTee().equals("unchanged"))
                    command(commands, SET_BIAS_TEE, updated.biasTee().equals("on") ? 1 : 0);
                commands.flush();
                // Publish only after all writes; none of these are hardware readbacks.
                centerFrequency = updated.frequency();
                gainMode = updated.gainMode();
                gainDb = updated.gainDb();
                ppm = updated.ppm();
                rtlAgc = updated.rtlAgc();
                biasTee = updated.biasTee();
                currentConfiguration = next;
            }
        } catch (IOException e) {
            if (!stopRequested) recordFailure(e);
            requestStop();
            throw new SourceException("Cannot update RTL-SDR: " + e.getMessage(), e);
        }
    }

    private static int gainTenths(double db) { return (int) Math.round(db * 10); }

    private static void command(DataOutputStream out, int code, long argument) throws IOException {
        out.writeByte(code);
        out.writeInt((int) argument); // unsigned / signed 32-bit wire value, network byte order
    }

    private static int be32(byte[] header, int offset) {
        return (header[offset] & 255) << 24 | (header[offset + 1] & 255) << 16
                | (header[offset + 2] & 255) << 8 | (header[offset + 3] & 255);
    }

    private void receive(DataInputStream input) {
        byte[] raw = new byte[Math.multiplyExact(settings.blockSamples(), 2)];
        float[] floats = leasedSink == null ? new float[raw.length] : null;
        long anchorUtc = 0;
        try {
            while (!stopRequested) {
                input.readFully(raw);
                if (stopRequested) break;
                if (anchorUtc == 0) {
                    // A host-time estimate, not the actual first sample's hardware timestamp.
                    anchorUtc = System.currentTimeMillis() * 1_000_000L
                            - Math.round(settings.blockSamples() * 1_000_000_000.0 / settings.sampleRate());
                }
                long timestamp = anchorUtc + Math.round(samples * 1_000_000_000.0 / settings.sampleRate());
                int count = settings.blockSamples();
                if (leasedSink == null) {
                    for (int i = 0; i < count; i++) {
                        floats[i * 2] = ((raw[i * 2] & 255) - 127.5f) / 127.5f;
                        floats[i * 2 + 1] = ((raw[i * 2 + 1] & 255) - 127.5f) / 127.5f;
                    }
                    sink.accept(new ComplexSampleBlock(floats, count, samples, timestamp, settings.sampleRate()));
                } else {
                    try (IqBufferLease lease = pool.tryAcquire(count).orElseThrow(() ->
                            new SourceException("RTL-SDR IQ pool exhausted"))) {
                        lease.withWriteAccess(access -> {
                            for (int i = 0; i < count; i++) {
                                access.put(i, ((raw[i * 2] & 255) - 127.5f) / 127.5f,
                                        ((raw[i * 2 + 1] & 255) - 127.5f) / 127.5f);
                            }
                        });
                        lease.publish(0, count);
                        try (LeasedSampleBlock block = LeasedSampleBlock.from(lease, samples, timestamp, settings.sampleRate())) {
                            leasedSink.accept(block);
                            leasedBlocks++;
                        }
                    }
                }
                samples = Math.addExact(samples, count);
                blocks = Math.incrementExact(blocks);
                lastTimestamp = timestamp;
            }
        } catch (Throwable e) {
            if (!stopRequested || !(e instanceof IOException)) recordFailure(e);
        } finally {
            IqBufferPool owned = pool;
            if (owned != null) owned.close();
            closeSocket();
            server.requestStop();
            finish();
        }
    }

    private void recordFailure(Throwable e) {
        synchronized (lifecycle) {
            if (failure == null) failure = e;
            else if (failure != e) failure.addSuppressed(e);
            state = ComponentState.FAILED;
        }
    }

    private void finish() {
        endNanos = System.nanoTime();
        connected = false;
        synchronized (lifecycle) {
            state = failure == null ? ComponentState.STOPPED : ComponentState.FAILED;
            completion.countDown();
        }
    }

    /** Requests cancellation without joining; safe from a sample callback. */
    @Override public void requestStop() {
        stopRequested = true;
        closeSocket();
        server.requestStop();
    }

    private void closeSocket() {
        Socket owned = socket;
        if (owned != null) {
            try { owned.close(); } catch (IOException ignored) { /* cancellation */ }
        }
    }

    @Override public void stop() {
        if (Thread.currentThread() == worker) throw new IllegalStateException("Use requestStop from sample callback");
        synchronized (lifecycle) {
            if (state == ComponentState.CLOSED) return;
            if (state == ComponentState.CONFIGURED) {
                state = ComponentState.STOPPED;
                completion.countDown();
                return;
            }
            if (state == ComponentState.STARTING || state == ComponentState.RUNNING)
                state = ComponentState.STOPPING;
        }
        requestStop();
        boolean interrupted = false;
        while (true) {
            try { completion.await(); break; } catch (InterruptedException e) { interrupted = true; }
        }
        Thread owned = worker;
        if (owned != null) {
            while (owned.isAlive()) {
                try { owned.join(); } catch (InterruptedException e) { interrupted = true; }
            }
        }
        server.stopAndJoin();
        if (interrupted) Thread.currentThread().interrupt();
    }

    @Override public void close() {
        stop();
        state = ComponentState.CLOSED;
    }

    @Override public ComponentState state() { return state; }
    @Override public Optional<Throwable> failure() { return Optional.ofNullable(failure); }

    /** Waits for the worker to terminate, without initiating cancellation. */
    public boolean awaitCompletion(Duration timeout) throws InterruptedException {
        if (timeout.isNegative()) throw new IllegalArgumentException("Negative timeout");
        return completion.await(timeout.toNanos(), TimeUnit.NANOSECONDS);
    }

    @Override public MonitoringSnapshot monitoringSnapshot() {
        long end = endNanos == 0 ? System.nanoTime() : endNanos;
        double elapsed = startNanos == 0 ? 0 : Math.max(0, (end - startNanos) * 1e-9);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("source.active", isRunning() && !stopRequested);
        map.put("source.connected", connected);
        map.put("source.uri", settings.host() + ":" + settings.port());
        map.put("source.sample_rate", (double) settings.sampleRate());
        map.put("source.center_frequency", (double) centerFrequency);
        map.put("source.tuner_type", tunerType);
        map.put("source.tuner_gain_count", tunerGainCount);
        map.put("source.gain_mode", gainMode);
        map.put("source.gain_db", gainDb);
        map.put("source.ppm", ppm);
        map.put("source.rtl_agc", rtlAgc);
        map.put("source.bias_tee_request", biasTee);
        map.put("source.samples", samples);
        map.put("source.blocks", blocks);
        map.put("source.elapsed_s", elapsed);
        map.put("source.realtime_factor", elapsed == 0 ? 0.0 : samples / (double) settings.sampleRate() / elapsed);
        map.put("source.last_block_time_ns", lastTimestamp);
        map.put("source.timestamp_source", TIMESTAMP_SOURCE);
        map.put("source.config_verified", false);
        map.put("source.server.mode", settings.server().mode().name().toLowerCase(java.util.Locale.ROOT));
        map.put("source.server.owned", server.ownsProcess());
        map.put("source.server.pid", server.pid());
        map.put("source.server.alive", server.isAlive());
        map.put("source.server.exit_code", server.lastExit());
        map.put("source.errors", failure == null ? 0L : 1L);
        map.put("source.failure", failure == null ? "" : failure.toString());
        return new MonitoringSnapshot(System.currentTimeMillis() * 1_000_000L, map);
    }

    @Override public Collection<MonitoringDescriptor> monitoringDescriptors() { return DESCRIPTORS; }
    private static MonitoringDescriptor metric(String key, MonitoringType type, String unit, String explanation) {
        return new MonitoringDescriptor(key, type, unit, explanation);
    }
    private static final List<MonitoringDescriptor> DESCRIPTORS = List.of(
            metric("source.active", MonitoringType.BOOLEAN, "", "Active acquisition"),
            metric("source.connected", MonitoringType.BOOLEAN, "", "TCP socket initialized and open"),
            metric("source.uri", MonitoringType.STRING, "", "rtl_tcp host and port"),
            metric("source.sample_rate", MonitoringType.DOUBLE, "Hz", "Requested rate, not verified by hardware"),
            metric("source.center_frequency", MonitoringType.DOUBLE, "Hz", "Requested tuner frequency, not verified"),
            metric("source.tuner_type", MonitoringType.INTEGER, "", "Tuner ID from rtl_tcp handshake"),
            metric("source.tuner_gain_count", MonitoringType.INTEGER, "", "Tuner gain count from rtl_tcp handshake"),
            metric("source.gain_mode", MonitoringType.STRING, "", "Requested tuner gain mode"),
            metric("source.gain_db", MonitoringType.DOUBLE, "dB", "Requested manual gain"),
            metric("source.ppm", MonitoringType.INTEGER, "ppm", "Requested correction"),
            metric("source.rtl_agc", MonitoringType.BOOLEAN, "", "Requested digital AGC state"),
            metric("source.bias_tee_request", MonitoringType.STRING, "", "Requested bias tee operation; physical always-on models ignore off"),
            metric("source.samples", MonitoringType.LONG, "samples", "Delivered complex sample count; wire protocol cannot detect concealed loss"),
            metric("source.blocks", MonitoringType.LONG, "blocks", "Delivered block count"),
            metric("source.elapsed_s", MonitoringType.DOUBLE, "s", "Elapsed acquisition time"),
            metric("source.realtime_factor", MonitoringType.DOUBLE, "", "Signal seconds delivered / wall seconds"),
            metric("source.last_block_time_ns", MonitoringType.LONG, "ns", "Estimated UTC timestamp of last block"),
            metric("source.timestamp_source", MonitoringType.STRING, "", "Host clock estimation, not device time"),
            metric("source.config_verified", MonitoringType.BOOLEAN, "", "Always false: rtl_tcp has no command acknowledgement"),
            metric("source.server.mode", MonitoringType.STRING, "", "external or auto launch policy"),
            metric("source.server.owned", MonitoringType.BOOLEAN, "", "True only if this source launched the process"),
            metric("source.server.pid", MonitoringType.LONG, "", "Launched child PID or zero for existing servers"),
            metric("source.server.alive", MonitoringType.BOOLEAN, "", "Whether owned child is still alive"),
            metric("source.server.exit_code", MonitoringType.STRING, "", "Last known child exit code; empty if unavailable"),
            metric("source.errors", MonitoringType.LONG, "", "Retained terminal failure count"),
            metric("source.failure", MonitoringType.STRING, "", "First failure message"));
}
