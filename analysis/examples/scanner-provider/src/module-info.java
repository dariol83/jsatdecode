/** Example metadata-only scanner provider, separate from the application. */
module example.scanner {
    requires eu.dariolucia.jsatdecode.api;
    provides eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory
            with example.scanner.MetadataScannerFactory;
}
