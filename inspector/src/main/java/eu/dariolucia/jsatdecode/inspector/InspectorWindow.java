package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import eu.dariolucia.jsatdecode.api.source.DiagnosticSampleSourceFactory;
import eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
import eu.dariolucia.jsatdecode.api.source.SourceDescriptor;
import eu.dariolucia.jsatdecode.api.source.SourcePropertyDescriptor;
import eu.dariolucia.jsatdecode.ui.ApplicationIcon;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumFrame;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumPanel;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumSettings;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.LinkedHashMap;

/* EDT-owned application view. Actions only hand requests to the controller. */
final class InspectorWindow extends JFrame {
    interface Actions {
        void connect(InspectorSettings settings);
        void disconnect();
        void testMode(InspectorSettings settings);
        void startRecording(InspectorSettings settings);
        void stopRecording();
        void changeFft(InspectorSettings settings);
        default void updateSource(InspectorSettings settings) { }
        default void startDiscovery() { }
        default void stopDiscovery() { }
        default void changeDiscoverySettings(SignalScannerFactory.ScannerSettings settings) { }
        default void openChannels(List<Double> offsets, double bandwidthHz) { }
        default void openChannels(List<Double> offsets, double bandwidthHz, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search) { openChannels(offsets, bandwidthHz); }
        default void openChannels(List<Double> offsets, double bandwidthHz, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) { openChannels(offsets,bandwidthHz,search); }
        default void openCandidateChannels(List<Long> candidateIds, List<Double> offsets, double bandwidthHz, int holdWindows) { }
        default void openCandidateChannels(List<Long> ids, List<Double> offsets, double bandwidth, int hold, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search) { openCandidateChannels(ids, offsets, bandwidth, hold); }
        default void openCandidateChannels(List<Long> ids, List<Double> offsets, double bandwidth, int hold, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) { openCandidateChannels(ids,offsets,bandwidth,hold,search); }
        default void closeChannel(long id) { }
        default void resetChannel(long id) { }
        default void reconfigureChannel(long id, double offsetHz, double bandwidthHz) { }
        default void reconfigureChannel(long id, double offsetHz, double bandwidthHz, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search) { reconfigureChannel(id, offsetHz, bandwidthHz); }
        default void reconfigureChannel(long id, double offsetHz, double bandwidthHz, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search, eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) { reconfigureChannel(id,offsetHz,bandwidthHz,search); }
        default void exportChannel(long id, Path path) { }
        default void exportFeatures(long id, Path path) { }
        default void startAutomaticDemodulation(long id) { }
        default void stopAutomaticDemodulation() { }
        default void startAssistedLiveDemodulation(long id,String provider,eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration,Map<String,Double> parameters) { }
        default void exportLiveDemodulation(long id,eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation observation,boolean assisted,Map<String,Double> parameters,Path path) {
            if(assisted || !parameters.isEmpty())throw new UnsupportedOperationException("Assisted live export unavailable");
            exportAutomaticDemodulation(id,observation,path);
        }
        default void exportAutomaticDemodulation(long id, eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation observation, Path path) { }
        default void runDemodulation(long id, String provider, eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration) { }
        default void runDemodulation(long id, String provider, eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration, Map<String,Double> parameters) { if(!parameters.isEmpty())throw new UnsupportedOperationException("Provider parameters unavailable");runDemodulation(id,provider,configuration); }
        default void exportDemodulation(long id, eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration,
                                        eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output output, Path path) { }
        default void exportDemodulation(long id, eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration,
                                        eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output output, Path path, Map<String,Double> parameters) { if(!parameters.isEmpty())throw new UnsupportedOperationException("Provider parameter export unavailable");exportDemodulation(id,configuration,output,path); }
        void close(InspectorSettings settings);
    }

    private final Actions actions;
    private final Map<String, SampleSourceFactory> sourceFactories;
    private final Map<String, InspectorSourceSettings> sourceDrafts = new LinkedHashMap<>();
    private final JComboBox<SourceDescriptor> sourceSelector = new JComboBox<>();
    private final JComboBox<Integer> decimation = new JComboBox<>(new Integer[]{1, 2, 4, 8, 16, 32, 64});
    private final JPanel sourcePropertiesContainer = new JPanel(new BorderLayout());
    private final JButton applySource = new JButton("Apply source changes");
    private final InspectorSourceSettings legacySelection;
    private SourceConfigurationPanel sourceProperties;
    private String selectedSourceId;
    private final JSpinner minimumDb;
    private final JSpinner maximumDb;
    private final JComboBox<WindowFunction> window;
    private final JSpinner fftRate;
    private final JComboBox<Integer> fftSize;
    private final JComboBox<String> averaging;
    private final JComboBox<String> averagingDomain;
    private final JSpinner waterfallRate;
    private final JTextField storageFolder;
    private final JComboBox<RecordingFormat> storageFormat;
    private final JButton browse = new JButton("Browse…");
    private final JToggleButton connection = new JToggleButton("Connect");
    private final JButton testMode = new JButton("Test mode");
    private final JButton advanced = new JButton("Advanced...");
    private final JToggleButton recording = new JToggleButton("Start storage");
    private final JToggleButton discovery = new JToggleButton("Start scanner");
    private final JButton discoverySettings = new JButton("Scanner settings...");
    private final DiscoveryTableModel discoveryModel = new DiscoveryTableModel();
    private final JTable discoveryTable = new JTable(discoveryModel);
    private final JCheckBox discoveryOverlay = new JCheckBox("Show candidate overlay", true);
    private final JCheckBox gaussianNoiseAssumed = new JCheckBox("Assume flat Gaussian noise for SNR estimate", false);
    private List<SignalScannerFactory.Candidate> discoveryCandidates = List.of();
    private final JLabel discoveryStatus = new JLabel("Scanner off");
    private final JButton openChannel = new JButton("Open channel...");
    private final JButton closeChannel = new JButton("Stop selected channel");
    private final JButton resetChannel = new JButton("Reset selected channel");
    private final JButton retuneChannel = new JButton("Change channel...");
    private final JButton exportChannel = new JButton("Export selected channel...");
    private final JButton exportFeatures = new JButton("Export RF evidence...");
    private final JButton startAutoTrials = new JButton("Start automatic trials");
    private final JButton startAssistedLive = new JButton("Start assisted live trial...");
    private final JButton stopAutoTrials = new JButton("Stop live trials");
    private final JButton exportAutoTrials = new JButton("Export latest live symbols...");
    private final JLabel autoPlotTitle = new JLabel("No live symbol block");
    private final TrialConstellationPanel autoConstellation = new TrialConstellationPanel(null);
    private eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation autoObservation;
    private long autoObservationChannel=-1;
    private boolean autoObservationAssisted; private Map<String,Double> autoObservationParameters=Map.of();
    private final JLabel autoTrialsStatus = new JLabel("Live trials off");
    private final JButton assistedDemodulation = new JButton("Assisted demodulation snapshot...");
    private final JLabel channelTitle = new JLabel("No channels");
    private final JLabel channelOffset = new JLabel(" ");
    private final JLabel channelPassband = new JLabel(" ");
    private final JLabel channelRate = new JLabel(" ");
    private final JLabel channelPower = new JLabel(" ");
    private final JLabel channelState = new JLabel(" ");
    private final JPanel channelInfo = new JPanel(new GridLayout(0, 1, 0, 0));
    private JScrollPane discoveryTablePane;
    private boolean channelActive;
    private long activeChannelId = -1;
    private SignalScannerFactory.ChannelStatus activeChannel;
    private eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch requestedRateSearch = eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch.automatic();
    private eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget requestedProviderBudget = eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget.defaults();
    private JSpinner sensitivity;
    private final JLabel channelDrops = new JLabel("Analysis drops: 0");
    private final JTextArea channelFeatures = new JTextArea("Waiting for channel evidence", 8, 24);
    private final RateHypothesisSummary rateHypothesisSummary = new RateHypothesisSummary();
    private final FrequencyDeviationPanel frequencyDeviation = new FrequencyDeviationPanel();
    private final RateEvidencePanel rateEvidence = new RateEvidencePanel();
    private final RateCorrelationPanel rateCorrelation = new RateCorrelationPanel();
    private final RateEvidencePanel transitionRateEvidence = new RateEvidencePanel(true);
    private final RateCorrelationPanel transitionRateCorrelation = new RateCorrelationPanel(true);
    private final RateEvidencePanel conjugateCyclicEvidence = new RateEvidencePanel(2);
    private eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot displayedFeatures;
    private final JToggleButton sidebarToggle = new JToggleButton("Hide settings");
    private final JLabel effectiveRate = new JLabel();
    private final JLabel status = new JLabel("Disconnected");
    private final eu.dariolucia.jsatdecode.ui.swing.RxBufferIndicator rxBuffer = new eu.dariolucia.jsatdecode.ui.swing.RxBufferIndicator();
    private final JPanel sidebarContainer = new JPanel(new BorderLayout());
    private final List<JComponent> fftControls = new ArrayList<>();
    private final SpectrumPanel spectrum;
    private final SpectrumPanel channelSpectrum;
    private final WaterfallPanel waterfall = new WaterfallPanel();
    private final Timer fftChanges;
    private final JSplitPane horizontalSplit;
    private InspectorSettings lastValidSettings;
    private boolean connected;
    private boolean connectionBusy;
    private boolean storing;
    private boolean recordingBusy;
    private boolean closing;
    private boolean collecting;
    private boolean testing;
    private boolean sourceUpdating;
    private boolean scanning, scannerBusy, channelBusy;
    private int sidebarWidth = 325;
    private volatile int columns = 2048;

