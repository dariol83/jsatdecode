/** Pure Java rtl_tcp source provider (external USB server required). */
module eu.dariolucia.jsatdecode.source.rtlsdr {
    requires transitive eu.dariolucia.jsatdecode.api;
    exports eu.dariolucia.jsatdecode.source.rtlsdr;
    provides eu.dariolucia.jsatdecode.api.source.SampleSourceFactory
            with eu.dariolucia.jsatdecode.source.rtlsdr.RtlTcpSourceFactory;
}
