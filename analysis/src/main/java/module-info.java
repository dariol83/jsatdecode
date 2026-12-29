/** Headless numerical signal-analysis facilities. */
module eu.dariolucia.jsatdecode.analysis {
    requires transitive eu.dariolucia.jsatdecode.api;
    exports eu.dariolucia.jsatdecode.analysis;
    uses eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
    uses eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
    uses eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
    provides eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory with eu.dariolucia.jsatdecode.analysis.AssistedDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.NoncoherentFskDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.TrackingFskDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.CoarsePskDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.TimingPskDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.TrackingPskDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.GardnerPskDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.GardnerCostasPskDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.ResidualCarrierPmDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.ResidualCarrierPmTrackingDemodulatorFactory, eu.dariolucia.jsatdecode.analysis.ResidualCarrierPmTimingDemodulatorFactory;
    provides eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory with
            eu.dariolucia.jsatdecode.analysis.QualityFeatureFactory,
            eu.dariolucia.jsatdecode.analysis.ActivityFeatureFactory,
            eu.dariolucia.jsatdecode.analysis.SpectralFeatureFactory,
            eu.dariolucia.jsatdecode.analysis.RateFeatureFactory,
            eu.dariolucia.jsatdecode.analysis.FrequencyTransitionRateFactory,
            eu.dariolucia.jsatdecode.analysis.ConjugateCyclicRateFactory,
            eu.dariolucia.jsatdecode.analysis.ModulationFeatureFactory,
            eu.dariolucia.jsatdecode.analysis.PowerLineFeatureFactory,
            eu.dariolucia.jsatdecode.analysis.HypothesisFeatureFactory;
    provides eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory with eu.dariolucia.jsatdecode.analysis.StandardAutomaticTrialFactory;
    provides eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory
            with eu.dariolucia.jsatdecode.analysis.StandardScannerFactory;
}
