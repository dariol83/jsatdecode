module example.feature {
    requires eu.dariolucia.jsatdecode.api;
    provides eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory with example.feature.MeanPowerFactory;
}