    InspectorWindow(InspectorSettings initial, Actions actions) {
        this(initial, actions, InspectorSources.available());
    }

    InspectorWindow(InspectorSettings initial, Actions actions, Map<String, SampleSourceFactory> factories) {
        super("JSatInspector");
        requireEdt();
        ApplicationIcon.INSPECTOR.applyTo(this, JSatInspector.class);
        this.actions = Objects.requireNonNull(actions);
        lastValidSettings = Objects.requireNonNull(initial);
        sourceFactories = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(factories));
        InspectorSourceSettings selection = InspectorSources.selection(initial);
        legacySelection = initial.source() == null ? selection : null;
        sourceFactories.values().forEach(factory -> sourceSelector.addItem(factory.descriptor()));
        sourceSelector.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object item, int index, boolean selected, boolean focused) {
                return super.getListCellRendererComponent(list, item instanceof SourceDescriptor descriptor ? descriptor.name() : item,
                        index, selected, focused);
            }
        });
        sourceSelector.setMinimumSize(new Dimension(40, sourceSelector.getPreferredSize().height));
        String initialId = sourceFactories.containsKey(selection.id()) ? selection.id()
                : sourceFactories.containsKey("fmcomms2") ? "fmcomms2" : sourceFactories.keySet().stream().findFirst().orElse(null);
        if (initialId != null) {
            sourceSelector.setSelectedItem(sourceFactories.get(initialId).descriptor());
            showSource(initialId, initialId.equals(selection.id()) ? selection :
                    new InspectorSourceSettings(initialId, Map.of(), selection.softwareDecimation()));
        }
        decimation.setToolTipText("Applied after acquisition for every source. Disconnect to change; hardware decimation is configured separately.");
        minimumDb = decimalSpinner(initial.minDb(), -1000, 1000, 5, "0.0");
        maximumDb = decimalSpinner(initial.maxDb(), -1000, 1000, 5, "0.0");
        window = new JComboBox<>(WindowFunction.values());
        window.setSelectedItem(initial.window());
        window.setToolTipText("FFT window function; spectrum levels are relative dB.");
        fftRate = decimalSpinner(initial.fftRate(), 0.5, 30, 0.5, "0.0");
        fftSize = new JComboBox<>(new Integer[]{1024, 2048, 4096, 8192, 16384, 32768, 65536, 131072});
        fftSize.setSelectedItem(initial.fftSize());
        averaging = new JComboBox<>(new String[]{"None", "Low", "Medium", "High", "Highest"});
        averaging.setSelectedIndex(initial.averaging());
        averagingDomain = new JComboBox<>(new String[]{"Linear power", "dB power (SatDump-like)"});
        averagingDomain.setSelectedIndex(initial.averagingDomain().ordinal());
        averagingDomain.getAccessibleContext().setAccessibleName("FFT averaging domain");
        waterfallRate = integerSpinner(initial.waterfallRate(), 1, 15, 1);
        waterfallRate.setToolTipText("Waterfall lines per second, independent of the spectrum update rate.");
        var scannerDefaults = initial.scannerSettings() == null
                ? SignalScannerFactory.ScannerSettings.defaults(initial.effectiveSampleRate()) : initial.scannerSettings();
        sensitivity = decimalSpinner(scannerDefaults.thresholdDb(), 0.1, 100, 0.5, "0.0");
        sensitivity.setToolTipText("Scanner sensitivity: detection threshold in dB above the local noise median. "
                + "Applied to the stored scanner settings; a running scanner is unaffected.");
        sensitivity.addChangeListener(event -> applySensitivity());
        storageFolder = new JTextField(initial.storageFolder().toString(), 16);
        storageFolder.setToolTipText("Folder for IQ recordings (.cf32 or .cs16).");
        storageFormat = new JComboBox<>(RecordingFormat.values());
        storageFormat.setSelectedItem(initial.storageFormat());
        storageFormat.setToolTipText("Little-endian interleaved IQ: CF32 float32 or CS16 signed 16-bit samples.");
        spectrum = new SpectrumPanel("Spectrum", new SpectrumSettings(initial.fftSize(), initial.window(),
                initial.fftRate(), initial.fftRate(), 1, initial.minDb(), initial.maxDb(), 4096,
                initial.centerFrequency()), value -> columns = Math.max(1, Math.min(4096, value)));
        channelSpectrum = new SpectrumPanel("Selected channel (relative dB/bin)",
                new SpectrumSettings(1024, WindowFunction.HANN, 4, 4, 1, -160, 20, 4096, Double.NaN), value -> { });
        channelFeatures.setEditable(false);
        channelFeatures.setLineWrap(true);
        channelFeatures.setWrapStyleWord(true);
        channelFeatures.setToolTipText("Relative, exploratory observations. Modulation and rate candidates are not validated decodes.");
        channelSpectrum.setPreferredSize(new Dimension(275, 190));
        // Keep the channel plot visible at any window width: the panel keeps a
        // minimum width and scrolls horizontally when the sidebar is narrow.
        channelSpectrum.setMinimumSize(new Dimension(240, 190));
        channelSpectrum.setToolTipText("Requested full passband around the channel centre. Feature overlays may refer to a different sample window than the live spectrum; levels are not calibrated dBm.");
        channelInfo.add(channelTitle);
        channelInfo.add(channelOffset);
        channelInfo.add(channelPassband);
        channelInfo.add(channelRate);
        channelInfo.add(channelPower);
        channelInfo.add(channelState);
        ToolTipManager.sharedInstance().registerComponent(spectrum);
        fftChanges = new Timer(180, event -> applyFftChanges());
        fftChanges.setRepeats(false);

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(800, 600));
        setSize(initial.windowWidth(), initial.windowHeight());
        setLocationByPlatform(true);

        JPanel controls = new SettingsPanel();
        controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
        controls.setBorder(new EmptyBorder(4, 4, 4, 4));
        controls.add(decimationGroup());
        controls.add(Box.createVerticalStrut(5));
        controls.add(sdrGroup());
        controls.add(Box.createVerticalStrut(5));
        controls.add(fftGroup());
        controls.add(Box.createVerticalStrut(5));
        controls.add(waterfallGroup());
        controls.add(Box.createVerticalStrut(5));
        controls.add(storageGroup());
        controls.add(Box.createVerticalStrut(5));
        controls.add(discoveryGroup());
        controls.add(Box.createVerticalGlue());
        JScrollPane scroll = new JScrollPane(controls, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        sidebarContainer.add(scroll, BorderLayout.CENTER);
        sidebarContainer.setMinimumSize(new Dimension(290, 0));
        sidebarContainer.setPreferredSize(new Dimension(sidebarWidth, 600));

        JSplitPane plots = new JSplitPane(JSplitPane.VERTICAL_SPLIT, spectrum, waterfall);
        plots.setResizeWeight(0.5);
        plots.setContinuousLayout(true);
        plots.setBorder(BorderFactory.createEmptyBorder());
        spectrum.setMinimumSize(new Dimension(160, 170));
        waterfall.setMinimumSize(new Dimension(160, 150));
        horizontalSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, plots, sidebarContainer);
        horizontalSplit.setDividerLocation(initial.windowWidth() - sidebarWidth);
        horizontalSplit.setResizeWeight(1);
        horizontalSplit.setContinuousLayout(true);
        horizontalSplit.setBorder(BorderFactory.createEmptyBorder());

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 4));
        sidebarToggle.setSelected(!initial.sidebarCollapsed());
        sidebarToggle.setToolTipText("Show or hide source, FFT, waterfall and storage settings.");
        sidebarToggle.addActionListener(event -> updateSidebar());
        toolbar.add(sidebarToggle);
        JLabel information = new JLabel("Spectrum and IQ recorder");
        information.setBorder(new EmptyBorder(0, 7, 0, 0));
        toolbar.add(information);
        toolbar.add(rxBuffer);
        status.setBorder(new EmptyBorder(5, 10, 6, 8));
        getContentPane().setLayout(new BorderLayout());
        add(toolbar, BorderLayout.NORTH);
        add(horizontalSplit, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);

        connection.addActionListener(event -> connectionRequested());
        testMode.setToolTipText("Run PlutoPlus sample-drop tests using this IP address while disconnected.");
        testMode.addActionListener(event -> testRequested());
        advanced.addActionListener(event -> editAdvanced());
        recording.addActionListener(event -> recordingRequested());
        discovery.addActionListener(event -> {
            if (discovery.isSelected()) actions.startDiscovery(); else actions.stopDiscovery();
        });
        discoveryOverlay.addActionListener(event -> updateDiscoveryOverlay());
        discoverySettings.addActionListener(event -> editDiscoverySettings());
        openChannel.addActionListener(event -> requestChannels());
        closeChannel.addActionListener(event -> {
            if (activeChannelId >= 0) actions.closeChannel(activeChannelId);
        });
        resetChannel.addActionListener(event -> {
            if (activeChannelId >= 0) actions.resetChannel(activeChannelId);
        });
        retuneChannel.addActionListener(event -> requestChannelChange());
        assistedDemodulation.addActionListener(event -> requestAssistedDemodulation(false));
        startAssistedLive.addActionListener(event -> requestAssistedDemodulation(true));
        startAutoTrials.addActionListener(event -> actions.startAutomaticDemodulation(activeChannelId));
        stopAutoTrials.addActionListener(event -> actions.stopAutomaticDemodulation());
        exportAutoTrials.addActionListener(event -> requestAutomaticExport());
        exportChannel.addActionListener(event -> {
            if (activeChannelId < 0) { inputError(new IllegalArgumentException("No channel is open")); return; }
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Export channel IQ as CF32");
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            Path file = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            if (!file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".cf32"))
                file = file.resolveSibling(file.getFileName() + ".cf32");
            actions.exportChannel(activeChannelId, file);
        });
        exportFeatures.addActionListener(event -> {
            if (activeChannelId < 0 || displayedFeatures == null) { inputError(new IllegalArgumentException("No RF evidence available")); return; }
            JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle("Export RF evidence as JSON");
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            Path file = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            if (!file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) file = file.resolveSibling(file.getFileName() + ".json");
            actions.exportFeatures(activeChannelId, file);
        });
        browse.addActionListener(event -> chooseFolder());
        sourceSelector.addActionListener(event -> sourceChanged());
        decimation.addActionListener(event -> updateEffectiveRate());
        applySource.addActionListener(event -> {
            try { actions.updateSource(settings()); }
            catch (IllegalArgumentException e) { inputError(e); }
        });
        for (JComponent component : fftControls) {
            if (component instanceof JSpinner spinner) spinner.addChangeListener(event -> scheduleFftChange());
            else if (component instanceof JComboBox<?> combo) combo.addActionListener(event -> scheduleFftChange());
        }
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                closeRequested();
            }
        });
        updateSidebar();
        updateEffectiveRate();
        applyRanges(initial);
        updateEnabled();
        if (initialId != null && !initialId.equals(selection.id()))
            setStatus("Source " + selection.id() + " is unavailable; selected " + initialId);
    }

    InspectorSettings settings() {
        requireEdt();
        collecting = true;
        try {
            commit(minimumDb, "minimum dB");
            commit(maximumDb, "maximum dB");
            commit(fftRate, "FFT rate");
            commit(waterfallRate, "waterfall rate");
            String folder = storageFolder.getText().strip();
            if (folder.isEmpty()) throw new IllegalArgumentException("Choose a storage folder");
            if (sourceProperties != null) sourceProperties.validateValues();
            InspectorSettings v = lastValidSettings;
            InspectorSourceSettings selection = sourceSettings();
            InspectorSettings result = new InspectorSettings(v.ipAddress(), v.frequencyHz(),
                    v.bandwidth(), v.sampleRate(), v.decimation(), v.gain(), v.rxBufferSamples(),
                    number(minimumDb), number(maximumDb), (WindowFunction) window.getSelectedItem(), number(fftRate),
                    selected(fftSize), averaging.getSelectedIndex(), integer(waterfallRate), Path.of(folder),
                    (RecordingFormat) storageFormat.getSelectedItem(), !sidebarToggle.isSelected(),
                    getWidth(), getHeight(), selection.equals(legacySelection) ? null : selection,
                    eu.dariolucia.jsatdecode.dsp.fft.SpectrumAveragingDomain.values()[averagingDomain.getSelectedIndex()], v.scannerSettings());
            lastValidSettings = result;
            return result;
        } finally {
            collecting = false;
        }
    }

    void setConnection(boolean connected, boolean busy) {
        requireEdt();
        this.connected = connected;
        connectionBusy = busy;
        connection.setSelected(connected);
        connection.setText(busy ? connected ? "Disconnecting…" : "Connecting…" : connected ? "Disconnect" : "Connect");
        updateEnabled();
    }

    void setRecording(boolean recording, boolean busy) {
        requireEdt();
        storing = recording;
        recordingBusy = busy;
        this.recording.setSelected(recording);
        this.recording.setText(busy ? recording ? "Stopping storage…" : "Starting storage…" : recording ? "Stop storage" : "Start storage");
        updateEnabled();
    }

    void setTesting(boolean value) {
        requireEdt();
        testing = value;
        if (value) fftChanges.stop();
        updateEnabled();
    }

    void setStatus(String message) {
        requireEdt();
        status.setForeground(UIManager.getColor("Label.foreground"));
        status.setText(message == null || message.isBlank() ? " " : message);
        status.setToolTipText(status.getText());
    }

    void display(SpectrumFrame frame, List<SpectrumFrame> rows) {
        requireEdt();
        if (closing || testing) return;
        if (frame != null) spectrum.apply(frame);
        for (SpectrumFrame row : rows) waterfall.append(row);
    }

    void clearPlots() {
        requireEdt();
        spectrum.apply(null);
        waterfall.clear();
    }

    int spectrumColumns() {
        return columns;
    }

    private JPanel sdrGroup() {
        JPanel panel = group("Source settings");
        panel.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        row(panel, 0, "Source", sourceSelector);
        fullRow(panel, 1, connection);
        fullRow(panel, 2, applySource);
        fullRow(panel, 3, testMode);
        fullRow(panel, 4, advanced);
        fullRow(panel, 5, sourcePropertiesContainer);
        return panel;
    }

    private JPanel decimationGroup() {
        JPanel panel = group("Software decimation");
        row(panel, 0, "Factor", decimation);
        effectiveRate.setBorder(new EmptyBorder(3, 0, 3, 0));
        fullRow(panel, 1, effectiveRate);
        fullRow(panel, 2, new JLabel("Disconnect to change the factor"));
        return panel;
    }

    void setSourceUpdating(boolean value) {
        requireEdt();
        sourceUpdating = value;
        updateEnabled();
    }

    private InspectorSourceSettings sourceSettings() {
        if (selectedSourceId == null) throw new IllegalArgumentException("No sample source is available");
        return new InspectorSourceSettings(selectedSourceId, sourceProperties.values(), selected(decimation));
    }

    private void sourceChanged() {
        if (selectedSourceId != null) sourceDrafts.put(selectedSourceId, sourceSettings());
        SourceDescriptor selected = (SourceDescriptor) sourceSelector.getSelectedItem();
        if (selected == null) return;
        int factor = selected(decimation);
        InspectorSourceSettings draft = sourceDrafts.getOrDefault(selected.id(), new InspectorSourceSettings(selected.id(), Map.of(), factor));
        showSource(selected.id(), new InspectorSourceSettings(selected.id(), draft.properties(), factor));
        updateEffectiveRate();
        updateEnabled();
    }

    private void showSource(String id, InspectorSourceSettings selection) {
        selectedSourceId = id;
        SampleSourceFactory factory = sourceFactories.get(id);
        sourceProperties = new SourceConfigurationPanel(factory.configurationProperties().stream()
                .filter(property -> !property.advanced()).toList(), selection.properties());
        sourceProperties.onChange(this::updateEffectiveRate);
        sourcePropertiesContainer.removeAll();
        sourcePropertiesContainer.add(sourceProperties, BorderLayout.CENTER);
        decimation.setSelectedItem(selection.softwareDecimation());
        testMode.setVisible(id.equals("fmcomms2") && factory instanceof DiagnosticSampleSourceFactory);
        sourcePropertiesContainer.revalidate();
        sourcePropertiesContainer.repaint();
    }

    private void editAdvanced() {
        List<SourcePropertyDescriptor> properties = sourceFactories.get(selectedSourceId).configurationProperties().stream()
                .filter(SourcePropertyDescriptor::advanced).toList();
        SourceConfigurationPanel editor = new SourceConfigurationPanel(properties, sourceProperties.values());
        JScrollPane scroll = new JScrollPane(editor);
        scroll.setPreferredSize(new Dimension(500, 450));
        while (JOptionPane.showConfirmDialog(this, scroll, "Advanced source settings",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                editor.validateValues();
                showSource(selectedSourceId, new InspectorSourceSettings(selectedSourceId, editor.values(), selected(decimation)));
                updateEffectiveRate();
                return;
            } catch (IllegalArgumentException e) {
                JOptionPane.showMessageDialog(this, e.getMessage(), "Invalid source setting", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    void setDiscovery(boolean active, boolean busy, String message) {
        requireEdt();
        scanning = active; scannerBusy = busy;
        discovery.setSelected(active);
        discovery.setText(busy ? "Working..." : active ? "Stop scanner" : "Start scanner");
        discoveryStatus.setText(message);
        discoveryStatus.setToolTipText(message);
        // The candidate table is only meaningful while the scanner is enabled.
        if (discoveryTablePane != null) discoveryTablePane.setVisible(active);
        if (!active && !busy) {
            discoveryModel.setCandidates(List.of());
            discoveryCandidates = List.of();
            updateDiscoveryOverlay();
        }
        updateEnabled();
    }

    void displayDiscovery(SignalScannerFactory.Snapshot snapshot, long dropped) {
        requireEdt();
        if (!scanning || snapshot == null) return;
        var selectedIds = new java.util.HashSet<Long>();
        for (int row : discoveryTable.getSelectedRows())
            selectedIds.add(discoveryModel.idAt(discoveryTable.convertRowIndexToModel(row)));
        discoveryModel.setCandidates(snapshot.candidates());
        discoveryCandidates = snapshot.candidates();
        updateDiscoveryOverlay();
        for (long id : selectedIds) {
            int row = discoveryModel.rowForId(id);
            if (row >= 0) {
                int view = discoveryTable.convertRowIndexToView(row);
                if (view >= 0) discoveryTable.addRowSelectionInterval(view, view);
            }
        }
        String message = "Relative Hz | drops: " + dropped + " | invalid bins: " + snapshot.unreliableBins();
        if (snapshot.gap()) message += " | gap";
        if (snapshot.truncatedRegions() > 0) message += " | omitted: " + snapshot.truncatedRegions();
        if (snapshot.coarseReferenceUnreliable()) message += " | coarse reference unavailable";
        if (snapshot.inputLevel() != null) message += " | high input: " + snapshot.inputLevel().samplesAtOrAbove()
                + "/" + snapshot.inputLevel().samplesExamined();
        discoveryStatus.setText(message);
        discoveryStatus.setToolTipText(message + (snapshot.inputLevel() == null ? ""
                : " | |I| or |Q| >= " + snapshot.inputLevel().threshold() + "; possible clipping only if this is the source full scale"));
    }

    private void updateDiscoveryOverlay() {
        if (!discoveryOverlay.isSelected()) { spectrum.regions(List.of()); return; }
        spectrum.regions(discoveryCandidates.stream().filter(candidate -> !candidate.status().equals("LOST"))
                .map(candidate -> new SpectrumPanel.Region(candidate.lowerOffsetHz(), candidate.upperOffsetHz(),
                        candidate.centerOffsetHz(), "#" + candidate.id(), candidate.edge()
                        || candidate.status().equals("STALE") || candidate.method().equals("GLOBAL_COARSE")
                        || !candidate.suspectMasks().isEmpty()))
                .toList());
    }

    void setChannelBusy(boolean busy, String message) {
        requireEdt();
        channelBusy = busy;
        channelState.setText(message);
        channelState.setToolTipText(message);
        updateEnabled();
    }

    void displayChannels(List<SignalScannerFactory.ChannelStatus> channels) {
        requireEdt();
        var previous = activeChannel;
        // The UI manages a single channel; extra entries are not selectable.
        channelActive = !channels.isEmpty();
        activeChannel = channelActive ? channels.getFirst() : null;
        activeChannelId = activeChannel == null ? -1 : activeChannel.id();
        if (previous != null && (activeChannel == null || previous.id() != activeChannel.id()
                || previous.generation() != activeChannel.generation())) { displayFeatures(null); displayAutomaticObservation(-1,null); }
        if (activeChannel == null) {
            channelTitle.setText("No channels");
            channelOffset.setText(" ");
            channelPassband.setText(" ");
            channelRate.setText(" ");
            channelPower.setText(" ");
            channelState.setText(" ");
            channelSpectrum.apply(null);
            displayFeatures(null);
        } else {
            var c = activeChannel;
            channelTitle.setText("Channel #" + c.id()
                    + (c.candidateId() == 0 ? " (manual)" : " (candidate " + c.candidateId() + ")"));
            channelOffset.setText("Offset: " + c.request().offsetHz() + " Hz from input centre");
            channelPassband.setText("Passband: " + c.request().bandwidthHz() + " Hz");
            channelSpectrum.setFrequencySpan(c.request().bandwidthHz());
            channelRate.setText("Channel rate: " + c.sampleRate() + " sps");
            channelPower.setText("Relative power: " + c.latestMeanPower());
            channelState.setText("Generation " + c.generation() + " | occupied " + c.occupiedWindows()
                    + "/" + c.observedWindows() + " sampled windows");
            channelTitle.setToolTipText("Relative power is uncalibrated. Sampled occupancy is the fraction of reliable "
                    + "scanner windows with a detection overlapping the channel; it is not continuous-time duty cycle.");
        }
        updateEnabled();
    }

    long selectedChannelId() {
        requireEdt();
        return activeChannelId;
    }

    void displayChannelSpectrum(SignalScannerFactory.ChannelSpectrum observation) {
        requireEdt();
        channelSpectrum.apply(observation != null && observation.channelId() == selectedChannelId()
                ? ChannelSpectrumView.frame(observation) : null);
    }

    void setRateSearch(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch value) {
        requireEdt();
        value = Objects.requireNonNull(value);
        if (!requestedRateSearch.equals(value)) displayFeatures(null);
        requestedRateSearch = value;
    }

    void setProviderBudget(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget value) {
        requireEdt();value=Objects.requireNonNull(value);
        if(!requestedProviderBudget.equals(value))displayFeatures(null);
        requestedProviderBudget=value;
    }

    void displayAutomaticObservation(long channelId, eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation observation) {
        displayAutomaticObservation(channelId,observation,false,Map.of());
    }
    void displayAutomaticObservation(long channelId, eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation observation,
                                     boolean assisted,Map<String,Double> parameters) {
        requireEdt();parameters=Map.copyOf(parameters);
        if(observation!=null && (activeChannel==null || activeChannelId!=channelId || activeChannel.generation()!=observation.output().generation())) observation=null;
        if(autoObservation==observation && autoObservationChannel==channelId && autoObservationAssisted==assisted && autoObservationParameters.equals(parameters))return;
        autoObservation=observation;autoObservationChannel=channelId;autoObservationAssisted=assisted;autoObservationParameters=parameters;
        autoConstellation.apply(observation==null?null:observation.output());
        if(observation==null)autoPlotTitle.setText("No live symbol block");
        else {
            var output=observation.output();
            String range=output.symbols().isEmpty()?"":(" | source samples "+output.symbols().getFirst().inputSampleIndex()+"–"+output.symbols().getLast().inputSampleIndex());
            autoPlotTitle.setText((assisted?"Assisted trial ":"Automatic trial ")+observation.trialId()+" — "+output.family()+" — "+output.providerId()+" — "+output.symbols().size()+" tentative symbols"+range);
        }
        updateEnabled();
    }
    private void requestAutomaticExport() {
        if(autoObservation==null || activeChannelId!=autoObservationChannel)return;
        var chooser=new JFileChooser();chooser.setDialogTitle("Export latest tentative live symbol block as JSON");
        if(chooser.showSaveDialog(this)==JFileChooser.APPROVE_OPTION){
            Path file=chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            if(!file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json"))file=file.resolveSibling(file.getFileName()+".json");
            actions.exportLiveDemodulation(autoObservationChannel,autoObservation,autoObservationAssisted,autoObservationParameters,file);
        }
    }
    void displayAutomaticTrials(String text) { requireEdt(); autoTrialsStatus.setText("<html>"+text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>")+"</html>"); }

    void displayFeatures(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot value) {
        requireEdt();
        if (value != null && (activeChannel == null || value.channelId() != activeChannel.id()
                || value.generation() != activeChannel.generation()
                || !value.rateSearch().equals(requestedRateSearch) || !value.providerBudget().equals(requestedProviderBudget))) value = null;
        if (value == displayedFeatures && (value != null || channelFeatures.getText().equals("Waiting for channel evidence"))) return;
        displayedFeatures = value;
        channelSpectrum.regions(ChannelEvidenceRegions.of(value));
        frequencyDeviation.apply(value);
        rateEvidence.apply(value);
        rateCorrelation.apply(value);
        transitionRateEvidence.apply(value);
        transitionRateCorrelation.apply(value);
        conjugateCyclicEvidence.apply(value);
        if (value == null) { rateHypothesisSummary.update(null); channelFeatures.setText("Waiting for channel evidence"); updateEnabled(); return; }
        var text = new StringBuilder();
        text.append(ModulationHypothesisSummary.format(value)).append('\n');
        text.append(WideSidebandSummary.format(value)).append('\n');
        text.append(NoiseValiditySummary.format(value)).append('\n');
        text.append(ActivitySummary.format(value)).append('\n');
        text.append(rateHypothesisSummary.update(value)).append('\n');
        text.append("Sample ").append(value.firstInputIndex()).append(" | ").append(value.sampleRate()).append(" sps\n");
        text.append("Rate search: ").append(value.rateSearch().minimumHz()).append("–")
                .append(value.rateSearch().maximumHz() == 0 ? "auto" : Double.toString(value.rateSearch().maximumHz())).append(" Hz\n");
        text.append("Provider deadline: ").append(value.providerBudget().milliseconds()).append(" ms\n");
        for (var result : value.results()) {
            text.append('\n').append(result.providerId()).append(" — ").append(result.status()).append('\n');
            if (!result.explanation().isBlank()) text.append(result.explanation()).append('\n');
            for (var measurement : result.measurements()) {
                if (measurement.id().startsWith("frequency_deviation.bin.") || measurement.id().contains("_spectrum.plot.bin.") || measurement.id().contains("_autocorrelation.plot.bin.")) continue;
                text.append(measurement.id()).append(": ").append(String.format(java.util.Locale.ROOT, "%.5g", measurement.value()))
                        .append(' ').append(measurement.unit());
                if (measurement.uncertainty() != null) text.append(" (resolution ±").append(String.format(java.util.Locale.ROOT, "%.3g", measurement.uncertainty())).append(')');
                text.append(" — ").append(measurement.method()).append('\n');
            }
            for (var hypothesis : result.hypotheses()) text.append(hypothesis.status()).append(": ").append(hypothesis.family())
                    .append(" — ").append(hypothesis.explanation()).append('\n');
        }
        channelFeatures.setText(text.toString());
        channelFeatures.setCaretPosition(0);
        updateEnabled();
    }

    void setAnalysisDrops(long dropped) {
        setAnalysisDrops(new SignalScannerFactory.DropCounts(dropped, 0, 0, 0));
    }

    void setAnalysisDrops(SignalScannerFactory.DropCounts dropped) {
        setAnalysisDrops(dropped, null);
    }

    void setAnalysisDrops(SignalScannerFactory.DropCounts dropped, SignalScannerFactory.Load load) {
        requireEdt();
        channelDrops.setText("Analysis drops: " + dropped.total());
        String details = "Busy: " + dropped.busy() + " | Queue: " + dropped.queue()
                + " | Budget or block size: " + dropped.budgetOrSize();
        if (load != null) details += " | Accepted/processed: " + load.acceptedBlocks() + "/" + load.processedBlocks()
                + " | Queued: " + load.queuedBlocks() + " | Buffered/capacity bytes: " + load.bufferedBytes() + "/" + load.capacityBytes();
        channelDrops.setToolTipText(details);
    }

    /** Single dialog with one editable row per selected candidate (or one blank
     * manual row); the selected row defines the one channel to open. */
    private void requestChannels() {
        var model = new javax.swing.table.DefaultTableModel(new Object[]{"Offset from centre (Hz)", "Bandwidth (Hz)"}, 0) {
            @Override public boolean isCellEditable(int row, int column) { return true; }
        };
        List<Long> candidateIds = new ArrayList<>();
        for (int row : discoveryTable.getSelectedRows()) {
            int modelRow = discoveryTable.convertRowIndexToModel(row);
            candidateIds.add(discoveryModel.idAt(modelRow));
            model.addRow(new Object[]{Double.toString(discoveryModel.offsetAt(modelRow)), "10000"});
        }
        if (candidateIds.isEmpty()) {
            candidateIds.add(0L);
            model.addRow(new Object[]{"0", "10000"});
        }
        JTable table = new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowSelectionInterval(0, 0);
        table.setToolTipText("Full usable channel passband in Hz; include meaningful sidebands. "
                + "Only the selected row is opened: the UI manages a single channel.");
        JPanel editor = new JPanel(new BorderLayout(6, 6));
        editor.add(new JLabel("Select the row to open and edit its offset and passband:"), BorderLayout.NORTH);
        editor.add(new JScrollPane(table), BorderLayout.CENTER);
        JTextField rateMin = new JTextField(Double.toString(requestedRateSearch.minimumHz()), 9);
        JTextField rateMax = new JTextField(Double.toString(requestedRateSearch.maximumHz()), 9);
        JTextField budget = new JTextField(Long.toString(requestedProviderBudget.milliseconds()),9);
        budget.setName("provider-budget-ms");
        budget.setToolTipText("Per-provider deadline; a timed-out provider is disabled until the analysis session restarts.");
        rateMin.setName("rate-min-hz"); rateMax.setName("rate-max-hz");
        JPanel rateFields = new JPanel(new GridLayout(0, 2, 6, 6));
        rateFields.add(new JLabel("Minimum rate (Hz, 0 = auto)")); rateFields.add(rateMin);
        rateFields.add(new JLabel("Maximum rate (Hz, 0 = auto)")); rateFields.add(rateMax);
        rateFields.add(new JLabel("Provider deadline (ms, 50–5000)")); rateFields.add(budget);
        editor.add(rateFields, BorderLayout.SOUTH);
        table.setPreferredScrollableViewportSize(new Dimension(260, Math.max(40, 22 * model.getRowCount())));
        if (JOptionPane.showConfirmDialog(this, editor, "Open channel", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
            inputError(new IllegalArgumentException("Finish editing the channel parameters"));
            return;
        }
        int row = table.getSelectedRow();
        if (row < 0) row = 0;
        try {
            double offset = Double.parseDouble(model.getValueAt(row, 0).toString().trim());
            double bandwidth = Double.parseDouble(model.getValueAt(row, 1).toString().trim());
            if (!Double.isFinite(offset) || !Double.isFinite(bandwidth) || bandwidth <= 0)
                throw new IllegalArgumentException("Enter a finite offset and a positive passband");
            var search = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch(
                    Double.parseDouble(rateMin.getText().trim()), Double.parseDouble(rateMax.getText().trim()));
            var providerBudget = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget(Long.parseLong(budget.getText().trim()));
            long candidateId = candidateIds.get(row);
            // UI-opened channels use an indefinite hold and suspend the scanner (§5.0 decision 7).
            if (candidateId == 0) actions.openChannels(List.of(offset), bandwidth, search, providerBudget);
            else actions.openCandidateChannels(List.of(candidateId), List.of(offset), bandwidth, 0, search, providerBudget);
        } catch (IllegalArgumentException e) { inputError(e); }
    }

    /** Single dialog to modify the open channel's offset and bandwidth. */
    private void requestChannelChange() {
        if (activeChannelId < 0 || activeChannel == null) { inputError(new IllegalArgumentException("No channel is open")); return; }
        JTextField offset = new JTextField(Double.toString(activeChannel.request().offsetHz()), 12);
        JTextField bandwidth = new JTextField(Double.toString(activeChannel.request().bandwidthHz()), 12);
        JPanel editor = new JPanel(new GridLayout(0, 2, 6, 6));
        editor.add(new JLabel("Offset from input centre (Hz)")); editor.add(offset);
        editor.add(new JLabel("Full usable passband (Hz)")); editor.add(bandwidth);
        JTextField rateMin = new JTextField(Double.toString(requestedRateSearch.minimumHz()), 12);
        JTextField rateMax = new JTextField(Double.toString(requestedRateSearch.maximumHz()), 12);
        JTextField budget = new JTextField(Long.toString(requestedProviderBudget.milliseconds()),12);
        budget.setName("provider-budget-ms");
        budget.setToolTipText("Per-provider deadline; a timed-out provider is disabled until the analysis session restarts.");
        rateMin.setName("rate-min-hz"); rateMax.setName("rate-max-hz");
        editor.add(new JLabel("Minimum rate (Hz, 0 = auto)")); editor.add(rateMin);
        editor.add(new JLabel("Maximum rate (Hz, 0 = auto)")); editor.add(rateMax);
        editor.add(new JLabel("Provider deadline (ms, 50–5000)")); editor.add(budget);
        if (JOptionPane.showConfirmDialog(this, editor, "Change channel", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try {
            double newOffset = Double.parseDouble(offset.getText().trim());
            double newBandwidth = Double.parseDouble(bandwidth.getText().trim());
            if (!Double.isFinite(newOffset) || !Double.isFinite(newBandwidth) || newBandwidth <= 0)
                throw new IllegalArgumentException("Enter a finite offset and a positive passband");
            var search = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch(
                    Double.parseDouble(rateMin.getText().trim()), Double.parseDouble(rateMax.getText().trim()));
            var providerBudget = new eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget(Long.parseLong(budget.getText().trim()));
            actions.reconfigureChannel(activeChannelId, newOffset, newBandwidth, search, providerBudget);
        } catch (IllegalArgumentException e) { inputError(e); }
    }

    private JPanel discoveryGroup() {
        JPanel panel = group("Signal discovery");
        discovery.setToolTipText("Start or stop the optional scanner; recording is independent. "
                + "Opening a channel pauses the scanner until the last open channel is stopped.");
        discoveryTable.setAutoCreateRowSorter(true);
        discoveryTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        discoveryTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        discoveryTable.setToolTipText("Threshold width is not a calibrated occupied bandwidth; offset is relative to input centre. "
                + "Overlap flags indicate intersecting detected regions, not a confirmed signal relationship. "
                + "Observed fraction counts sampled FFT windows, not continuous-time duty cycle. "
                + "Local-median ratios are relative detector measurements, not calibrated SNR. "
                + "Possible symmetry and parent links are geometric only; they do not establish related transmitters.");
        discoveryTablePane = new JScrollPane(discoveryTable);
        discoveryTablePane.setPreferredSize(new Dimension(275, 130));
        JScrollPane table = discoveryTablePane;
        JPanel sensitivityRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JLabel sensitivityLabel = new JLabel("Sensitivity (dB above noise)");
        sensitivityLabel.setLabelFor(sensitivity);
        sensitivityRow.add(sensitivityLabel);
        sensitivityRow.add(sensitivity);
        fullRow(panel, 0, discovery);
        fullRow(panel, 1, discoveryStatus);
        fullRow(panel, 2, sensitivityRow);
        fullRow(panel, 3, discoveryOverlay);
        fullRow(panel, 4, table);
        fullRow(panel, 5, openChannel);
        fullRow(panel, 6, closeChannel);
        fullRow(panel, 7, resetChannel);
        fullRow(panel, 8, channelInfo);
        fullRow(panel, 9, exportChannel);
        fullRow(panel, 10, channelDrops);
        fullRow(panel, 11, new JScrollPane(channelSpectrum));
        fullRow(panel, 12, discoverySettings);
        gaussianNoiseAssumed.setToolTipText("Opt in only for locally flat Gaussian noise with uncontaminated references. "
                + "The estimate covers threshold bins only and can be biased by detection and correlated bins.");
        gaussianNoiseAssumed.addActionListener(event -> discoveryModel.setGaussianNoiseAssumed(gaussianNoiseAssumed.isSelected()));
        fullRow(panel, 13, gaussianNoiseAssumed);
        fullRow(panel, 14, retuneChannel);
        fullRow(panel, 15, new JLabel("RF evidence (experimental)"));
        fullRow(panel, 16, new JScrollPane(channelFeatures));
        fullRow(panel, 17, new JScrollPane(frequencyDeviation));
        fullRow(panel, 18, new JScrollPane(rateEvidence));
        fullRow(panel, 19, new JScrollPane(rateCorrelation));
        fullRow(panel, 20, new JScrollPane(transitionRateEvidence));
        fullRow(panel, 21, new JScrollPane(transitionRateCorrelation));
        fullRow(panel, 22, new JScrollPane(conjugateCyclicEvidence));
        fullRow(panel, 23, exportFeatures);
        fullRow(panel, 24, assistedDemodulation);
        fullRow(panel, 25, startAutoTrials);
        fullRow(panel, 26, startAssistedLive);
        fullRow(panel, 27, stopAutoTrials);
        fullRow(panel, 28, autoTrialsStatus);
        fullRow(panel, 29, autoPlotTitle);
        fullRow(panel, 30, autoConstellation);
        fullRow(panel, 31, exportAutoTrials);
        return panel;
    }

    private void applySensitivity() {
        try {
            commit(sensitivity, "scanner sensitivity");
            var base = lastValidSettings.scannerSettings() == null
                    ? SignalScannerFactory.ScannerSettings.defaults(settings().effectiveSampleRate())
                    : lastValidSettings.scannerSettings();
            var updated = new SignalScannerFactory.ScannerSettings(base.fftSize(), base.hopSamples(), number(sensitivity),
                    base.minBins(), base.persistence(), base.maxMisses(), base.maxCandidates(), base.masks(),
                    base.inputLevelThreshold());
            lastValidSettings = lastValidSettings.withScannerSettings(updated);
            actions.changeDiscoverySettings(updated);
        } catch (IllegalArgumentException e) { inputError(e); }
    }

    private void editDiscoverySettings() {
        try {
            var configured = lastValidSettings.scannerSettings();
            var initial = configured == null ? SignalScannerFactory.ScannerSettings.defaults(settings().effectiveSampleRate()) : configured;
            JComboBox<Integer> size = new JComboBox<>(new Integer[]{4096, 8192, 16384, 32768, 65536, 131072});
            size.setSelectedItem(initial.fftSize());
            JSpinner hop = integerSpinner(initial.hopSamples(), 4096, 100_000_000, 4096);
            JSpinner threshold = decimalSpinner(initial.thresholdDb(), 0.1, 100, 1, "0.0");
            JSpinner minBins = integerSpinner(initial.minBins(), 1, 1024, 1);
            JSpinner persistence = integerSpinner(initial.persistence(), 1, 100, 1);
            JSpinner misses = integerSpinner(initial.maxMisses(), 0, 100, 1);
            JSpinner candidates = integerSpinner(initial.maxCandidates(), 1, 256, 1);
            JTextArea masks = new JTextArea(ScannerMaskText.format(initial.masks()), 3, 24);
            masks.setToolTipText("One lower Hz, upper Hz, label per line; offsets are relative to the input centre.");
            JCheckBox levelEnabled = new JCheckBox("Enabled", initial.inputLevelThreshold() != null);
            JSpinner inputLevel = decimalSpinner(initial.inputLevelThreshold() == null ? 1 : initial.inputLevelThreshold(),
                    1e-9, 1e9, 0.1, "0.#########");
            JPanel editor = new JPanel(new GridLayout(0, 2, 6, 6));
            scannerField(editor, "FFT samples", size);
            scannerField(editor, "Hop (input samples)", hop);
            scannerField(editor, "Threshold above local median (dB)", threshold);
            scannerField(editor, "Minimum width (bins)", minBins);
            scannerField(editor, "Persistence (windows)", persistence);
            scannerField(editor, "Missed windows before loss", misses);
            scannerField(editor, "Maximum candidates", candidates);
            JLabel maskLabel = new JLabel("Suspect masks (lower Hz, upper Hz, label)");
            maskLabel.setLabelFor(masks);
            editor.add(maskLabel); editor.add(new JScrollPane(masks));
            scannerField(editor, "Flag high input values", levelEnabled);
            scannerField(editor, "Input component threshold", inputLevel);
            Object[] choices = {"Apply", "Use automatic", "Cancel"};
            int choice = JOptionPane.showOptionDialog(this, editor, "Scanner settings",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
            if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) return;
            SignalScannerFactory.ScannerSettings updated = null;
            if (choice == 0) {
                commit(hop, "scanner hop"); commit(threshold, "scanner threshold"); commit(minBins, "scanner minimum width");
                commit(persistence, "scanner persistence"); commit(misses, "scanner misses"); commit(candidates, "scanner candidates");
                if (levelEnabled.isSelected()) commit(inputLevel, "input level threshold");
                updated = new SignalScannerFactory.ScannerSettings(selected(size), integer(hop), number(threshold),
                        integer(minBins), integer(persistence), integer(misses), integer(candidates), ScannerMaskText.parse(masks.getText()),
                        levelEnabled.isSelected() ? number(inputLevel) : null);
            }
            lastValidSettings = lastValidSettings.withScannerSettings(updated);
            actions.changeDiscoverySettings(updated);
        } catch (IllegalArgumentException e) { inputError(e); }
    }

    private record TrialChoice(String provider, eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Family family,
                               eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory factory) {
        @Override public String toString(){return family+" — "+provider;}
    }
    private void requestAssistedDemodulation(boolean live) {
        if(activeChannel==null)return;
        try {
            var choices=new java.util.ArrayList<TrialChoice>();var ids=new java.util.HashSet<String>();
            for(var factory:java.util.ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.class)) {
                var d=factory.descriptor();
                if(d.spiVersion()!=eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.SPI_VERSION || !ids.add(d.id()))continue;
                for(var family:d.families())if(choices.size()<64)choices.add(new TrialChoice(d.id(),family,factory));
            }
            if(choices.isEmpty())throw new IllegalStateException("No compatible demodulator service is available");
            var family=new JComboBox<>(choices.toArray(TrialChoice[]::new));
            double sampleRate=activeChannel.sampleRate();
            var rate=new JTextField(Double.toString(sampleRate/16));var frequency=new JTextField("0");var phase=new JTextField("0");
            var timing=new JTextField("8");var amplitude=new JTextField("1");var threshold=new JTextField("0.5");
            var editor=new JPanel(new GridLayout(0,2,4,4));
            scannerField(editor,"Provider and family",family);scannerField(editor,"Symbol rate (symbols/s)",rate);
            scannerField(editor,"Carrier offset (Hz)",frequency);scannerField(editor,"Initial phase (radians)",phase);
            scannerField(editor,"Symbol timing offset (samples)",timing);scannerField(editor,"Amplitude scale (16-QAM step)",amplitude);
            scannerField(editor,"OOK threshold (normalised)",threshold);
            int selected=JOptionPane.showConfirmDialog(this,editor,(live?"Assisted live trial — input ":"Assisted snapshot trial — input ")+sampleRate+" samples/s",JOptionPane.OK_CANCEL_OPTION);
            if(selected!=JOptionPane.OK_OPTION)return;
            var choice=(TrialChoice)family.getSelectedItem();
            var cfg=new eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration(choice.family(),sampleRate,
                    Double.parseDouble(rate.getText().trim()),Double.parseDouble(frequency.getText().trim()),Double.parseDouble(phase.getText().trim()),
                    Double.parseDouble(timing.getText().trim()),Double.parseDouble(amplitude.getText().trim()),Double.parseDouble(threshold.getText().trim()));
            var descriptors=List.copyOf(choice.factory().parameters(choice.family()));
            if(descriptors.size()>16)throw new IllegalArgumentException("Provider supplied too many additional parameters");
            var parameters=new LinkedHashMap<String,Double>();
            if(!descriptors.isEmpty()) {
                var extra=new JPanel(new GridLayout(0,2,4,4));
                var inputs=new LinkedHashMap<eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Parameter,JTextField>();
                var names=new java.util.HashSet<String>();
                for(var descriptor:descriptors){
                    if(!names.add(descriptor.id()))throw new IllegalArgumentException("Duplicate provider parameter: "+descriptor.id());
                    var input=new JTextField(Double.toString(descriptor.defaultValue()));inputs.put(descriptor,input);
                    scannerField(extra,descriptor.label()+" ("+descriptor.unit()+")",input);
                }
                if(JOptionPane.showConfirmDialog(this,extra,"Provider-specific trial parameters",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                for(var entry:inputs.entrySet()){
                    double value=Double.parseDouble(entry.getValue().getText().trim());var descriptor=entry.getKey();
                    if(!Double.isFinite(value)||value<descriptor.minimum()||value>descriptor.maximum())throw new IllegalArgumentException("Invalid "+descriptor.label());
                    parameters.put(descriptor.id(),value);
                }
            }
            if(live)actions.startAssistedLiveDemodulation(activeChannelId,choice.provider(),cfg,Map.copyOf(parameters));
            else actions.runDemodulation(activeChannelId,choice.provider(),cfg,Map.copyOf(parameters));
        } catch(java.util.ServiceConfigurationError | RuntimeException e) { inputError(new IllegalArgumentException(e.getMessage(),e)); }
    }
    void displayDemodulation(long channelId,eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration cfg,
                             eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output output) { displayDemodulation(channelId,cfg,output,Map.of()); }
    void displayDemodulation(long channelId,eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration cfg,
                             eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output output,Map<String,Double> parameters) {
        requireEdt();if(activeChannel==null || activeChannelId!=channelId || activeChannel.generation()!=output.generation())return;
        var text=new StringBuilder("Assisted snapshot trial; no timing or carrier lock is established.\n")
                .append(output.explanation()).append("\nFamily: ").append(cfg.family()).append(" | symbol rate: ").append(cfg.symbolRate())
                .append(" symbols/s | symbols: ").append(output.symbols().size()).append("\nPositive uncalibrated soft metric favours bit 0; see provider mapping.\n");
        if(!output.symbols().isEmpty())text.append("First source emission index: ").append(output.symbols().getFirst().inputSampleIndex())
                .append("; channel filter delay: ").append(output.filterDelayInputSamples()).append(" input samples; decimation: ")
                .append(output.inputSamplesPerChannelSample()).append(".\n");
        if(!parameters.isEmpty())text.append("Provider parameters: ").append(parameters).append('\n');
        text.append("\nCandidate hard bits (derived from soft signs):\n");
        for(var symbol:output.symbols())for(double soft:symbol.softMetrics())text.append(soft>=0?'0':'1');
        var area=new JTextArea(text.toString(),18,70);area.setEditable(false);area.setLineWrap(true);area.setWrapStyleWord(true);area.setCaretPosition(0);
        var resultPanel=new JPanel(new BorderLayout());resultPanel.add(new TrialConstellationPanel(output),BorderLayout.NORTH);resultPanel.add(new JScrollPane(area),BorderLayout.CENTER);
        int selected=JOptionPane.showOptionDialog(this,resultPanel,"Assisted demodulation — "+output.status(),JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE,null,new Object[]{"Close","Export symbols and soft bits..."},"Close");
        if(selected==1) {
            var chooser=new JFileChooser();chooser.setDialogTitle("Export tentative demodulation as JSON");
            if(chooser.showSaveDialog(this)==JFileChooser.APPROVE_OPTION) {
                Path file=chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
                if(!file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json"))file=file.resolveSibling(file.getFileName()+".json");
                actions.exportDemodulation(channelId,cfg,output,file,parameters);
            }
        }
    }

    private static void scannerField(JPanel panel, String text, JComponent field) {
        JLabel label = new JLabel(text);
        label.setLabelFor(field);
        panel.add(label); panel.add(field);
    }

    void setRxBufferState(eu.dariolucia.jsatdecode.ui.swing.RxBufferIndicator.State state) {
        rxBuffer.setState(state);
    }

    private JPanel fftGroup() {
        JPanel panel = group("FFT settings");
        row(panel, 0, "Min dB", minimumDb);
        row(panel, 1, "Max dB", maximumDb);
        row(panel, 2, "Type", window);
        row(panel, 3, "Rate (Hz)", fftRate);
        row(panel, 4, "Samples", fftSize);
        row(panel, 5, "Averaging", averaging);
        row(panel, 6, "FFT averaging domain", averagingDomain);
        fftControls.addAll(List.of(minimumDb, maximumDb, window, fftRate, fftSize, averaging, averagingDomain));
        return panel;
    }

    private JPanel waterfallGroup() {
        JPanel panel = group("Waterfall settings");
        row(panel, 0, "Lines per second", waterfallRate);
        fftControls.add(waterfallRate);
        return panel;
    }

    private JPanel storageGroup() {
        JPanel panel = group("Storage settings");
        JLabel label = new JLabel("Storage folder");
        label.setLabelFor(storageFolder);
        fullRow(panel, 0, label);
        fullRow(panel, 1, storageFolder);
        fullRow(panel, 2, browse);
        row(panel, 3, "Format", storageFormat);
        fullRow(panel, 4, recording);
        return panel;
    }

    private void connectionRequested() {
        boolean requested = connection.isSelected();
        try {
            if (requested) {
                InspectorSettings value = settings();
                setConnection(false, true);
                actions.connect(value);
            } else {
                setConnection(true, true);
                actions.disconnect();
            }
        } catch (IllegalArgumentException e) {
            setConnection(connected, false);
            inputError(e);
        }
    }

    private void testRequested() {
        try {
            actions.testMode(settings());
        } catch (IllegalArgumentException e) {
            inputError(e);
        }
    }

    private void recordingRequested() {
        boolean requested = recording.isSelected();
        try {
            if (requested) {
                InspectorSettings value = settings();
                setRecording(false, true);
                actions.startRecording(value);
            } else {
                setRecording(true, true);
                actions.stopRecording();
            }
        } catch (IllegalArgumentException e) {
            setRecording(storing, false);
            inputError(e);
        }
    }

    private void closeRequested() {
        if (closing) return;
        InspectorSettings saved;
        try {
            saved = settings();
        } catch (IllegalArgumentException e) {
            // An unfinished edit must not trap the user in the application.
            InspectorSettings v = lastValidSettings;
            saved = new InspectorSettings(v.ipAddress(), v.frequencyHz(), v.bandwidth(), v.sampleRate(),
                    v.decimation(), v.gain(), v.rxBufferSamples(), v.minDb(), v.maxDb(), v.window(), v.fftRate(),
                    v.fftSize(), v.averaging(), v.waterfallRate(), v.storageFolder(), v.storageFormat(),
                    !sidebarToggle.isSelected(), getWidth(), getHeight(), v.source(), v.averagingDomain(), v.scannerSettings());
        }
        closing = true;
        fftChanges.stop();
        updateEnabled();
        setStatus("Closing…");
        actions.close(saved);
    }

    private void scheduleFftChange() {
        if (!collecting && !closing && !testing) fftChanges.restart();
    }

    private void applyFftChanges() {
        try {
            InspectorSettings value = settings();
            applyRanges(value);
            actions.changeFft(value);
        } catch (IllegalArgumentException e) {
            inputError(e);
        }
    }

    private void applyRanges(InspectorSettings value) {
        spectrum.range(false, value.minDb(), value.maxDb());
        waterfall.range(value.minDb(), value.maxDb());
    }

    private void chooseFolder() {
        Path folder = lastValidSettings.storageFolder();
        try {
            if (!storageFolder.getText().isBlank()) folder = Path.of(storageFolder.getText());
        } catch (IllegalArgumentException ignored) {
            // The chooser can replace a malformed manually entered path.
        }
        JFileChooser chooser = new JFileChooser(folder.toFile());
        chooser.setDialogTitle("Select recording folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
            storageFolder.setText(chooser.getSelectedFile().toPath().toAbsolutePath().normalize().toString());
    }

    private void updateEnabled() {
        boolean hardwareEnabled = !connected && !connectionBusy && !closing && !testing;
        sourceSelector.setEnabled(hardwareEnabled);
        decimation.setEnabled(hardwareEnabled);
        if (sourceProperties != null) sourceProperties.updateEnabled(connected, connectionBusy || sourceUpdating || closing || testing);
        for (JComponent component : fftControls) component.setEnabled(!closing && !testing);
        connection.setEnabled(selectedSourceId != null && !connectionBusy && !closing && !testing);
        testMode.setEnabled(testMode.isVisible() && hardwareEnabled && !recordingBusy && !storing);
        advanced.setEnabled(hardwareEnabled && !sourceUpdating && selectedSourceId != null
                && sourceFactories.get(selectedSourceId).configurationProperties().stream().anyMatch(SourcePropertyDescriptor::advanced));
        boolean live = selectedSourceId != null && sourceFactories.get(selectedSourceId).configurationProperties().stream()
                .anyMatch(SourcePropertyDescriptor::runtimeUpdatable);
        applySource.setEnabled(live && connected && !connectionBusy && !sourceUpdating && !closing && !testing);
        recording.setEnabled(connected && !connectionBusy && !recordingBusy && !closing && !testing);
        // The scanner stays suspended while a channel is active (§5.0 decision 7).
        discovery.setEnabled(connected && !connectionBusy && !sourceUpdating && !scannerBusy && !closing && !testing && !channelActive);
        boolean scannerConfigurable = !scanning && !scannerBusy && !channelBusy && !channelActive
                && !connectionBusy && !sourceUpdating && !closing && !testing;
        discoverySettings.setEnabled(scannerConfigurable);
        sensitivity.setEnabled(scannerConfigurable);
        openChannel.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing
                && (scanning || channelActive));
        closeChannel.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive);
        resetChannel.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive);
        exportChannel.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive);
        startAssistedLive.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive);
        startAutoTrials.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive);
        stopAutoTrials.setEnabled(connected && !closing);
        exportAutoTrials.setEnabled(connected && !closing && !channelBusy && activeChannel!=null && autoObservation!=null
                && activeChannelId==autoObservationChannel && autoObservation.output().generation()==activeChannel.generation());
        assistedDemodulation.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive);
        exportFeatures.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive && displayedFeatures != null);
        retuneChannel.setEnabled(connected && !connectionBusy && !sourceUpdating && !channelBusy && !closing && !testing && channelActive);
        boolean folderEnabled = !storing && !recordingBusy && !closing && !testing;
        storageFolder.setEnabled(folderEnabled);
        storageFormat.setEnabled(folderEnabled);
        browse.setEnabled(folderEnabled);
        sidebarToggle.setEnabled(!closing && !testing);
    }

    private void updateEffectiveRate() {
        if (selectedSourceId == null) { effectiveRate.setText("No sample sources available"); return; }
        try {
            Map<String, String> values = sourceProperties.values();
            String rateValue = values.get("sample_rate");
            if (rateValue == null) rateValue = sourceFactories.get(selectedSourceId).configurationProperties().stream()
                    .filter(p -> p.name().equals("sample_rate")).map(p -> p.defaultValue() == null ? "" : p.defaultValue()).findFirst().orElse("");
            if (rateValue.isBlank()) { effectiveRate.setText("Sample rate: from source"); return; }
            double rate = Double.parseDouble(rateValue) / Integer.parseInt(values.getOrDefault("fpga_decimation", "1")) / selected(decimation);
            effectiveRate.setText("Effective sample rate: " + rateLabel(rate, true));
            effectiveRate.setToolTipText("Spectrum and recording sample rate after software decimation; plotted span " + rateLabel(rate, false) + ".");
        } catch (IllegalArgumentException e) { effectiveRate.setText("Enter a valid source sample rate"); }
    }

    private void updateSidebar() {
        boolean visible = sidebarToggle.isSelected();
        if (!visible && sidebarContainer.isVisible() && sidebarContainer.getWidth() > 0)
            sidebarWidth = sidebarContainer.getWidth();
        sidebarContainer.setVisible(visible);
        horizontalSplit.setDividerSize(visible ? UIManager.getInt("SplitPane.dividerSize") : 0);
        int splitWidth = horizontalSplit.getWidth() > 0 ? horizontalSplit.getWidth() : getWidth();
        horizontalSplit.setDividerLocation(visible
                ? Math.max(0, splitWidth - horizontalSplit.getDividerSize() - sidebarWidth) : splitWidth);
        sidebarToggle.setText(visible ? "Hide settings" : "Show settings");
        horizontalSplit.revalidate();
    }

    private void inputError(IllegalArgumentException failure) {
        status.setForeground(new Color(165, 35, 35));
        status.setText(failure.getMessage());
        status.setToolTipText(failure.getMessage());
    }

    private static JPanel group(String title) {
        JPanel result = new JPanel(new GridBagLayout());
        result.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createTitledBorder(title), new EmptyBorder(3, 5, 5, 5)));
        result.setAlignmentX(Component.LEFT_ALIGNMENT);
        result.setMaximumSize(new Dimension(Integer.MAX_VALUE, 500));
        return result;
    }

    private static void row(JPanel panel, int row, String text, JComponent field) {
        JLabel label = new JLabel(text);
        label.setLabelFor(field);
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = row;
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.insets = new Insets(3, 1, 3, 9);
        panel.add(label, constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(3, 0, 3, 1);
        panel.add(field, constraints);
    }

    private static void fullRow(JPanel panel, int row, JComponent component) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.gridy = row;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(3, 1, 3, 1);
        panel.add(component, constraints);
    }

    private static JSpinner integerSpinner(int value, int minimum, int maximum, int step) {
        JSpinner result = new JSpinner(new SpinnerNumberModel(value, minimum, maximum, step));
        result.setEditor(new JSpinner.NumberEditor(result, "0"));
        return result;
    }

    private static JSpinner decimalSpinner(double value, double minimum, double maximum, double step, String format) {
        JSpinner result = new JSpinner(new SpinnerNumberModel(value, minimum, maximum, step));
        result.setEditor(new JSpinner.NumberEditor(result, format));
        return result;
    }

    private static String rateLabel(double rate, boolean samples) {
        boolean mega = rate >= 1_000_000;
        return BigDecimal.valueOf(rate).movePointLeft(mega ? 6 : 3).stripTrailingZeros().toPlainString()
                + (mega ? samples ? " Msps" : " MHz" : samples ? " ksps" : " kHz");
    }

    private static double number(JSpinner spinner) {
        return ((Number) spinner.getValue()).doubleValue();
    }

    private static int integer(JSpinner spinner) {
        return ((Number) spinner.getValue()).intValue();
    }

    private static int selected(JComboBox<Integer> combo) {
        return (Integer) Objects.requireNonNull(combo.getSelectedItem());
    }

    private static void commit(JSpinner spinner, String name) {
        try {
            spinner.commitEdit();
        } catch (ParseException e) {
            throw new IllegalArgumentException("Enter a valid " + name, e);
        }
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Inspector window requires the Swing EDT");
    }

    /** Long provider names and choices must fit the sidebar instead of clipping controls. */
    private static final class SettingsPanel extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return Math.max(18, visible.height - 18); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
