package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Exercises provider start/stop failure cleanup without connecting a source. */
class DiscoveryLifecycleDesktopTest {
    @Test void failingProviderIsClosedAndScannerControlsRecover(@TempDir Path directory) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires a graphical desktop");
        for (boolean starting : new boolean[]{true, false}) {
            var holder = new AtomicReference<Object>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Class<?> type = Class.forName(JSatInspector.class.getName() + "$Session");
                    var constructor = type.getDeclaredConstructor(InspectorPreferences.class, InspectorSettings.class);
                    constructor.setAccessible(true);
                    holder.set(constructor.newInstance(new InspectorPreferences(directory.resolve("settings.properties")), InspectorSettings.defaults()));
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
            Object controller = holder.get();
            var actions = (InspectorWindow.Actions) controller;
            var provider = new FailingSession();
            field(controller, "discovery").set(controller, provider);
            field(controller, "scannerRunning").setBoolean(controller, !starting);
            var window = (InspectorWindow) field(controller, "window").get(controller);
            var scannerButton = (JToggleButton) field(window, "discovery").get(window);
            var management = (ScheduledExecutorService) field(controller, "management").get(controller);
            try {
                SwingUtilities.invokeAndWait(() -> {
                    window.setConnection(true, false);
                    window.setDiscovery(!starting, false, "Test");
                    if (starting) actions.startDiscovery(); else actions.stopDiscovery();
                });
                assertTrue(provider.closed.await(3, TimeUnit.SECONDS), "Failing scanner was not closed");
                assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
                    while (true) {
                        AtomicReference<Boolean> recovered = new AtomicReference<>();
                        SwingUtilities.invokeAndWait(() -> recovered.set(!scannerButton.isSelected()
                                && scannerButton.getText().equals("Start scanner")));
                        if (recovered.get()) break;
                        Thread.sleep(10);
                    }
                });
            } finally {
                SwingUtilities.invokeAndWait(() -> actions.close(InspectorSettings.defaults()));
                assertTrue(management.awaitTermination(5, TimeUnit.SECONDS), "Management worker did not stop");
                SwingUtilities.invokeAndWait(() -> { });
            }
        }
    }

    @Test void providerStatusFailureDoesNotLeaveChannelControlsBusy(@TempDir Path directory) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires a graphical desktop");
        var holder = new AtomicReference<Object>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                Class<?> type = Class.forName(JSatInspector.class.getName() + "$Session");
                var constructor = type.getDeclaredConstructor(InspectorPreferences.class, InspectorSettings.class);
                constructor.setAccessible(true);
                holder.set(constructor.newInstance(new InspectorPreferences(directory.resolve("settings.properties")), InspectorSettings.defaults()));
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        });
        Object controller = holder.get();
        var actions = (InspectorWindow.Actions) controller;
        var provider = new BrokenStatusSession();
        field(controller, "discovery").set(controller, provider);
        field(controller, "scannerRunning").setBoolean(controller, true);
        var window = (InspectorWindow) field(controller, "window").get(controller);
        var openButton = (JButton) field(window, "openChannel").get(window);
        var busyField = field(window, "channelBusy");
        var management = (ScheduledExecutorService) field(controller, "management").get(controller);
        try {
            SwingUtilities.invokeAndWait(() -> {
                window.setConnection(true, false);
                window.setDiscovery(true, false, "Test");
                actions.openChannels(java.util.List.of(0d), 600);
            });
            assertTrue(provider.closed.await(3, TimeUnit.SECONDS), "Provider with failing status was not closed");
            assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
                while (true) {
                    AtomicReference<Boolean> recovered = new AtomicReference<>();
                    SwingUtilities.invokeAndWait(() -> {
                        try { recovered.set(!busyField.getBoolean(window) && !openButton.isEnabled()); }
                        catch (IllegalAccessException e) { throw new AssertionError(e); }
                    });
                    if (recovered.get()) break;
                    Thread.sleep(10);
                }
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> actions.close(InspectorSettings.defaults()));
            assertTrue(management.awaitTermination(5, TimeUnit.SECONDS), "Management worker did not stop");
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    @Test void repeatedSourceRetunesStopAnalysisBeforeUpdatingAndPermitRestart(@TempDir Path directory) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires a graphical desktop");
        try (var server = new InspectorReceiverTest.IiodServer(8192, true)) {
            var defaults = InspectorSettings.defaults();
            var initial = new InspectorSettings("127.0.0.1:" + server.port(), 137100000, 2000000,
                    500000, 1, 42, 16384, -140, 0, defaults.window(), 15, 4096, 2,
                    directory, false, 1280, 850);
            var delivered = new java.util.concurrent.atomic.AtomicLong();
            var receiver = InspectorReceiver.withBorrowedAnalysis(initial, view -> delivered.addAndGet(view.complexSamples()));
            receiver.start();
            server.release.countDown();
            var holder = new AtomicReference<Object>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Class<?> type = Class.forName(JSatInspector.class.getName() + "$Session");
                    var constructor = type.getDeclaredConstructor(InspectorPreferences.class, InspectorSettings.class);
                    constructor.setAccessible(true);
                    holder.set(constructor.newInstance(new InspectorPreferences(directory.resolve("settings.properties")), initial));
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
            Object controller = holder.get();
            var actions = (InspectorWindow.Actions) controller;
            var management = (ScheduledExecutorService) field(controller, "management").get(controller);
            field(controller, "receiver").set(controller, receiver);
            try {
                for (int n = 0; n < 8; n++) {
                    SwingUtilities.invokeAndWait(actions::startDiscovery);
                    management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                    var scanner = (SignalScannerFactory.Session) field(controller, "discovery").get(controller);
                    assertNotNull(scanner, "scanner restart failed");
                    scanner.openChannel(new SignalScannerFactory.ChannelRequest(10000, 6000, 16, 511, 256));
                    assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                        while (scanner.load().acceptedBlocks() == 0 && scanner.failure() == null) Thread.sleep(2);
                    });
                    assertNull(scanner.failure());
                    var previous = InspectorSources.selection(receiver.settings());
                    var values = new java.util.LinkedHashMap<>(previous.properties());
                    String frequency = Long.toString(137100000L + (n + 1) * 1000L);
                    values.put("frequency", frequency);
                    var requested = receiver.settings().withSource(new InspectorSourceSettings(previous.id(), values, previous.softwareDecimation()));
                    var stoppedBeforeWrite = new java.util.concurrent.atomic.AtomicBoolean();
                    server.onFrequencyWrite = () -> {
                        try {
                            stoppedBeforeWrite.set(field(controller, "discovery").get(controller) == null
                                    && !scanner.offer(new ComplexSampleBlock(new float[2], 1, 0, 0, 500000)));
                        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                    };
                    SwingUtilities.invokeAndWait(() -> actions.updateSource(requested));
                    management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                    server.onFrequencyWrite = null;
                    assertTrue(stoppedBeforeWrite.get(), "old scanner was active when the source frequency was written");
                    assertNull(field(controller, "discovery").get(controller), "old scanner survived source update");
                    assertEquals(frequency, receiver.settings().source().properties().get("frequency"));
                    assertTrue(receiver.running());
                    assertNull(receiver.failure());
                }
                assertTrue(delivered.get() > 0);
            } finally {
                SwingUtilities.invokeAndWait(() -> actions.close(receiver.settings()));
                assertTrue(management.awaitTermination(15, TimeUnit.SECONDS));
                SwingUtilities.invokeAndWait(() -> {});
                receiver.close();
            }
        }
    }

    @Test void openingChannelSuspendsScannerAndClosingLastChannelResumesIt(@TempDir Path directory) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires a graphical desktop");
        try (var server = new InspectorReceiverTest.IiodServer(8192, true)) {
            var defaults = InspectorSettings.defaults();
            var initial = new InspectorSettings("127.0.0.1:" + server.port(), 137100000, 2000000,
                    500000, 1, 42, 16384, -140, 0, defaults.window(), 15, 4096, 2,
                    directory, false, 1280, 850);
            var receiver = InspectorReceiver.withBorrowedAnalysis(initial, view -> { });
            receiver.start();
            server.release.countDown();
            var holder = new AtomicReference<Object>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Class<?> type = Class.forName(JSatInspector.class.getName() + "$Session");
                    var constructor = type.getDeclaredConstructor(InspectorPreferences.class, InspectorSettings.class);
                    constructor.setAccessible(true);
                    holder.set(constructor.newInstance(new InspectorPreferences(directory.resolve("settings.properties")), initial));
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
            Object controller = holder.get();
            var actions = (InspectorWindow.Actions) controller;
            var management = (ScheduledExecutorService) field(controller, "management").get(controller);
            field(controller, "receiver").set(controller, receiver);
            var window = (InspectorWindow) field(controller, "window").get(controller);
            var scannerButton = (JToggleButton) field(window, "discovery").get(window);
            try {
                SwingUtilities.invokeAndWait(() -> window.setConnection(true, false));
                SwingUtilities.invokeAndWait(actions::startDiscovery);
                management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                assertTrue(field(controller, "scannerRunning").getBoolean(controller));
                assertButton(true, true, scannerButton);

                // Opening a channel through the real UI dialog suspends the scanner.
                openChannelViaDialog(window, "1000", "6000");
                management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                var scanner = (SignalScannerFactory.Session) field(controller, "discovery").get(controller);
                assertNotNull(scanner);
                assertEquals(1, scanner.channels().size());
                long manualId = scanner.channels().getFirst().id();
                assertEquals(0, scanner.channels().getFirst().candidateId(), "manual channel has no candidate binding");
                assertFalse(field(controller, "scannerRunning").getBoolean(controller), "scanner must be suspended by an open channel");
                assertButton(false, false, scannerButton);

                // The open channel must still receive baseband while the scanner is suspended.
                final var session = scanner;
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (session.load().acceptedBlocks() == 0 && session.failure() == null) Thread.sleep(5);
                });
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (session.channels().getFirst().retainedSamples() == 0 && session.failure() == null) Thread.sleep(5);
                });
                assertNull(session.failure());
                session.monitorChannel(manualId);
                var observedSpectrum = new AtomicReference<eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelSpectrum>();
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while ((observedSpectrum.get() == null) && session.failure() == null) {
                        observedSpectrum.set(session.latestChannelSpectrum());
                        if (observedSpectrum.get() == null) Thread.sleep(5);
                    }
                });
                assertNull(session.failure(), "scanner worker failed while waiting for spectrum");
                assertNotNull(observedSpectrum.get(), "channel spectrum preview missing while scanning suspended");
                var observedFeatures = new AtomicReference<eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot>();
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (observedFeatures.get() == null && session.failure() == null) {
                        observedFeatures.set(session.latestFeatures());
                        if (observedFeatures.get() == null) Thread.sleep(5);
                    }
                });
                assertNull(session.failure(), "scanner worker failed while waiting for features");
                assertNotNull(observedFeatures.get(), "channel RF evidence missing while scanning suspended");
                assertTrue(observedFeatures.get().results().stream().anyMatch(r -> r.providerId().equals("jsatdecode.rf.quality")));
                assertTrue(session.channels().getFirst().retainedSamples() > 0, "channel baseband empty");
                var search = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch(100, 3000);
                var budget = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget(1200);
                long oldGeneration = session.channels().getFirst().generation();
                SwingUtilities.invokeAndWait(() -> actions.reconfigureChannel(manualId, 1000, 6000, search, budget));
                management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                assertTrue(session.channels().getFirst().generation() > oldGeneration);
                var configuredEvidence = new AtomicReference<eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot>();
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (session.failure() == null) {
                        var snapshot = session.latestFeatures();
                        if (snapshot != null && snapshot.rateSearch().equals(search) && snapshot.providerBudget().equals(budget)) {
                            configuredEvidence.set(snapshot);break;
                        }
                        Thread.sleep(5);
                    }
                });
                assertNull(session.failure());assertNotNull(configuredEvidence.get());
                assertEquals(search,configuredEvidence.get().rateSearch());assertEquals(budget,configuredEvidence.get().providerBudget());
                long acceptedGeneration = session.channels().getFirst().generation();
                var invalidSearch = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch(0, 10000);
                SwingUtilities.invokeAndWait(() -> actions.reconfigureChannel(manualId, 1000, 6000, invalidSearch));
                management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                assertEquals(acceptedGeneration, session.channels().getFirst().generation(), "invalid limits must not change the channel");
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (session.latestFeatures() == null && session.failure() == null) Thread.sleep(5);
                });
                assertEquals(search, session.latestFeatures().rateSearch(), "invalid limits must not replace active settings");

                // Closing it resumes the scanner.
                SwingUtilities.invokeAndWait(() -> actions.closeChannel(manualId));
                management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                assertTrue(field(controller, "scannerRunning").getBoolean(controller), "scanner must resume after the last channel closed");
                assertButton(true, true, scannerButton);

                // A candidate-row channel also suspends the scanner and uses an indefinite hold.
                SwingUtilities.invokeAndWait(() -> actions.openCandidateChannels(java.util.List.of(7L), java.util.List.of(2000d), 6000, 0));
                management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                scanner = (SignalScannerFactory.Session) field(controller, "discovery").get(controller);
                assertEquals(1, scanner.channels().size());
                assertEquals(7, scanner.channels().getFirst().candidateId());
                assertEquals(0, scanner.channels().getFirst().holdWindows(), "UI-opened channels must never be auto-dropped");
                long candidateChannelId = scanner.channels().getFirst().id();
                assertFalse(field(controller, "scannerRunning").getBoolean(controller), "candidate-row channel must suspend the scanner");
                assertButton(false, false, scannerButton);
                final var session2 = scanner;
                assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
                    while (session2.channels().getFirst().retainedSamples() == 0 && session2.failure() == null) Thread.sleep(5);
                });
                assertTrue(session2.channels().getFirst().retainedSamples() > 0, "candidate channel baseband empty");
                assertNull(session2.failure());

                SwingUtilities.invokeAndWait(() -> actions.closeChannel(candidateChannelId));
                management.submit(() -> {}).get(15, TimeUnit.SECONDS);
                assertTrue(field(controller, "scannerRunning").getBoolean(controller));
                assertButton(true, true, scannerButton);
            } finally {
                SwingUtilities.invokeAndWait(() -> actions.close(receiver.settings()));
                assertTrue(management.awaitTermination(15, TimeUnit.SECONDS));
                SwingUtilities.invokeAndWait(() -> { });
                receiver.close();
            }
        }
    }

    /** Clicks "Open channel..." and confirms the single multi-row dialog with the given row values. */
    private static void openChannelViaDialog(InspectorWindow window, String offset, String bandwidth) throws Exception {
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        Timer timer = new Timer(100, event -> {
            JDialog dialog = java.util.Arrays.stream(Window.getWindows())
                    .filter(value -> value instanceof JDialog d && d.isShowing() && d.getTitle().equals("Open channel"))
                    .map(value -> (JDialog) value).findFirst().orElse(null);
            if (dialog == null) return;
            ((Timer) event.getSource()).stop();
            try {
                JTable table = descendants(dialog).stream().filter(JTable.class::isInstance)
                        .map(JTable.class::cast).findFirst().orElseThrow();
                table.setRowSelectionInterval(0, 0);
                table.getModel().setValueAt(offset, 0, 0);
                table.getModel().setValueAt(bandwidth, 0, 1);
                button(dialog, "OK").doClick();
            } catch (Throwable e) { failure.set(e); dialog.dispose(); }
        });
        timer.start();
        try {
            SwingUtilities.invokeAndWait(() -> {
                for (var component : window.getContentPane().getComponents()) { }
                button(window, "Open channel...").doClick();
            });
        } finally { timer.stop(); }
        if (failure.get() != null) throw new AssertionError("Open channel dialog failed", failure.get());
    }

    private static AbstractButton button(java.awt.Container root, String text) {
        for (var component : descendants(root))
            if (component instanceof AbstractButton button && text.equals(button.getText())) return button;
        throw new AssertionError("Missing button: " + text);
    }

    private static java.util.List<java.awt.Component> descendants(java.awt.Container root) {
        var result = new java.util.ArrayList<java.awt.Component>();
        for (var component : root.getComponents()) {
            result.add(component);
            if (component instanceof java.awt.Container container) result.addAll(descendants(container));
        }
        return result;
    }

    private static void assertButton(boolean selected, boolean enabled, JToggleButton button) throws Exception {
        AtomicReference<Boolean> ok = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ok.set(button.isSelected() == selected && button.isEnabled() == enabled
                && button.getText().equals(selected ? "Stop scanner" : "Start scanner")));
        assertTrue(ok.get(), "scanner toggle expected selected=" + selected + " enabled=" + enabled);
    }

    private static Field field(Object object, String name) throws ReflectiveOperationException {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class FailingSession implements SignalScannerFactory.Session {
        final CountDownLatch closed = new CountDownLatch(1);
        @Override public boolean offer(ComplexSampleBlock block) { return false; }
        @Override public boolean offer(LeasedSampleBlock block) { return false; }
        @Override public SignalScannerFactory.Snapshot latest() { return null; }
        @Override public long droppedBlocks() { return 0; }
        @Override public Throwable failure() { return null; }
        @Override public void setScanning(boolean enabled) { throw new IllegalStateException("injected scanner control failure"); }
        @Override public void close() { closed.countDown(); }
    }

    private static final class BrokenStatusSession implements SignalScannerFactory.Session {
        final CountDownLatch closed = new CountDownLatch(1);
        @Override public boolean offer(ComplexSampleBlock block) { return false; }
        @Override public boolean offer(LeasedSampleBlock block) { return false; }
        @Override public SignalScannerFactory.Snapshot latest() { return null; }
        @Override public long droppedBlocks() { return 0; }
        @Override public Throwable failure() { return null; }
        @Override public java.util.List<SignalScannerFactory.ChannelStatus> channels() { throw new IllegalStateException("injected status failure"); }
        @Override public void close() { closed.countDown(); }
    }
}
