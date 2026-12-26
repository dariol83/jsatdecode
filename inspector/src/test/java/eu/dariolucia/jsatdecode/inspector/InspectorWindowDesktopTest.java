package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import eu.dariolucia.jsatdecode.api.source.SourceDescriptor;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumFrame;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumSettings;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Optional graphical smoke test; uses synthetic reduced spectra and no radio. */
public final class InspectorWindowDesktopTest {
    private InspectorWindowDesktopTest() { }

    /**
     * Exercises settings, connection/recording controls, live FFT changes, sidebar,
     * actual painting and close with an unfinished edit. Requires a desktop.
     *
     * @param args optional screenshot output path
     * @throws Exception if interaction, rendering or screenshot output fails
     */
    public static void main(String[] args) throws Exception {
        if (GraphicsEnvironment.isHeadless()) throw new IllegalStateException("Desktop smoke requires a graphical display");
        AtomicReference<InspectorWindow> view = new AtomicReference<>();
        AtomicReference<BufferedImage> capture = new AtomicReference<>();
        FakeActions actions = new FakeActions();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
                catch (Exception e) { throw new AssertionError(e); }
                InspectorSettings defaults = InspectorSettings.defaults();
                InspectorWindow window = new InspectorWindow(defaults, actions);
                view.set(window);
                window.setVisible(true);
                check(!window.getIconImages().isEmpty(), "Inspector icon did not load from its owning module");
                check(window.settings().equals(defaults), "Initial settings did not round-trip");
                JComboBox<?> factor = labeled(window, "Factor", JComboBox.class);
                JPanel decimationGroup = (JPanel) SwingUtilities.getAncestorOfClass(JPanel.class, factor);
                var border = (javax.swing.border.CompoundBorder) decimationGroup.getBorder();
                check(((javax.swing.border.TitledBorder) border.getOutsideBorder()).getTitle().equals("Software decimation"),
                        "Software decimation is not in its own group");
                check(factor.isEnabled(), "Software decimation disabled while disconnected");
                check(!button(window, "Start scanner").isEnabled(), "Scanner enabled while disconnected");
                AbstractButton noiseModel = button(window, "Assume flat Gaussian noise for SNR estimate");
                check(!noiseModel.isSelected(), "Gaussian SNR assumption should be off by default");
                noiseModel.doClick();
                check(noiseModel.isSelected(), "Gaussian SNR assumption did not enable");
                noiseModel.doClick();
                check(button(window, "Scanner settings...").isEnabled(), "Scanner settings unavailable while idle");
                check(!button(window, "Open channel...").isEnabled(), "Channel opening enabled while disconnected");
                factor.setSelectedItem(2);
                JComboBox<?> sources = labeled(window, "Source", JComboBox.class);
                for (int index = 0; index < sources.getItemCount(); index++)
                    if (((SourceDescriptor) sources.getItemAt(index)).id().equals("cf32")) sources.setSelectedIndex(index);
                labeled(window, "Recording file *", JTextField.class).setText("input.cf32");
                labeled(window, "Sample rate (Hz) *", JTextField.class).setText("48000.5");
                check(window.settings().sourceId().equals("cf32"), "Source selection did not reach settings");
                check(factor.getSelectedItem().equals(2) && window.settings().effectiveSampleRate() == 24000.25,
                        "Software decimation was not retained and applied to the file source");
                check(!button(window, "Test mode").isVisible(), "Radio diagnostics visible for a file source");
                check(!button(window, "Advanced...").isEnabled(), "Advanced enabled for a source without advanced settings");
                window.validate();
                JTextField fileField = labeled(window, "Recording file *", JTextField.class);
                check(fileField.getHeight() > 0 && SwingUtilities.convertPoint(fileField, 0, 0, window).y < 400,
                        "Source property layout did not resize when selecting a file source");
                for (int index = 0; index < sources.getItemCount(); index++)
                    if (((SourceDescriptor) sources.getItemAt(index)).id().equals("fmcomms2")) sources.setSelectedIndex(index);
                check(factor.getSelectedItem().equals(2), "Software decimation changed when returning to FMComms2");
                factor.setSelectedItem(1);
                check(window.settings().equals(defaults), "Returning to FMComms2 lost its configuration");
                for (int index = 0; index < sources.getItemCount(); index++)
                    if (((SourceDescriptor) sources.getItemAt(index)).id().equals("cf32")) sources.setSelectedIndex(index);
                check(labeled(window, "Recording file *", JTextField.class).getText().equals("input.cf32"), "Source draft was not retained");
                check(factor.getSelectedItem().equals(1), "Source draft overwrote the global software decimation");
                for (int index = 0; index < sources.getItemCount(); index++)
                    if (((SourceDescriptor) sources.getItemAt(index)).id().equals("fmcomms2")) sources.setSelectedIndex(index);
                JTextField rxBuffer = labeled(window, "RX buffer (samples)", JTextField.class);
                check(rxBuffer.getText().equals("16384"), "RX buffer sample default failed");
                AbstractButton testMode = button(window, "Test mode");
                // Source changes occur in this same EDT task; lay out before comparing coordinates.
                window.validate();
                check(button(window, "Advanced...").isEnabled() && button(window, "Advanced...").getY() > testMode.getY(),
                        "Advanced settings are not available below Test mode");
                check(testMode.isEnabled() && testMode.getY() > button(window, "Connect").getY(),
                        "Test mode is not available below Connect while disconnected");
                testMode.doClick();
                check(actions.tests == 1, "Test mode action missing");
                window.setTesting(true);
                check(!testMode.isEnabled() && !button(window, "Connect").isEnabled()
                                && !button(window, "Hide settings").isEnabled()
                                && !labeled(window, "Device URI", JTextField.class).isEnabled()
                                && !labeled(window, "Min dB", JSpinner.class).isEnabled()
                                && !labeled(window, "Format", JComboBox.class).isEnabled(),
                        "Inspector controls remain active during test mode");
                window.setTesting(false);
                check(testMode.isEnabled() && labeled(window, "Device URI", JTextField.class).isEnabled(),
                        "Inspector controls did not recover after test mode");
                JSpinner waterfallRate = labeled(window, "Lines per second", JSpinner.class);
                SpinnerNumberModel waterfallModel = (SpinnerNumberModel) waterfallRate.getModel();
                check(waterfallRate.getValue().equals(4) && waterfallModel.getMinimum().equals(1)
                        && waterfallModel.getMaximum().equals(15), "Waterfall default or bounds failed");
                check(SwingUtilities.convertPoint(waterfallRate, 0, 0, window).x > window.getWidth() / 2,
                        "Waterfall settings are not on the right");
                check(labeled(window, "Format", JComboBox.class).getSelectedItem() == RecordingFormat.CF32,
                        "Default recording format failed");
                labeled(window, "Tuning frequency (Hz)", JTextField.class).setText("137250000");
                labeled(window, "RF bandwidth (Hz)", JTextField.class).setText("1000000");
                labeled(window, "PHY sample rate (Hz)", JTextField.class).setText("4000000");
                factor.setSelectedItem(8);
                labeled(window, "RX1 manual gain (dB)", JTextField.class).setText("55");
                rxBuffer.setText("4097");
                labeled(window, "Storage folder", JTextField.class).setText(Path.of("target", "inspector-recordings").toAbsolutePath().toString());
                button(window, "Connect").doClick();
                check(actions.connections == 1, "Connection action missing");
                check(actions.connectedSettings.centerFrequency() == 137_250_000, "Tuning setting failed");
                check(actions.connectedSettings.effectiveSampleRate() == 500_000, "Decimation settings failed");
                check(actions.connectedSettings.source().configuration().getDouble("manual_gain1") == 55, "Gain settings failed");
                check(actions.connectedSettings.source().configuration().getInt("buffer_size") == 4097, "RX buffer sample count changed before connection");
                check(!labeled(window, "Device URI", JTextField.class).isEnabled(), "Hardware edits enabled during connection");
                window.setConnection(true, false);
                editScannerSettings(window, false);
                check(actions.scannerSettings != null && actions.scannerSettings.fftSize() == 8192
                                && actions.scannerSettings.hopSamples() == 4096 && actions.scannerSettings.masks().size() == 1
                                && actions.scannerSettings.inputLevelThreshold() == 0.9,
                        "Scanner dialog did not submit the requested overlap");
                check(window.settings().scannerSettings().equals(actions.scannerSettings), "Scanner settings were not retained");
                button(window, "Start scanner").doClick();
                check(actions.scannerStarts == 1, "Scanner start action missing");
                window.setDiscovery(true, false, "Scanner ready");
                check(discoveryTablePane(window).isVisible(), "Candidate table not visible while scanning");
                check(!button(window, "Scanner settings...").isEnabled(), "Scanner settings enabled during scanning");
                var firstCandidate = new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Candidate(1, "NEW", -10, -10, 5, 1, false, "LOCAL_MEDIAN", 0, -12.5, -7.5);
                var secondCandidate = new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Candidate(2, "TRACKED", 10, 10, 5, 1, false, "LOCAL_MEDIAN", 0, 7.5, 12.5);
                window.displayDiscovery(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Snapshot(0, 0, 0, false, 0, 0,
                        List.of(firstCandidate, secondCandidate)), 0);
                JTable discoveryTable = descendants(window).stream().filter(JTable.class::isInstance)
                        .map(JTable.class::cast).findFirst().orElseThrow();
                discoveryTable.getRowSorter().toggleSortOrder(1);
                discoveryTable.setRowSelectionInterval(0, 0);
                long selectedId = (Long) discoveryTable.getValueAt(0, 0);
                window.displayDiscovery(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.Snapshot(1024, 0, 0, false, 0, 0,
                        List.of(secondCandidate, firstCandidate)), 0);
                check((Long) discoveryTable.getValueAt(discoveryTable.getSelectedRow(), 0) == selectedId,
                        "Scanner selection did not survive an update");
                openCandidateChannel(window);
                check(actions.selectedCandidates.equals(List.of(selectedId)) && actions.selectedBandwidth == 600
                                && actions.selectedHold == 0 && actions.selectedBudget.milliseconds()==1100 && actions.selectedRateSearch.equals(
                                        new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch(100, 300)),
                        "Candidate selection, bandwidth or hold did not reach the channel action");
                button(window, "Stop scanner").doClick();
                check(actions.scannerStops == 1, "Scanner stop action missing");
                window.setDiscovery(false, false, "Scanner off");
                check(!discoveryTablePane(window).isVisible(), "Candidate table visible while scanner disabled");
                JSpinner sensitivity = labeled(window, "Sensitivity (dB above noise)", JSpinner.class);
                sensitivity.setValue(30.0);
                check(actions.scannerSettings != null && actions.scannerSettings.thresholdDb() == 30.0,
                        "Sensitivity spinner did not update the scanner threshold");
                sensitivity.setValue(25.0);
                var channelRequest = new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelRequest(1000, 600, 4, 127, 128);
                window.displayChannels(List.of(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelStatus(11, channelRequest, 2000, 128, 128, 0, 0.25)));
                check(!button(window, "Scanner settings...").isEnabled(), "Scanner settings enabled with an active channel");
                eu.dariolucia.jsatdecode.ui.swing.SpectrumPanel channelPlot = descendants(window).stream()
                        .filter(eu.dariolucia.jsatdecode.ui.swing.SpectrumPanel.class::isInstance)
                        .map(eu.dariolucia.jsatdecode.ui.swing.SpectrumPanel.class::cast)
                        .filter(panel -> ((javax.swing.border.TitledBorder) panel.getBorder()).getTitle().startsWith("Selected channel"))
                        .findFirst().orElseThrow();
                check(channelPlot.getMinimumSize().width > 0, "Channel plot has no minimum width");
                check(SwingUtilities.getAncestorOfClass(JScrollPane.class, channelPlot) != null,
                        "Channel plot is not in a scroll pane and can be squeezed to zero width");
                check(!sensitivity.isEnabled(), "Sensitivity spinner enabled with an active channel");
                check(window.selectedChannelId() == 11, "Active channel ID did not reach the spectrum preview");
                var evidence = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot(
                        11, 0, 0, 0, 2000, 128, 0, 0, List.of());
                window.displayFeatures(evidence);
                check(button(window, "Export RF evidence...").isEnabled(), "Current evidence not exportable");
                var newSearch = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch(100, 300);
                window.setRateSearch(newSearch);
                check(!button(window, "Export RF evidence...").isEnabled(), "Old evidence survived rate change");
                window.displayFeatures(evidence);
                check(!button(window, "Export RF evidence...").isEnabled(), "Old rate evidence accepted");
                window.setRateSearch(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch.automatic());
                window.displayFeatures(evidence);
                window.displayChannels(List.of(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelStatus(
                        11, channelRequest, 2000, 128, 128, 1, 0.25)));
                check(!button(window, "Export RF evidence...").isEnabled(), "Old evidence survived channel generation change");
                window.displayChannels(List.of(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelStatus(
                        11, channelRequest, 2000, 128, 128, 0, 0.25)));
                double[] channelPower = new double[1024];
                channelPower[512] = 1;
                window.displayChannelSpectrum(new eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelSpectrum(
                        11, 0, 0, 0, 2000, WindowFunction.HANN, channelPower));
                button(window, "Reset selected channel").doClick();
                check(actions.resetChannel == 11, "Selected channel reset action missing");
                editChannel(window, "1500", "800");
                check(actions.reconfiguredChannel == 11 && actions.reconfiguredOffset == 1500 && actions.reconfiguredBandwidth == 800
                                && actions.reconfiguredBudget.milliseconds()==1300 && actions.reconfiguredRateSearch.equals(new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch(120, 350)),
                        "Channel reconfigure action, offset or bandwidth missing");
                check(button(window, "Stop selected channel").isEnabled(), "Channel stop disabled while active");
                button(window, "Stop selected channel").doClick();
                check(actions.stoppedChannel == 11, "Selected channel stop action missing");
                window.displayChannels(List.of());
                editScannerSettings(window, true);
                check(window.settings().scannerSettings() == null, "Automatic scanner settings were not restored");
                check(!button(window, "Advanced...").isEnabled(), "Advanced enabled while connected");
                check(!testMode.isEnabled(), "Test mode enabled during normal radio reception");
                check(labeled(window, "Tuning frequency (Hz)", JTextField.class).isEnabled(), "Runtime tuning edits disabled while connected");
                check(labeled(window, "RX1 manual gain (dB)", JTextField.class).isEnabled(), "Runtime gain edits disabled while connected");
                check(!labeled(window, "PHY sample rate (Hz)", JTextField.class).isEnabled(), "Setup edits enabled while connected");
                check(!labeled(window, "Source", JComboBox.class).isEnabled(), "Source switching enabled while connected");
                check(!factor.isEnabled(), "Software decimation changed while connected");
                button(window, "Apply source changes").doClick();
                check(actions.updates == 1, "Runtime source update action missing");
                check(labeled(window, "Min dB", JSpinner.class).isEnabled(), "FFT edits disabled while connected");
                labeled(window, "Min dB", JSpinner.class).setValue(-100.0);
                labeled(window, "Max dB", JSpinner.class).setValue(40.0);
                labeled(window, "Type", JComboBox.class).setSelectedItem(WindowFunction.HAMMING);
                labeled(window, "Rate (Hz)", JSpinner.class).setValue(7.5);
                labeled(window, "Samples", JComboBox.class).setSelectedItem(131072);
                labeled(window, "Averaging", JComboBox.class).setSelectedItem("Highest");
                waterfallRate.setValue(15);
                labeled(window, "Format", JComboBox.class).setSelectedItem(RecordingFormat.CS16);
            });
            check(actions.fftChanged.await(3, TimeUnit.SECONDS), "Live FFT change was not delivered");
            SwingUtilities.invokeAndWait(() -> {
                InspectorWindow window = view.get();
                InspectorSettings settings = window.settings();
                check(actions.fftSettings.fftSize() == 131072 && actions.fftSettings.averaging() == 4,
                        "FFT size or averaging settings failed");
                check(actions.fftSettings.window() == WindowFunction.HAMMING && actions.fftSettings.fftRate() == 7.5,
                        "FFT type or rate settings failed");
                check(actions.fftSettings.waterfallRate() == 15, "Live waterfall rate change failed");
                button(window, "Start storage").doClick();
                check(actions.recordings == 1, "Recording action missing");
                check(actions.recordedSettings.storageFormat() == RecordingFormat.CS16, "Recording format was not submitted");
                check(!labeled(window, "Storage folder", JTextField.class).isEnabled(), "Folder edits enabled during recording start");
                check(!labeled(window, "Format", JComboBox.class).isEnabled(), "Format edits enabled during recording start");
                window.setRecording(true, false);
                check(!labeled(window, "Format", JComboBox.class).isEnabled(), "Format edits enabled during recording");
                check(labeled(window, "Lines per second", JSpinner.class).isEnabled(), "Waterfall edits disabled during recording");
                button(window, "Stop storage").doClick();
                check(actions.stops == 1, "Stop recording action missing");
                window.setRecording(false, false);
                check(labeled(window, "Storage folder", JTextField.class).isEnabled(), "Folder did not unlock after recording");
                check(labeled(window, "Format", JComboBox.class).isEnabled(), "Format did not unlock after recording");
                button(window, "Disconnect").doClick();
                check(actions.disconnections == 1, "Disconnect action missing");
                window.setConnection(false, false);
                check(labeled(window, "Device URI", JTextField.class).isEnabled(), "Hardware edits did not unlock after disconnect");
                check(labeled(window, "Factor", JComboBox.class).isEnabled(), "Software decimation did not unlock after disconnect");
                button(window, "Connect").doClick();
                window.setConnection(true, false);
                button(window, "Hide settings").doClick();
                check(window.settings().sidebarCollapsed(), "Sidebar did not collapse");
                button(window, "Show settings").doClick();
                check(!window.settings().sidebarCollapsed(), "Sidebar did not expand");
                window.validate();
                JTextField uri = labeled(window, "Device URI", JTextField.class);
                Point uriPosition = SwingUtilities.convertPoint(uri, 0, 0, window);
                check(uri.getHeight() > 0 && uriPosition.y < 400, "Source property rows collapsed or drifted below the viewport");
                check(uriPosition.x + uri.getWidth() <= window.getWidth() - 20, "Source property editor clips beyond the sidebar");
                window.clearPlots();
                List<SpectrumFrame> rows = syntheticFrames(settings);
                window.display(rows.get(rows.size() - 1), rows);
                window.setStatus("Synthetic desktop verification | 500000 samples/s | 500000 Hz span");
                BufferedImage image = new BufferedImage(window.getWidth(), window.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = image.createGraphics();
                try { window.paintAll(graphics); }
                finally { graphics.dispose(); }
                capture.set(image);
                labeled(window, "Tuning frequency (Hz)", JTextField.class).setText("unfinished");
                window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
                check(actions.closedSettings != null, "Unfinished edit prevented application close");
                check(actions.closedSettings.centerFrequency() == settings.centerFrequency(), "Close lost the last valid settings");
                check(actions.closedSettings.source().configuration().getInt("buffer_size") == 4097, "Close converted or lost the RX sample count");
                check(actions.closedSettings.waterfallRate() == 15 && actions.closedSettings.storageFormat() == RecordingFormat.CS16,
                        "Close lost waterfall or recording format settings");
                InspectorWindow unavailable = new InspectorWindow(InspectorSettings.defaults().withSource(new InspectorSourceSettings("unavailable", java.util.Map.of(), 4)),
                        new FakeActions(), InspectorSources.available());
                try {
                    check(unavailable.settings().sourceId().equals("fmcomms2"), "Missing saved provider did not fall back to FMComms2");
                    check(unavailable.settings().source().softwareDecimation() == 4, "Fallback source lost software decimation");
                }
                finally { unavailable.dispose(); }
                InspectorWindow noProviders = new InspectorWindow(InspectorSettings.defaults(), new FakeActions(), java.util.Map.of());
                try { check(!button(noProviders, "Connect").isEnabled(), "Connection enabled without providers"); }
                finally { noProviders.dispose(); }
            });
            if (args.length > 0) {
                Path output = Path.of(args[0]).toAbsolutePath();
                Files.createDirectories(output.getParent());
                ImageIO.write(capture.get(), "png", output.toFile());
            }
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (view.get() != null) view.get().dispose();
            });
        }
        System.out.println("Inspector desktop smoke passed: settings, hardware/recording controls, live FFT, sidebar, rendering and close.");
    }

    private static List<SpectrumFrame> syntheticFrames(InspectorSettings settings) {
        SpectrumSettings spectrum = new SpectrumSettings(settings.fftSize(), settings.window(), settings.fftRate(),
                settings.fftRate(), 1, settings.minDb(), settings.maxDb(), 1024, settings.frequencyHz());
        ArrayList<SpectrumFrame> rows = new ArrayList<>();
        for (int second = 0; second < 200; second++) {
            double[] db = new double[1024];
            for (int column = 0; column < db.length; column++) {
                double carrier = 110 * Math.exp(-Math.pow((column - 512.0) / 3.5, 2));
                double left = 75 * Math.exp(-Math.pow((column - 310.0 - 0.09 * second) / 7, 2));
                double right = 68 * Math.exp(-Math.pow((column - 725.0 + 0.07 * second) / 14, 2));
                double noise = 4 * Math.sin(column * 0.78 + second * 2.1) + 3 * Math.cos(column * 1.91 + second);
                db[column] = -88 + noise + carrier + left + right;
            }
            rows.add(new SpectrumFrame("Spectrum", SpectrumFrame.State.READY, spectrum, settings.effectiveSampleRate(),
                    settings.frequencyHz(), true, 1_800_000_000_000_000_000L + second * 1_000_000_000L, db));
        }
        return rows;
    }

    private static <T extends Component> T labeled(Container root, String label, Class<T> type) {
        for (Component component : descendants(root)) {
            if (component instanceof JLabel text && text.getText().equals(label) && type.isInstance(text.getLabelFor()))
                return type.cast(text.getLabelFor());
        }
        throw new AssertionError("Missing field: " + label);
    }

    private static void editScannerSettings(InspectorWindow window, boolean automatic) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Timer timer = new Timer(100, event -> {
            JDialog dialog = java.util.Arrays.stream(Window.getWindows())
                    .filter(value -> value instanceof JDialog d && d.isShowing() && d.getTitle().equals("Scanner settings"))
                    .map(value -> (JDialog) value).findFirst().orElse(null);
            if (dialog == null) return;
            ((Timer) event.getSource()).stop();
            try {
                if (!automatic) {
                    labeled(dialog, "FFT samples", JComboBox.class).setSelectedItem(8192);
                    labeled(dialog, "Hop (input samples)", JSpinner.class).setValue(4096);
                    labeled(dialog, "Suspect masks (lower Hz, upper Hz, label)", JTextArea.class).setText("-100, 100, DC");
                    labeled(dialog, "Flag high input values", JCheckBox.class).setSelected(true);
                    labeled(dialog, "Input component threshold", JSpinner.class).setValue(0.9);
                }
                button(dialog, automatic ? "Use automatic" : "Apply").doClick();
            } catch (Throwable e) { failure.set(e); dialog.dispose(); }
        });
        timer.start();
        try { button(window, "Scanner settings...").doClick(); }
        finally { timer.stop(); }
        if (failure.get() != null) throw new AssertionError("Scanner settings dialog failed", failure.get());
    }

    private static void editChannel(InspectorWindow window, String offset, String bandwidth) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Timer timer = new Timer(100, event -> {
            JDialog dialog = java.util.Arrays.stream(Window.getWindows())
                    .filter(value -> value instanceof JDialog d && d.isShowing() && d.getTitle().equals("Change channel"))
                    .map(value -> (JDialog) value).findFirst().orElse(null);
            if (dialog == null) return;
            ((Timer) event.getSource()).stop();
            try {
                List<JTextField> fields = descendants(dialog).stream().filter(JTextField.class::isInstance)
                        .map(JTextField.class::cast).toList();
                fields.get(0).setText(offset);
                fields.get(1).setText(bandwidth);
                fields.stream().filter(f -> "rate-min-hz".equals(f.getName())).findFirst().orElseThrow().setText("120");
                fields.stream().filter(f -> "rate-max-hz".equals(f.getName())).findFirst().orElseThrow().setText("350");
                fields.stream().filter(f -> "provider-budget-ms".equals(f.getName())).findFirst().orElseThrow().setText("1300");
                button(dialog, "OK").doClick();
            } catch (Throwable e) { failure.set(e); dialog.dispose(); }
        });
        timer.start();
        try { button(window, "Change channel...").doClick(); }
        finally { timer.stop(); }
        if (failure.get() != null) throw new AssertionError("Channel change dialog failed", failure.get());
    }

    private static void openCandidateChannel(InspectorWindow window) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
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
                check(table.editCellAt(0, 1), "Bandwidth cell did not enter edit mode");
                ((JTextField) table.getEditorComponent()).setText("600");
                descendants(dialog).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
                        .filter(f -> "rate-min-hz".equals(f.getName())).findFirst().orElseThrow().setText("100");
                descendants(dialog).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
                        .filter(f -> "rate-max-hz".equals(f.getName())).findFirst().orElseThrow().setText("300");
                descendants(dialog).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
                        .filter(f -> "provider-budget-ms".equals(f.getName())).findFirst().orElseThrow().setText("1100");
                button(dialog, "OK").doClick();
            } catch (Throwable e) { failure.set(e); dialog.dispose(); }
        });
        timer.start();
        try { button(window, "Open channel...").doClick(); }
        finally { timer.stop(); }
        if (failure.get() != null) throw new AssertionError("Channel open dialog failed", failure.get());
    }

    private static JScrollPane discoveryTablePane(Container root) {
        return descendants(root).stream().filter(JScrollPane.class::isInstance).map(JScrollPane.class::cast)
                .filter(pane -> pane.getViewport().getView() instanceof JTable).findFirst().orElseThrow();
    }

    private static AbstractButton button(Container root, String text) {
        for (Component component : descendants(root))
            if (component instanceof AbstractButton button && text.equals(button.getText())) return button;
        throw new AssertionError("Missing button: " + text);
    }

    private static List<Component> descendants(Container root) {
        ArrayList<Component> result = new ArrayList<>();
        for (Component component : root.getComponents()) {
            result.add(component);
            if (component instanceof Container container) result.addAll(descendants(container));
        }
        return result;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static final class FakeActions implements InspectorWindow.Actions {
        final CountDownLatch fftChanged = new CountDownLatch(1);
        int connections, disconnections, recordings, stops, tests, updates, scannerStarts, scannerStops;
        long stoppedChannel = -1, resetChannel = -1, reconfiguredChannel = -1;
        double reconfiguredOffset, reconfiguredBandwidth;
        List<Long> selectedCandidates = List.of();
        double selectedBandwidth;
        eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch selectedRateSearch, reconfiguredRateSearch;
        eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget selectedBudget, reconfiguredBudget;
        int selectedHold;
        InspectorSettings connectedSettings, fftSettings, recordedSettings, closedSettings;
        eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ScannerSettings scannerSettings;

        @Override
        public void connect(InspectorSettings settings) { connections++; connectedSettings = settings; }
        @Override
        public void disconnect() { disconnections++; }
        @Override
        public void testMode(InspectorSettings settings) { tests++; }
        @Override
        public void startRecording(InspectorSettings settings) { recordings++; recordedSettings = settings; }
        @Override
        public void stopRecording() { stops++; }
        @Override
        public void changeFft(InspectorSettings settings) { fftSettings = settings; fftChanged.countDown(); }
        @Override
        public void updateSource(InspectorSettings settings) { updates++; }
        @Override public void startDiscovery() { scannerStarts++; }
        @Override public void stopDiscovery() { scannerStops++; }
        @Override public void changeDiscoverySettings(eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ScannerSettings settings) { scannerSettings = settings; }
        @Override public void openCandidateChannels(List<Long> ids, List<Double> offsets, double bandwidth, int hold) {
            selectedCandidates = ids; selectedBandwidth = bandwidth; selectedHold = hold;
        }
        @Override public void openCandidateChannels(List<Long> ids, List<Double> offsets, double bandwidth, int hold,
                                                     eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search) {
            selectedRateSearch = search; openCandidateChannels(ids, offsets, bandwidth, hold);
        }
        @Override public void openCandidateChannels(List<Long> ids,List<Double> offsets,double bandwidth,int hold,
                eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search,
                eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) {
            selectedBudget=budget;openCandidateChannels(ids,offsets,bandwidth,hold,search);
        }
        @Override public void closeChannel(long id) { stoppedChannel = id; }
        @Override public void resetChannel(long id) { resetChannel = id; }
        @Override public void reconfigureChannel(long id, double offsetHz, double bandwidthHz) {
            reconfiguredChannel = id; reconfiguredOffset = offsetHz; reconfiguredBandwidth = bandwidthHz;
        }
        @Override public void reconfigureChannel(long id, double offsetHz, double bandwidthHz,
                                                 eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search) {
            reconfiguredRateSearch = search; reconfigureChannel(id, offsetHz, bandwidthHz);
        }
        @Override public void reconfigureChannel(long id,double offsetHz,double bandwidthHz,
                eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search,
                eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) {
            reconfiguredBudget=budget;reconfigureChannel(id,offsetHz,bandwidthHz,search);
        }
        @Override
        public void close(InspectorSettings settings) { closedSettings = settings; }
    }
}
