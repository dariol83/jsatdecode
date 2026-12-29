package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.util.List;

/** Optional default local-median scanner service provider. */
public final class StandardScannerFactory implements SignalScannerFactory {
    /** Public constructor for Java service discovery. */
    public StandardScannerFactory() { }

    @Override public Descriptor descriptor() {
        return new Descriptor("jsatdecode.local-median", "Local median scanner", "0.2.0", SPI_VERSION);
    }

    @Override public Session open(double sampleRate) {
        return open(sampleRate, ScannerSettings.defaults(sampleRate));
    }

    @Override public Session open(double sampleRate, ScannerSettings settings) {
        return new ScannerSession(openIngress(sampleRate, settings), sampleRate, settings);
    }

    static ScannerIngress openIngress(double sampleRate) {
        return openIngress(sampleRate, ScannerSettings.defaults(sampleRate));
    }

    static ScannerIngress openIngress(double sampleRate, ScannerSettings settings) {
        if (!Double.isFinite(sampleRate) || sampleRate <= 0 || sampleRate > 400_000_000)
            throw new IllegalArgumentException("Sample rate must be in (0, 400000000] samples/s");
        java.util.Objects.requireNonNull(settings);
        for (var mask : settings.masks())
            if (mask.lowerHz() < -sampleRate / 2 || mask.upperHz() > sampleRate / 2)
                throw new IllegalArgumentException("Suspect-frequency masks must fit the effective input span");
        int size = settings.fftSize();
        var scanner = new StreamingScanner(sampleRate, size, settings.hopSamples(), WindowFunction.HANN,
                new SpectralDetector(32, 4, settings.thresholdDb(), settings.minBins(), settings.maxCandidates(), settings.masks()),
                new CandidateTracker(sampleRate / size * 4, settings.persistence(), settings.maxMisses(), settings.maxCandidates()),
                settings.inputLevelThreshold() == null ? Double.NaN : settings.inputLevelThreshold());
        return new ScannerIngress(scanner, 16, 1024 * 1024, new ChannelBank(sampleRate, 4, 16L * 1024 * 1024));
    }

    private static final class ScannerSession implements Session {
        private final ScannerIngress ingress;
        private final double inputRate;
        private final int fftSize;
        private final List<FrequencyMask> masks;
        private final Double inputLevelThreshold;
        ScannerSession(ScannerIngress ingress, double inputRate, ScannerSettings settings) {
            this.ingress = ingress; this.inputRate = inputRate; this.fftSize = settings.fftSize();
            this.masks = settings.masks(); this.inputLevelThreshold = settings.inputLevelThreshold();
        }
        @Override public boolean offer(ComplexSampleBlock block) { return ingress.offer(block); }
        @Override public boolean offer(LeasedSampleBlock block) { return ingress.offer(block); }
        @Override public boolean offerBorrowed(IqSampleView view, LeasedSampleBlock block) {
            java.util.Objects.requireNonNull(block);
            return ingress.offerBorrowed(view);
        }
        @Override public long droppedBlocks() { return ingress.droppedBlocks(); }
        @Override public DropCounts dropCounts() {
            return new DropCounts(ingress.droppedBlocks(), ingress.lockDrops(), ingress.queueDrops(), ingress.budgetDrops());
        }
        @Override public Load load() {
            return new Load(ingress.acceptedBlocks(), ingress.processedBlocks(), ingress.queuedBlocks(),
                    ingress.retainedBytes(), ingress.capacityBytes());
        }
        @Override public Throwable failure() { return ingress.failure(); }
        @Override public void setScanning(boolean enabled) { ingress.setScanning(enabled); }
        @Override public long openChannel(ChannelRequest request) {
            return ingress.openChannel(new ChannelBank.Config(request.offsetHz(), request.bandwidthHz(),
                    request.decimation(), request.taps(), request.historySamples()));
        }
        @Override public long openCandidateChannel(ChannelRequest request, long candidateId, int holdWindows) {
            return ingress.openCandidateChannel(new ChannelBank.Config(request.offsetHz(), request.bandwidthHz(),
                    request.decimation(), request.taps(), request.historySamples()), candidateId, holdWindows);
        }
        @Override public boolean closeChannel(long id) { return ingress.closeChannel(id); }
        @Override public boolean resetChannel(long id) { return ingress.resetChannel(id); }
        @Override public boolean retuneChannel(long id, double offsetHz) { return ingress.retuneChannel(id, offsetHz); }
        @Override public boolean reconfigureChannel(long id, ChannelRequest request) {
            return ingress.reconfigureChannel(id, new ChannelBank.Config(request.offsetHz(), request.bandwidthHz(),
                    request.decimation(), request.taps(), request.historySamples()));
        }
        @Override public List<ChannelStatus> channels() {
            return ingress.channels().stream().map(status -> {
                var c = status.config();
                var request = new ChannelRequest(c.offsetHz(), c.bandwidthHz(), c.decimation(), c.taps(), c.historySamples());
                return new ChannelStatus(status.id(), request, inputRate / c.decimation(), status.retainedSamples(),
                        status.validSamples(), status.generation(), status.latestMeanPower(), status.candidateId(),
                        status.holdWindows(), status.missedWindows(), status.observedWindows(), status.occupiedWindows());
            }).toList();
        }
        @Override public void monitorChannel(long id) { ingress.monitorChannel(id); }
        @Override public ChannelSpectrum latestChannelSpectrum() { return ingress.latestChannelSpectrum(); }
        @Override public boolean supportsProviderBudget() { return true; }
        @Override public void configureProviderBudget(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) { ingress.configureProviderBudget(budget); }
        @Override public boolean supportsAtomicFeatureConfiguration() { return true; }
        @Override public void configureFeatureSettings(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch search,eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.ProviderBudget budget) { ingress.configureFeatureSettings(search,budget); }
        @Override public boolean supportsRateSearch() { return true; }
        @Override public void configureRateSearch(eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.RateSearch settings) { ingress.configureRateSearch(settings); }
        @Override public eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Snapshot latestFeatures() { return ingress.latestFeatures(); }
        @Override public ChannelData channelData(long id) {
            var history = ingress.channelHistory(id);
            float[] iq = new float[history.size() * 2];
            for (int i = 0; i < history.size(); i++) { iq[2 * i] = history.i(i); iq[2 * i + 1] = history.q(i); }
            return new ChannelData(iq, history.firstInputIndex(), history.timestampNanos(), history.generation(),
                    history.sampleRate(), history.decimation(), history.delayInputSamples(), history.transientSamples());
        }
        @Override public ChannelStream subscribeChannel(long id) { return ingress.subscribeChannel(id); }
        @Override public void close() { ingress.close(); }

