/** Standalone JSatInspector application, with source providers discovered through API services. */
module eu.dariolucia.jsatdecode.inspector {
    requires eu.dariolucia.jsatdecode.api;
    requires eu.dariolucia.jsatdecode.core;
    requires java.desktop;

    exports eu.dariolucia.jsatdecode.inspector;

    uses eu.dariolucia.jsatdecode.api.source.SampleSourceFactory;
    uses eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
    uses eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
    uses eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory;
    provides eu.dariolucia.jsatdecode.api.application.ApplicationLauncher
            with eu.dariolucia.jsatdecode.inspector.InspectorLauncher;
}
