package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.ui.swing.SpectrumFrame;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;

import javax.swing.*;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Standalone source spectrum analyser and CF32/CS16 recorder. No decoder, decoder
 * runtime, distributor or monitoring UI is constructed. Lifecycle and storage
 * operations run on a management worker; Swing is confined to the EDT.
 */
public final class JSatInspector {
    private static final System.Logger LOG = System.getLogger(JSatInspector.class.getName());

    private JSatInspector() { }

    /**
     * Opens JSatInspector, restoring user settings without connecting to hardware
     * or starting a recording. Requires a graphical Java 25 or newer runtime.
     *
     * @param args optional {@code --help}; no other arguments are supported
     */
    public static void main(String[] args) {
        if (Arrays.asList(args).contains("--help") || Arrays.asList(args).contains("-h")) {
            System.out.println("JSatInspector - spectrum analyser and CF32/CS16 signal saver\n"
                    + "Usage: jsatinspector.sh [--help] (Windows: jsatinspector.bat [--help])\n"
                    + "       java --module-path lib --module eu.dariolucia.jsatdecode.inspector [--help]\n"
                    + "Settings: %APPDATA%/JSatInspector/settings.properties or ~/.jsatinspector/settings.properties\n"
                    + "Connect and recording are started explicitly in the window.");
            return;
        }
        if (args.length != 0) throw new IllegalArgumentException("Unsupported argument; use --help");
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("JSatInspector requires a graphical desktop.");
            return;
        }
        InspectorPreferences preferences = InspectorPreferences.forUser();
        InspectorSettings settings = preferences.load();
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
            catch (ReflectiveOperationException | UnsupportedLookAndFeelException e) {
                LOG.log(System.Logger.Level.DEBUG, "Using the default Swing look and feel", e);
            }
            new Session(preferences, settings).show();
        });
    }

    /* One management owner serializes radio lifecycle, file open/drain and settings
       writes. The EDT only reads immutable spectra and nonwaiting row mailboxes. */
    private static final class Session implements InspectorWindow.Actions {
        private final InspectorPreferences preferences;
        private final ScheduledExecutorService management = Executors.newSingleThreadScheduledExecutor(r ->
                new Thread(r, "jsatinspector-management"));
        private final AtomicBoolean closing = new AtomicBoolean();
        private final AtomicBoolean discoveryResultFailed = new AtomicBoolean();
        private final Object analysisSettings = new Object();
        private final InspectorWindow window;
        private final Timer displayTimer;
        private final Thread shutdownHook;
        private volatile InspectorSettings settings;
        private volatile InspectorAnalysis analysis;
        private volatile InspectorReceiver receiver;
        private volatile SignalScannerFactory.Session discovery;
        private volatile boolean scannerRunning;
        private volatile boolean scannerSuspendedByChannel;
        private String discoveryName = "Scanner";
        private volatile DropSampleTest activeTest;
        private Throwable reportedRecordingFailure;
        private eu.dariolucia.jsatdecode.ui.swing.RxBufferIndicator.State reportedBufferState;
        private SpectrumFrame displayed;
        private long lastDiscoveryDisplay;
        private volatile ManagedLiveTrials liveTrials;

        Session(InspectorPreferences preferences, InspectorSettings settings) {
            this.preferences = preferences;
            this.settings = settings;
            window = new InspectorWindow(settings, this);
            displayTimer = new Timer(40, e -> display());
            shutdownHook = new Thread(this::shutdown, "jsatinspector-shutdown");
            Runtime.getRuntime().addShutdownHook(shutdownHook);
            management.scheduleWithFixedDelay(this::monitor, 250, 250, TimeUnit.MILLISECONDS);
        }

        void show() {
            window.setVisible(true);
            displayTimer.start();
        }

        @Override
        public void connect(InspectorSettings requested) {
            settings = requested;
            window.setRxBufferState(eu.dariolucia.jsatdecode.ui.swing.RxBufferIndicator.State.UNAVAILABLE);
            window.setConnection(false, true);
            window.setStatus("Connecting to " + requested.sourceId() + "...");
            window.clearPlots();
            displayed = null;
            submit(() -> {
                try {
                    InspectorAnalysis next = new InspectorAnalysis(requested);
                    synchronized (analysisSettings) {
                        analysis = next;
                        next.updateSettings(settings);
                    }
                    receiver = InspectorReceiver.withBorrowedAnalysis(requested, next::accept);
                    if (requested.source() != null) next.sourceMetadata(receiver.sampleRate(), receiver.centerFrequency());
                    next.start();
                    receiver.start();
                    if (requested.source() != null) next.sourceMetadata(receiver.sampleRate(), receiver.centerFrequency());
                    reportedRecordingFailure = null;
                    double rate = receiver.sampleRate();
                    onEdt(() -> {
                        window.setConnection(true, false);
                        window.setStatus("Connected to " + requested.sourceId() + " | " + rate + " samples/s");
                    });
                } catch (Exception e) {
                    stopSession();
                    error("Cannot connect", e);
                    onEdt(() -> window.setConnection(false, false));
                }
            });
        }

        @Override
        public void disconnect() {
            window.setConnection(true, true);
            window.setRecording(false, true);
            window.setStatus("Disconnecting and finishing recording...");
            submit(() -> {
                stopSession();
                onEdt(() -> {
                    window.setConnection(false, false);
                    window.setRecording(false, false);
                    window.setDiscovery(false, false, "Scanner off");
                    window.displayChannels(List.of());
                    window.setAnalysisDrops(0);
                    window.setStatus("Disconnected");
                });
            });
        }

        @Override
        public void startDiscovery() {
            window.setDiscovery(false, true, "Starting scanner...");
            submit(() -> {
                try {
                    SignalScannerFactory.Session active = ensureAnalysisSession();
                    active.setScanning(true);
                    scannerRunning = true;
                    scannerSuspendedByChannel = false;
                    String message = discoveryName + " | relative frequencies";
                    onEdt(() -> { if (discovery == active && scannerRunning) window.setDiscovery(true, false, message); });
                } catch (Exception e) {
                    stopDiscoveryInternal();
                    LOG.log(System.Logger.Level.WARNING, "Cannot start scanner", e);
                    onEdt(() -> { window.setDiscovery(false, false, "Scanner unavailable: " + e.getMessage());
                        window.displayChannels(List.of()); });
                }
            });
        }

        @Override
        public void stopDiscovery() {
            window.setDiscovery(true, true, "Stopping scanner...");
            submit(() -> {
                try {
                    SignalScannerFactory.Session current = discovery;
                    if (current != null) current.setScanning(false);
                    scannerRunning = false;
                    scannerSuspendedByChannel = false;
                    if (current != null && current.channels().isEmpty()) stopDiscoveryInternal();
                    onEdt(() -> window.setDiscovery(false, false, "Scanner off"));
                } catch (RuntimeException e) {
                    stopDiscoveryInternal();
                    LOG.log(System.Logger.Level.WARNING, "Cannot stop scanner cleanly", e);
                    onEdt(() -> { window.setDiscovery(false, false, "Scanner stopped: " + e.getMessage());
                        window.displayChannels(List.of()); });
                }
            });
        }

        @Override
        public void changeDiscoverySettings(SignalScannerFactory.ScannerSettings value) {
            synchronized (analysisSettings) { settings = settings.withScannerSettings(value); }
        }

        private SignalScannerFactory.Session ensureAnalysisSession() {
            if (discovery != null) return discovery;
            InspectorReceiver current = receiver;
            if (current == null || !current.running()) throw new IllegalStateException("Connect before starting analysis");
            var providers = DiscoveryProviders.discover();
            if (providers.providers().isEmpty()) throw new IllegalStateException(providers.problems().isEmpty()
                    ? "No scanner provider installed" : String.join("; ", providers.problems()));
            var selected = providers.providers().getFirst();
            var scannerSettings = settings.scannerSettings();
            SignalScannerFactory.Session active = java.util.Objects.requireNonNull(scannerSettings == null
                            ? selected.factory().open(current.sampleRate()) : selected.factory().open(current.sampleRate(), scannerSettings),
                    "Scanner provider returned no session");
            try {
                active.setScanning(false);
                current.setDiscoveryTap(new InspectorReceiver.DiscoveryTap() {
                    @Override public void offer(ComplexSampleBlock block) { active.offer(block); }
                    @Override public void offer(LeasedSampleBlock block) { active.offer(block); }
                    @Override public void offer(IqSampleView view, LeasedSampleBlock block) { active.offerBorrowed(view, block); }
                });
                discovery = active;
                discoveryResultFailed.set(false);
                discoveryName = selected.descriptor().name();
                if (!providers.problems().isEmpty()) LOG.log(System.Logger.Level.WARNING, String.join("; ", providers.problems()));
                return active;
            } catch (RuntimeException e) {
                try { active.close(); } catch (RuntimeException cleanup) { e.addSuppressed(cleanup); }
                throw e;
            }
        }

        @Override
        public void openChannels(List<Double> offsets, double bandwidthHz) {
            openChannelsInternal(List.of(), offsets, bandwidthHz, 0, null, null);
        }

        @Override
        public void openChannels(List<Double> offsets, double bandwidthHz, SignalFeatureFactory.RateSearch search) {
            openChannelsInternal(List.of(), offsets, bandwidthHz, 0, java.util.Objects.requireNonNull(search), null);
        }

        @Override public void openChannels(List<Double> offsets,double bandwidth,SignalFeatureFactory.RateSearch search,SignalFeatureFactory.ProviderBudget budget) {
            openChannelsInternal(List.of(),offsets,bandwidth,0,java.util.Objects.requireNonNull(search),java.util.Objects.requireNonNull(budget));
        }

        @Override
        public void openCandidateChannels(List<Long> candidateIds, List<Double> offsets, double bandwidthHz, int holdWindows) {
            if (candidateIds.size() != offsets.size()) throw new IllegalArgumentException("Candidate and offset counts differ");
            openChannelsInternal(List.copyOf(candidateIds), offsets, bandwidthHz, holdWindows, null, null);
        }

        @Override
        public void openCandidateChannels(List<Long> candidateIds, List<Double> offsets, double bandwidthHz, int holdWindows, SignalFeatureFactory.RateSearch search) {
            if (candidateIds.size() != offsets.size()) throw new IllegalArgumentException("Candidate and offset counts differ");
            openChannelsInternal(List.copyOf(candidateIds), offsets, bandwidthHz, holdWindows, java.util.Objects.requireNonNull(search), null);
        }

        @Override public void openCandidateChannels(List<Long> ids,List<Double> offsets,double bandwidth,int hold,SignalFeatureFactory.RateSearch search,SignalFeatureFactory.ProviderBudget budget) {
            if(ids.size()!=offsets.size())throw new IllegalArgumentException("Candidate and offset counts differ");
            openChannelsInternal(List.copyOf(ids),offsets,bandwidth,hold,java.util.Objects.requireNonNull(search),java.util.Objects.requireNonNull(budget));
        }

        private void openChannelsInternal(List<Long> candidateIds, List<Double> offsets, double bandwidthHz, int holdWindows,
                                          SignalFeatureFactory.RateSearch search, SignalFeatureFactory.ProviderBudget budget) {
            window.setChannelBusy(true, "Opening channels...");
            submit(() -> {
                int opened = 0;
                try {
                    if (offsets.size() != 1) throw new IllegalArgumentException("Select exactly one channel");
                    if (!scannerRunning && !scannerSuspendedByChannel)
                        throw new IllegalStateException("Start the scanner before opening a channel");
                    SignalScannerFactory.Session active = ensureAnalysisSession();
                    double rate = receiver.sampleRate();
                    double selectedOffset = offsets.getFirst();
                    boolean verified = ChannelRequestPlanner.validateUsablePassband(receiver.monitoringSnapshot().values(), selectedOffset, bandwidthHz);
                    // Validate the new request before closing an existing channel.
                    var selectedRequest = ChannelRequestPlanner.plan(rate, selectedOffset, bandwidthHz);
                    validateRateSearch(active, search, selectedRequest, rate);
                    validateProviderBudget(active,budget);
                    for (var existing : List.copyOf(active.channels())) active.closeChannel(existing.id());
                    for (int index = 0; index < offsets.size(); index++) {
                        var request = selectedRequest;
                        // UI-opened channels use an indefinite hold: they are never auto-dropped (§5.0 decision 7).
                        if (candidateIds.isEmpty()) active.openChannel(request);
                        else active.openCandidateChannel(request, candidateIds.get(index), 0);
                        opened++;
                    }
                    configureFeatureSettings(active,search,budget);
                    int count = opened;
                    boolean knownPassband = verified;
                    var channels = active.channels();
                    // Any UI-opened channel suspends the wideband scanner (§5.0 decision 7).
                    boolean suspended = false;
                    if (scannerRunning) {
                        try {
                            active.setScanning(false);
                            scannerRunning = false;
                            scannerSuspendedByChannel = true;
                            suspended = true;
                        } catch (RuntimeException e) {
                            LOG.log(System.Logger.Level.WARNING, "Cannot suspend scanner for manual channel", e);
                        }
                    }
                    boolean finalSuspended = suspended;
                    onEdt(() -> {
                        if (search != null) window.setRateSearch(search);
                        if (budget != null) window.setProviderBudget(budget);
                        if (finalSuspended) window.setDiscovery(false, false, "Scanner paused while a channel is active");
                        window.displayChannels(channels);
                        window.setChannelBusy(false, "Opened " + count + " channel(s); usable passband " + (knownPassband ? "reported" : "unknown"));
                    });
                } catch (Exception e) {
                    List<SignalScannerFactory.ChannelStatus> channels = List.of();
                    boolean statusFailed = false;
                    try {
                        if (discovery != null) {
                            channels = List.copyOf(discovery.channels());
                            if (!scannerRunning && channels.isEmpty()) stopDiscoveryInternal();
                        }
                    } catch (RuntimeException statusFailure) {
                        e.addSuppressed(statusFailure);
                        stopDiscoveryInternal();
                        statusFailed = true;
                    }
                    LOG.log(System.Logger.Level.WARNING, "Cannot open channel", e);
                    int count = opened;
                    var remaining = channels;
                    boolean stopped = statusFailed;
                    onEdt(() -> {
                        if (stopped) window.setDiscovery(false, false, "Analysis stopped: provider status failed");
                        window.displayChannels(remaining);
                        window.setChannelBusy(false, "Opened " + count + "; channel error: " + e.getMessage());
                    });
                }
            });
        }

        @Override
        public void closeChannel(long id) {
            window.setChannelBusy(true, "Stopping channel...");
            submit(() -> {
                try {
                    SignalScannerFactory.Session active = discovery;
                    if (active == null || !active.closeChannel(id)) throw new IllegalStateException("Channel no longer exists");
                    var remaining = active.channels();
                    // Closing the last open channel resumes a scanner suspended by it (§5.0 decision 7).
                    boolean resumed = false;
                    if (scannerSuspendedByChannel && remaining.isEmpty()) {
                        scannerSuspendedByChannel = false;
                        try {
                            active.setScanning(true);
                            scannerRunning = true;
                            resumed = true;
                        } catch (RuntimeException e) {
                            LOG.log(System.Logger.Level.WARNING, "Cannot resume scanner after manual channel closed", e);
                        }
                    }
                    if (!scannerRunning && remaining.isEmpty()) stopDiscoveryInternal();
                    boolean finalResumed = resumed;
                    onEdt(() -> {
                        if (finalResumed) window.setDiscovery(true, false, discoveryName + " | relative frequencies");
                        window.displayChannels(remaining);
                        window.setChannelBusy(false, "Channel stopped");
                    });
                } catch (Exception e) {
                    LOG.log(System.Logger.Level.WARNING, "Cannot stop channel", e);
                    onEdt(() -> window.setChannelBusy(false, "Channel error: " + e.getMessage()));
                }
            });
        }

        @Override
        public void resetChannel(long id) {
            window.setChannelBusy(true, "Resetting channel...");
            submit(() -> {
                try {
                    SignalScannerFactory.Session active = discovery;
                    if (active == null || !active.resetChannel(id)) throw new IllegalStateException("Channel no longer exists");
                    var channels = active.channels();
                    onEdt(() -> { window.displayChannels(channels); window.displayChannelSpectrum(null);
                        window.setChannelBusy(false, "Channel reset"); });
                } catch (Exception e) {
                    LOG.log(System.Logger.Level.WARNING, "Cannot reset channel", e);
                    onEdt(() -> window.setChannelBusy(false, "Channel error: " + e.getMessage()));
                }
            });
        }

        @Override
        public void reconfigureChannel(long id, double offsetHz, double bandwidthHz) {
            reconfigureChannel(id, offsetHz, bandwidthHz, null);
        }

        @Override
        public void reconfigureChannel(long id, double offsetHz, double bandwidthHz, SignalFeatureFactory.RateSearch search) {
            reconfigureChannel(id,offsetHz,bandwidthHz,search,null);
        }

        @Override
        public void reconfigureChannel(long id, double offsetHz, double bandwidthHz, SignalFeatureFactory.RateSearch search, SignalFeatureFactory.ProviderBudget budget) {
            window.setChannelBusy(true, "Reconfiguring channel...");
            submit(() -> {
                try {
                    SignalScannerFactory.Session active = discovery;
                    if (active == null || receiver == null) throw new IllegalStateException("Channel no longer exists");
                    if (active.channels().stream().noneMatch(c -> c.id() == id))
                        throw new IllegalStateException("Channel no longer exists");
                    boolean knownPassband = ChannelRequestPlanner.validateUsablePassband(receiver.monitoringSnapshot().values(), offsetHz, bandwidthHz);
                    var request = ChannelRequestPlanner.plan(receiver.sampleRate(), offsetHz, bandwidthHz);
                    validateRateSearch(active, search, request, receiver.sampleRate());
                    validateProviderBudget(active,budget);
                    if (!active.reconfigureChannel(id, request)) throw new IllegalStateException("Channel no longer exists");
                    configureFeatureSettings(active,search,budget);
                    var channels = active.channels();
                    onEdt(() -> { if (search != null) window.setRateSearch(search); if(budget != null)window.setProviderBudget(budget); window.displayChannels(channels); window.displayChannelSpectrum(null);
                        window.setChannelBusy(false, "Channel updated; usable passband " + (knownPassband ? "reported" : "unknown") + "; filter reacquiring"); });
                } catch (Exception e) {
                    LOG.log(System.Logger.Level.WARNING, "Cannot reconfigure channel", e);
                    onEdt(() -> window.setChannelBusy(false, "Channel error: " + e.getMessage()));
                }
            });
        }

        private static void validateProviderBudget(SignalScannerFactory.Session session,SignalFeatureFactory.ProviderBudget budget) {
            if(budget!=null && !session.supportsProviderBudget() && !budget.equals(SignalFeatureFactory.ProviderBudget.defaults()))
                throw new IllegalArgumentException("This scanner does not support a configurable provider deadline");
        }
        private static void configureFeatureSettings(SignalScannerFactory.Session session,SignalFeatureFactory.RateSearch search,SignalFeatureFactory.ProviderBudget budget) {
            if(search!=null && budget!=null && session.supportsAtomicFeatureConfiguration())session.configureFeatureSettings(search,budget);
            else {
                if(search!=null && session.supportsRateSearch())session.configureRateSearch(search);
                if(budget!=null && session.supportsProviderBudget())session.configureProviderBudget(budget);
            }
        }

        private static void validateRateSearch(SignalScannerFactory.Session session, SignalFeatureFactory.RateSearch search,
                                               SignalScannerFactory.ChannelRequest request, double inputRate) {
            if (search == null) return;
            if (!session.supportsRateSearch() && !search.equals(SignalFeatureFactory.RateSearch.automatic()))
                throw new IllegalArgumentException("This scanner does not support configurable rate search");
            double limit = Math.min(request.bandwidthHz(), inputRate / request.decimation() / 2);
            if (search.minimumHz() >= limit || search.maximumHz() > limit)
                throw new IllegalArgumentException("Rate search must fit the channel bandwidth and output Nyquist limit (" + limit + " Hz)");
        }

        @Override
        public void exportChannel(long id, Path path) {
            window.setChannelBusy(true, "Exporting channel...");
            submit(() -> {
                try {
                    SignalScannerFactory.Session active = discovery;
                    if (active == null || receiver == null) throw new IllegalStateException("Channel no longer exists");
                    var status = active.channels().stream().filter(channel -> channel.id() == id).findFirst()
                            .orElseThrow(() -> new IllegalStateException("Channel no longer exists"));
                    var data = active.channelData(id);
                    ChannelExport.write(path, data, status, receiver.settings().sourceId());
                    onEdt(() -> window.setChannelBusy(false, "Exported " + path));
                } catch (Exception e) {
                    LOG.log(System.Logger.Level.WARNING, "Channel export failed", e);
                    onEdt(() -> window.setChannelBusy(false, "Export failed: " + e.getMessage()));
                }
            });
        }

        @Override public void startAutomaticDemodulation(long id) {
            submit(() -> {
                stopAutomaticTrialsInternal();
                try {
                    var scanner=discovery;
                    if(scanner==null || scanner.channels().stream().noneMatch(c->c.id()==id))throw new IllegalStateException("Channel no longer exists");
                    var factories=java.util.ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.class).iterator();
                    if(!factories.hasNext())throw new IllegalStateException("Automatic trial service unavailable");
                    var factory=factories.next();
                    var providers=new ArrayList<eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory>();
                    for(var provider:java.util.ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.class)){if(providers.size()==64)break;providers.add(provider);}
                    liveTrials=new ManagedLiveTrials(scanner,new LiveAutomaticTrials(id,factory.create(id,List.copyOf(providers))));
                    onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Automatic trials started for channel "+id+"; waiting for evidence");});
                } catch(Exception | java.util.ServiceConfigurationError e){
                    LOG.log(System.Logger.Level.WARNING,"Automatic trials failed to start",e);
                    onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Automatic trials unavailable: "+e.getMessage());});
                }
            });
        }
        @Override public void startAssistedLiveDemodulation(long id,String providerId,eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration,java.util.Map<String,Double> parameters){
            var settings=java.util.Map.copyOf(parameters);
            submit(()->{
                stopAutomaticTrialsInternal();
                try{
                    var scanner=discovery;
                    if(scanner==null)throw new IllegalStateException("Channel no longer exists");
                    var channel=scanner.channels().stream().filter(c->c.id()==id).findFirst().orElseThrow(()->new IllegalStateException("Channel no longer exists"));
                    if(channel.sampleRate()!=configuration.sampleRate())throw new IllegalStateException("Channel rate changed; configure the trial again");
                    var factories=java.util.ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.class).iterator();
                    if(!factories.hasNext())throw new IllegalStateException("Live trial service unavailable");
                    var service=factories.next();eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory selected=null;
                    for(var provider:java.util.ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.class)){
                        var descriptor=provider.descriptor();
                        if(descriptor.id().equals(providerId) && descriptor.spiVersion()==eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.SPI_VERSION){
                            if(selected!=null)throw new IllegalStateException("Duplicate demodulator provider ID");selected=provider;
                        }
                    }
                    if(selected==null)throw new IllegalStateException("Demodulator provider unavailable");
                    liveTrials=new ManagedLiveTrials(scanner,new LiveAutomaticTrials(id,service.createAssisted(id,selected,configuration,settings)));
                    onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Assisted live trial started for channel "+id);});
                }catch(Exception | java.util.ServiceConfigurationError e){
                    LOG.log(System.Logger.Level.WARNING,"Assisted live trial failed to start",e);
                    onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Assisted live trial unavailable: "+e.getMessage());});
                }
            });
        }
        @Override public void stopAutomaticDemodulation(){submit(()->{stopAutomaticTrialsInternal();onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Live trials off");});});}
        private void stopAutomaticTrialsInternal(){var old=liveTrials;liveTrials=null;if(old!=null)old.close();}

        @Override
        public void runDemodulation(long id, String providerId, eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration) {
            runDemodulation(id,providerId,configuration,java.util.Map.of());
        }
        @Override
        public void runDemodulation(long id, String providerId, eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration configuration, java.util.Map<String,Double> parameters) {
            var providerParameters=java.util.Map.copyOf(parameters);
            window.setChannelBusy(true,"Running assisted snapshot trial...");
            submit(() -> {
                try {
                    var active=discovery;
                    if(active==null || receiver==null)throw new IllegalStateException("Channel no longer exists");
                    var status=active.channels().stream().filter(c->c.id()==id).findFirst().orElseThrow();
                    var data=active.channelData(id);
                    if(data.generation()!=status.generation())throw new IllegalStateException("Channel changed while collecting samples");
                    eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory selected=null;
                    for(var factory:java.util.ServiceLoader.load(eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.class)) {
                        var descriptor=factory.descriptor();
                        if(descriptor.id().equals(providerId) && descriptor.spiVersion()==eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.SPI_VERSION) {
                            if(selected!=null)throw new IllegalStateException("Duplicate demodulator provider ID");selected=factory;
                        }
                    }
                    if(selected==null)throw new IllegalStateException("Demodulator provider unavailable");
                    var output=AssistedSnapshotTrial.run(selected,configuration,data,providerParameters);
                    onEdt(()->{window.setChannelBusy(false,"Assisted snapshot trial complete");window.displayDemodulation(id,configuration,output,providerParameters);});
                } catch(Exception | java.util.ServiceConfigurationError e) {
                    LOG.log(System.Logger.Level.WARNING,"Assisted demodulation failed",e);
                    onEdt(()->window.setChannelBusy(false,"Assisted trial failed: "+e.getMessage()));
                }
            });
        }

        @Override public void exportAutomaticDemodulation(long id,eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation observation,Path path) {
            exportLiveDemodulation(id,observation,false,java.util.Map.of(),path);
        }
        @Override public void exportLiveDemodulation(long id,eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation observation,boolean assisted,java.util.Map<String,Double> parameters,Path path) {
            var settings=java.util.Map.copyOf(parameters);
            window.setChannelBusy(true,"Exporting tentative live symbols...");
            submit(()->{
                try {DemodulationExport.write(path,id,observation.configuration(),observation.output(),assisted,observation.trialId(),settings);onEdt(()->window.setChannelBusy(false,"Exported "+path));}
                catch(Exception e){LOG.log(System.Logger.Level.WARNING,"Live demodulation export failed",e);onEdt(()->window.setChannelBusy(false,"Export failed: "+e.getMessage()));}
            });
        }

        @Override
        public void exportDemodulation(long id,eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration cfg,
                                       eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output output,Path path) {
            exportDemodulation(id,cfg,output,path,java.util.Map.of());
        }
        @Override
        public void exportDemodulation(long id,eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration cfg,
                                       eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output output,Path path,java.util.Map<String,Double> parameters) {
            var providerParameters=java.util.Map.copyOf(parameters);
            window.setChannelBusy(true,"Exporting tentative symbols...");
            submit(()-> {
                try {DemodulationExport.write(path,id,cfg,output,true,null,providerParameters);onEdt(()->window.setChannelBusy(false,"Exported "+path));}
                catch(Exception e){LOG.log(System.Logger.Level.WARNING,"Demodulation export failed",e);onEdt(()->window.setChannelBusy(false,"Export failed: "+e.getMessage()));}
            });
        }

        @Override
        public void exportFeatures(long id, Path path) {
            window.setChannelBusy(true, "Exporting RF evidence...");
            submit(() -> {
                try {
                    var active = discovery;
                    if (active == null || receiver == null) throw new IllegalStateException("Channel no longer exists");
                    var snapshot = active.latestFeatures();
                    var channel = active.channels().stream().filter(c -> c.id() == id).findFirst().orElseThrow();
                    if (snapshot == null || snapshot.channelId() != id) throw new IllegalStateException("RF evidence is not available");
                    FeatureExport.write(path, snapshot, channel, receiver.settings().sourceId());
                    onEdt(() -> window.setChannelBusy(false, "Exported " + path));
                } catch (Exception e) {
                    LOG.log(System.Logger.Level.WARNING, "RF evidence export failed", e);
                    onEdt(() -> window.setChannelBusy(false, "Export failed: " + e.getMessage()));
                }
            });
        }

        @Override
        public void testMode(InspectorSettings requested) {
            if (closing.get() || activeTest != null || receiver != null) return;
            settings = requested;
            var sourceConfiguration = InspectorReceiver.sourceConfiguration(requested);
            String uri = sourceConfiguration.asMap().containsKey("uri") ? sourceConfiguration.getString("uri")
                    : InspectorSources.factory(requested.sourceId()).configurationProperties().stream()
                    .filter(property -> property.name().equals("uri")).findFirst().orElseThrow().defaultValue();
            DropSampleTest test = new DropSampleTest(uri.startsWith("ip:") ? uri.substring(3) : uri);
            activeTest = test;
            AtomicBoolean cancelled = new AtomicBoolean();
            AtomicReference<DropSampleTest.Progress> progress = new AtomicReference<>();
            DropSampleTestDialogs.ProgressDialog dialog = DropSampleTestDialogs.progress(window,
                    DropSampleTest.plan().size(), () -> {
                        cancelled.set(true);
                        test.cancel();
                    });
            Timer progressTimer = new Timer(100, event -> {
                DropSampleTest.Progress current = progress.get();
                if (current != null) dialog.update(current);
            });
            window.setTesting(true);
            window.clearPlots();
            displayed = null;
            window.setStatus("Running PlutoPlus sample-drop tests...");
            submit(() -> {
                List<DropSampleResult> results = new ArrayList<>();
                String failureMessage = null;
                try {
                    // Test mode owns a dedicated count-only source. No analysis
                    // worker or recording receives its samples.
                    stopSession();
                    test.run(progress::set, results::add);
                } catch (Exception e) {
                    failureMessage = e.toString();
                    LOG.log(System.Logger.Level.ERROR, "PlutoPlus test mode failed", e);
                } finally {
                    activeTest = null;
                    List<DropSampleResult> completed = List.copyOf(results);
                    String testFailure = failureMessage;
                    SwingUtilities.invokeLater(() -> {
                        progressTimer.stop();
                        dialog.finish();
                        if (!closing.get()) {
                            window.setTesting(false);
                            window.setConnection(false, false);
                            window.setRecording(false, false);
                            window.setStatus((testFailure != null ? "Test failed" : cancelled.get() ? "Test cancelled" : "Test complete")
                                    + " | " + completed.size() + " run results");
                            if (testFailure != null) JOptionPane.showMessageDialog(window, testFailure,
                                    "PlutoPlus test mode failed", JOptionPane.ERROR_MESSAGE);
                            DropSampleTestDialogs.showResults(window, completed, cancelled.get());
                        }
                    });
                }
            });
            progressTimer.start();
            dialog.setVisible(true);
        }

        @Override
        public void startRecording(InspectorSettings requested) {
            settings = requested;
            window.setRecording(false, true);
            submit(() -> {
                try {
                    if (receiver == null || !receiver.running()) throw new IllegalStateException("Connect before recording");
                    Path file = receiver.startRecording(requested.storageFolder(), requested.storageFormat());
                    reportedRecordingFailure = null;
                    onEdt(() -> {
                        window.setRecording(true, false);
                        window.setStatus("Recording " + file);
                    });
                } catch (Exception e) {
                    error("Cannot start recording", e);
                    onEdt(() -> window.setRecording(false, false));
                }
            });
        }

        @Override
        public void stopRecording() {
            window.setRecording(true, true);
            window.setStatus("Finishing recording...");
            submit(() -> {
                try {
                    if (receiver != null) receiver.stopRecording();
                    Throwable failure = receiver == null ? null : receiver.recordingFailure();
                    if (failure != null) error("Recording incomplete", failure);
                    else onEdt(() -> window.setStatus("Recording saved | Reception continues"));
                } finally { onEdt(() -> window.setRecording(false, false)); }
            });
        }

        @Override
        public void changeFft(InspectorSettings requested) {
            synchronized (analysisSettings) {
                InspectorReceiver current = receiver;
                settings = current == null ? requested : requested.withSource(current.settings().source());
                InspectorAnalysis active = analysis;
                if (active != null) active.updateSettings(settings);
            }
        }

        @Override
        public void updateSource(InspectorSettings requested) {
            window.setSourceUpdating(true);
            window.setStatus("Updating source settings...");
            submit(() -> {
                try {
                    reportedBufferState = null;
                    InspectorReceiver current = receiver;
                    if (current == null) throw new IllegalStateException("Connect before updating source settings");
                    if (discovery != null) {
                        stopDiscoveryInternal();
                        onEdt(() -> {
                            window.setDiscovery(false, false, "Scanner stopped for source update");
                            window.displayChannels(List.of());
                        });
                    }
                    current.updateSource(requested);
                    synchronized (analysisSettings) {
                        // Keep FFT edits made while the hardware request was in progress.
                        settings = settings.withSource(requested.source());
                        if (analysis != null) analysis.updateSettings(settings);
                        if (analysis != null) analysis.sourceMetadata(current.sampleRate(), current.centerFrequency());
                    }
                    onEdt(() -> window.setStatus("Source settings updated"));
                } catch (Exception e) { error("Cannot update source settings", e); }
                finally { onEdt(() -> window.setSourceUpdating(false)); }
            });
        }

        @Override
        public void close(InspectorSettings requested) {
            if (!closing.compareAndSet(false, true)) return;
            DropSampleTest test = activeTest;
            if (test != null) test.cancel();
            settings = requested;
            displayTimer.stop();
            window.setConnection(receiver != null, true);
            window.setRecording(false, true);
            window.setStatus("Closing and finishing recording...");
            management.execute(() -> {
                try {
                    stopSession();
                    save();
                } finally {
                    management.shutdown();
                    try { Runtime.getRuntime().removeShutdownHook(shutdownHook); }
                    catch (IllegalStateException ignored) { /* VM shutdown has already started. */ }
                    SwingUtilities.invokeLater(window::dispose);
                }
            });
        }

        private void display() {
            InspectorAnalysis active = analysis;
            if (active == null || closing.get()) return;
            active.setColumns(window.spectrumColumns());
            SpectrumFrame frame = active.latest();
            ArrayList<SpectrumFrame> rows = new ArrayList<>();
            SpectrumFrame row;
            while (rows.size() < 60 && (row = active.pollWaterfall()) != null) rows.add(row);
            if (frame != displayed || !rows.isEmpty()) {
                window.display(frame, rows);
                displayed = frame;
            }
            SignalScannerFactory.Session scanner = discovery;
            long now = System.nanoTime();
            if (scanner != null && now - lastDiscoveryDisplay >= 250_000_000L) {
                try {
                    var drops = scanner.dropCounts();
                    window.displayDiscovery(scanner.latest(), drops.total());
                    window.displayChannels(scanner.channels());
                    scanner.monitorChannel(window.selectedChannelId());
                    window.displayChannelSpectrum(scanner.latestChannelSpectrum());
                    window.displayFeatures(scanner.latestFeatures());
                    window.setAnalysisDrops(drops, scanner.load());
                }
                catch (RuntimeException e) {
                    if (discoveryResultFailed.compareAndSet(false, true)) submit(() -> {
                        if (discovery == scanner) {
                            stopDiscoveryInternal();
                            LOG.log(System.Logger.Level.WARNING, "Scanner result failed", e);
                            onEdt(() -> window.setDiscovery(false, false, "Scanner stopped: " + e.getMessage()));
                        }
                    });
                }
                lastDiscoveryDisplay = now;
            }
        }

        private void monitor() {
            if (closing.get() || receiver == null) return;
            try {
                receiver.pollDiagnostics();
                var bufferState = eu.dariolucia.jsatdecode.ui.swing.RxBufferIndicator.from(receiver.monitoringSnapshot());
                if (bufferState != reportedBufferState) {
                    reportedBufferState = bufferState;
                    onEdt(() -> window.setRxBufferState(bufferState));
                }
                Throwable failure = receiver.failure();
                if (failure != null || !receiver.running()) {
                    InspectorReceiver completed = receiver;
                    stopSession();
                    if (failure != null) error("Reception stopped", failure);
                    else if (completed.recordingFailure() != null) error("Recording incomplete", completed.recordingFailure());
                    onEdt(() -> {
                        window.setConnection(false, false);
                        window.setRecording(false, false);
                        window.setDiscovery(false, false, "Scanner off");
                        window.displayChannels(List.of());
                        window.setAnalysisDrops(0);
                        if (failure == null && completed.recordingFailure() == null) window.setStatus("Source completed");
                    });
                    return;
                }
                SignalScannerFactory.Session scanner = discovery;
                Throwable scannerFailure = receiver.discoveryFailure();
                if (scannerFailure == null && scanner != null) scannerFailure = scanner.failure();
                if (scannerFailure != null && scanner != null) {
                    Throwable reported = scannerFailure;
                    stopDiscoveryInternal();
                    LOG.log(System.Logger.Level.WARNING, "Scanner stopped", reported);
                    onEdt(() -> {
                        window.setDiscovery(false, false, "Scanner stopped: " + reported.getMessage());
                        window.displayChannels(List.of());
                    });
                }
                if(liveTrials!=null && scanner!=null){
                    try {
                        var live=liveTrials;
                        if(scanner.channels().stream().noneMatch(c->c.id()==live.channelId())){stopAutomaticTrialsInternal();onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Live trials stopped: channel closed");});}
                        else {
                            var snapshot=live.poll();
                            String text=snapshot.status(); var observation=snapshot.observation();boolean assisted=snapshot.assisted();var providerParameters=snapshot.parameters();
                            onEdt(()->{if(liveTrials==live){window.displayAutomaticTrials(text);window.displayAutomaticObservation(live.channelId(),observation,assisted,providerParameters);}});
                        }
                    } catch(Exception e){stopAutomaticTrialsInternal();LOG.log(System.Logger.Level.WARNING,"Live trials stopped",e);onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Live trials stopped: "+e.getMessage());});}
                }
                Throwable recordingFailure = receiver.recordingFailure();
                if (recordingFailure != null && recordingFailure != reportedRecordingFailure) {
                    reportedRecordingFailure = recordingFailure;
                    receiver.stopRecording();
                    error("Recording stopped; file is incomplete", recordingFailure);
                    onEdt(() -> window.setRecording(false, false));
                }
            } catch (Exception e) { error("Receiver monitoring failed", e); }
        }

        private void stopSession() {
            stopDiscoveryInternal();
            InspectorReceiver oldReceiver = receiver;
            receiver = null;
            InspectorAnalysis oldAnalysis = analysis;
            analysis = null;
            try {
                if (oldReceiver != null) {
                    oldReceiver.close();
                    var finalBufferState = eu.dariolucia.jsatdecode.ui.swing.RxBufferIndicator.from(oldReceiver.monitoringSnapshot());
                    onEdt(() -> window.setRxBufferState(finalBufferState));
                }
            }
            finally { if (oldAnalysis != null) oldAnalysis.close(); }
        }

        private void stopDiscoveryInternal() {
            stopAutomaticTrialsInternal();
            onEdt(()->{window.displayAutomaticObservation(-1,null);window.displayAutomaticTrials("Live trials off");});
            SignalScannerFactory.Session old = discovery;
            discovery = null;
            scannerRunning = false;
            scannerSuspendedByChannel = false;
            InspectorReceiver current = receiver;
            if (current != null) current.setDiscoveryTap(null);
            if (old != null) {
                try { old.close(); }
                catch (RuntimeException e) { LOG.log(System.Logger.Level.WARNING, "Scanner cleanup failed", e); }
            }
        }

        private void submit(Runnable operation) {
            if (!closing.get()) management.execute(operation);
        }

        private void error(String message, Throwable failure) {
            LOG.log(System.Logger.Level.ERROR, message, failure);
            onEdt(() -> window.setStatus(message + ": " + failure.getMessage()));
        }

        private void onEdt(Runnable operation) {
            SwingUtilities.invokeLater(() -> { if (!closing.get()) operation.run(); });
        }

        private void save() {
            try { preferences.save(settings); }
            catch (Exception e) { LOG.log(System.Logger.Level.WARNING, "Cannot save JSatInspector settings", e); }
        }

        private void shutdown() {
            if (management.isShutdown()) return;
            closing.set(true);
            DropSampleTest test = activeTest;
            if (test != null) test.cancel();
            try { management.submit(() -> { stopSession(); save(); }).get(); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            catch (ExecutionException | RejectedExecutionException e) { LOG.log(System.Logger.Level.WARNING, "Shutdown cleanup failed", e); }
            finally { management.shutdown(); }
        }
    }
}
