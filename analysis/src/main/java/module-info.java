/** Headless numerical signal-analysis facilities. */
module eu.dariolucia.jsatdecode.analysis {
    requires transitive eu.dariolucia.jsatdecode.api;
    exports eu.dariolucia.jsatdecode.analysis;
    uses eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
    provides eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory
            with eu.dariolucia.jsatdecode.analysis.StandardScannerFactory;
}