        @Override public Snapshot latest() {
            StreamingScanner.Batch batch = ingress.latest();
            if (batch == null) return null;
            if (batch.observations().isEmpty()) return new Snapshot(-1, 0, batch.generation(), batch.gap(), 0, 0, List.of());
            var observation = batch.observations().getLast();
            var detection = observation.detection();
            var candidates = observation.tracks().tracks().stream().map(track -> {
                var region = track.region();
                double spacing = inputRate / fftSize;
                double lower = (region.firstBin() - fftSize / 2.0 - 0.5) * spacing;
                double upper = (region.lastBin() - fftSize / 2.0 + 0.5) * spacing;
                var suspect = masks.stream().filter(mask -> lower < mask.upperHz() && upper > mask.lowerHz())
                        .map(FrequencyMask::label).toList();
                var quality = new java.util.ArrayList<>(track.qualityFlags());
                if (region.possibleMultiplePeaks()) quality.add("POSSIBLE_UNRESOLVED_PEAKS");
                if (region.method() == SpectralDetector.Method.LOCAL_MEDIAN && region.excessToLocalMedianDb() == null)
                    quality.add("NOISE_REFERENCE_SUSPECT");
                return new Candidate(track.id(), track.status().name(), region.centerOffsetHz(), region.peakOffsetHz(),
                        region.thresholdWidthHz(), region.excessPower(), region.touchesEdge(), region.method().name(), track.lastSeenSample(),
                        lower, upper, suspect, new TrackEvidence(track.firstSeenSample(), track.lastEvaluatedSample(),
                                track.observedWindows(), track.detectedWindows()), region.peakToLocalMedianDb(), region.excessToLocalMedianDb(),
                        quality);
            }).toList();
            return new Snapshot(observation.firstSample(), observation.timestampNanos(), observation.generation(), batch.gap(),
                    detection.unreliableBins(), detection.totalRegions() - detection.regions().size()
                            + observation.tracks().rejectedRegions(), candidates,
                    inputLevelThreshold == null ? null : new InputLevel(inputLevelThreshold, observation.highLevelSamples(), fftSize),
                    detection.coarseReferenceUnreliable());
        }
    }
}
