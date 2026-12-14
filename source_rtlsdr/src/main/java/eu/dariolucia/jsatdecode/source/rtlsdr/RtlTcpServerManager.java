package eu.dariolucia.jsatdecode.source.rtlsdr;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Owns only the process it launches. An already-running server is never killed,
 * and no process-list/name scan is used to infer which server owns a TCP port.
 * Socket handshake is performed by the source on the actual acquisition socket.
 */
final class RtlTcpServerManager {
    private final RtlTcpLaunchSettings settings;
    private volatile Process owned;
    private volatile long lastPid;
    private volatile String lastExit = "";

    RtlTcpServerManager(RtlTcpLaunchSettings settings) { this.settings = settings; }

    static void requireLoopback(String host) throws IOException {
        InetAddress[] addresses = InetAddress.getAllByName(host);
        if (addresses.length == 0) throw new IOException("Unresolved rtl_tcp host: " + host);
        for (InetAddress address : addresses) {
            if (!address.isLoopbackAddress()) {
                throw new IOException("server.mode=auto can launch only for local loopback hosts; "
                        + "use server.mode=external for remote rtl_tcp: " + host);
            }
        }
    }

    void launch(String host, int port, long frequency, int sampleRate) throws IOException {
        requireLoopback(host);
        List<String> cmd = settings.command(host, port, frequency, sampleRate);
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        if (settings.workingDirectory() != null) {
            if (!Files.isDirectory(settings.workingDirectory()))
                throw new IOException("rtl_tcp working directory is not a directory: " + settings.workingDirectory());
            pb.directory(settings.workingDirectory().toFile());
        }
        if (settings.logFile() != null) {
            var parent = settings.logFile().getParent();
            if (parent != null && !Files.isDirectory(parent))
                throw new IOException("rtl_tcp log parent does not exist: " + parent);
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(settings.logFile().toFile()));
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        }
        Process started = pb.start();
        owned = started;
        lastPid = started.pid();
    }

    boolean ownsProcess() { return owned != null; }
    long pid() { return lastPid; }
    String lastExit() { return lastExit; }
    boolean isAlive() {
        Process p = owned;
        return p != null && p.isAlive();
    }

    /** Captures a short diagnostic if a child exited before it became ready. */
    String prematureExit() {
        Process p = owned;
        if (p == null || p.isAlive()) return "";
        int code = p.exitValue();
        lastExit = Integer.toString(code);
        return "Launched rtl_tcp exited before TCP ready (exit code " + code + ")"
                + (settings.logFile() == null ? "; set server.log_file for diagnostics" : "; see " + settings.logFile());
    }

    /** Nonblocking cancellation, including when invoked from an IQ callback. */
    void requestStop() {
        Process p = owned;
        if (p != null && p.isAlive()) p.destroy();
    }

    /** Joins only the process owned by this source, then forcibly terminates it if needed. */
    void stopAndJoin() {
        Process p = owned;
        if (p == null) return;
        requestStop();
        boolean interrupted = false;
        long end = System.nanoTime() + Duration.ofMillis(settings.shutdownTimeoutMs()).toNanos();
        while (p.isAlive()) {
            long left = end - System.nanoTime();
            if (left <= 0) break;
            try {
                if (p.waitFor(Math.max(1, TimeUnit.NANOSECONDS.toMillis(left)), TimeUnit.MILLISECONDS)) break;
            } catch (InterruptedException e) { interrupted = true; break; }
        }
        if (p.isAlive()) {
            p.destroyForcibly();
            // Process.destroyForcibly is asynchronous; use a bounded final wait.
            try { p.waitFor(1, TimeUnit.SECONDS); }
            catch (InterruptedException e) { interrupted = true; }
        }
        if (!p.isAlive()) lastExit = Integer.toString(p.exitValue());
        if (interrupted) Thread.currentThread().interrupt();
    }
}
