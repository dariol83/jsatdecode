package eu.dariolucia.jsatdecode.source.fmcomms2;

import eu.dariolucia.jsatdecode.util.UtcTime;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

/* One owner serializes the address/read pair and W1C writes on a dedicated
   connection. Another IIOD client can still change direct_reg_access between
   the address write and read: legacy IIOD offers no cross-client transaction. */
final class OverflowDiagnostics implements Runnable {
    private static final Logger LOG = Logger.getLogger(OverflowDiagnostics.class.getName());
    private static final String ADDRESS = "0x80000088", CLEAR = "0x80000088 0x00000004";
    record Snapshot(String state, long observations, long clears, long lastStatus, long lastSeen, long errors, String lastError) {
        static Snapshot initial(boolean enabled) {
            return new Snapshot(enabled ? "UNAVAILABLE" : "DISABLED", 0, 0, 0, 0, 0, "");
        }
    }

    private final Fmcomms2Settings settings;
    private final String attribute;
    private final IiodClient client = new IiodClient();
    private final Thread thread;
    private volatile boolean stopped;
    private volatile Snapshot snapshot = Snapshot.initial(true);

    OverflowDiagnostics(Fmcomms2Settings settings, String device) {
        this.settings = settings;
        this.attribute = device + " DEBUG direct_reg_access";
        thread = new Thread(this, "jsatdecode-fmcomms2-overflow-diagnostics");
        thread.setDaemon(true);
    }

    void start() { thread.start(); }
    Snapshot snapshot() { return snapshot; }
    void cancel() { stopped = true; client.close(); thread.interrupt(); }
    void join() {
        boolean interrupted = false;
        while (thread.isAlive()) try { thread.join(); } catch (InterruptedException e) { interrupted = true; }
        if (interrupted) Thread.currentThread().interrupt();
    }

    @Override public void run() {
        try (client) {
            if (stopped) return;
            client.connect(settings);
            if (stopped) return;
            long status = readStatus();
            snapshot = new Snapshot("ACTIVE", 0, 0, status, 0, 0, "");
            // A pre-session assertion is a baseline, not a new observation.
            boolean armed = (status & 4) == 0;
            if (!armed && settings.overflowClear()) {
                clear();
                armed = true;
            }
            while (!stopped) {
                Thread.sleep(settings.overflowPollMs());
                if (stopped) break;
                status = readStatus();
                Snapshot old = snapshot;
                boolean asserted = (status & 4) != 0;
                boolean observed = asserted && armed;
                snapshot = new Snapshot("ACTIVE", old.observations() + (observed ? 1 : 0), old.clears(), status,
                        asserted ? UtcTime.nowNanos() : old.lastSeen(), old.errors(), old.lastError());
                if (!asserted) armed = true;
                else if (observed) {
                    armed = false;
                    LOG.warning("FMComms2 RX FIFO overflow flag observed");
                    if (settings.overflowClear()) { clear(); armed = true; }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            if (!stopped) {
                Snapshot old = snapshot;
                String message = e.toString();
                if (message.length() > 512) message = message.substring(0, 512);
                boolean unsupported = e instanceof IiodClient.RemoteException remote &&
                        (remote.errno == 2 || remote.errno == 38 || remote.errno == 95);
                snapshot = new Snapshot(unsupported ? "UNAVAILABLE" : "ERROR", old.observations(), old.clears(), old.lastStatus(), old.lastSeen(), old.errors() + 1, message);
                LOG.log(Level.WARNING, "FMComms2 overflow diagnostics stopped: " + message);
            }
        }
    }

    private long readStatus() throws IOException {
        client.write(attribute, ADDRESS);
        String text = client.readText(attribute);
        try {
            long value = text.startsWith("0x") || text.startsWith("0X")
                    ? Long.parseLong(text.substring(2), 16) : Long.parseLong(text, 10);
            if (value < 0 || value > 0xffffffffL) throw new NumberFormatException("out of range");
            return value;
        } catch (NumberFormatException e) {
            throw new IOException("Invalid unsigned register value: " + text, e);
        }
    }

    private void clear() throws IOException {
        client.write(attribute, CLEAR);
        Snapshot old = snapshot;
        snapshot = new Snapshot(old.state(), old.observations(), old.clears() + 1, old.lastStatus(), old.lastSeen(), old.errors(), old.lastError());
    }
}
