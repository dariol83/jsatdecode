/** HackRF One/Pro receive-only source provider using the Java Foreign Function & Memory API. */
module eu.dariolucia.jsatdecode.source.hackrf {
    requires transitive eu.dariolucia.jsatdecode.api;
    exports eu.dariolucia.jsatdecode.source.hackrf;
    provides eu.dariolucia.jsatdecode.api.source.SampleSourceFactory
            with eu.dariolucia.jsatdecode.source.hackrf.HackrfSourceFactory;
}
