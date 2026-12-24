package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.GraphicsEnvironment;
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
                    SwingUtilities.invokeAndWait(() -> recovered.set(openButton.isEnabled()));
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
