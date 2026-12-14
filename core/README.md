# JSatDecode core

The Java 25 core module provides runtime management, monitoring,
the optional Swing decoder window and shared spectrum/UI components used by
the independent [JSatInspector module](../inspector/README.md).
Public contracts and reusable spectrum utilities are in the independent
[API module](../api/README.md), which core re-exports. Java packages use
`eu.dariolucia.jsatdecode`. Its JPMS name is
`eu.dariolucia.jsatdecode.core`; the main JAR contains `module-info.class`.

## Sources, decoders and outputs

File acquisition supports WAV, CF32 and CS16 recordings with sample ranges,
repeat and optional real-time pacing. The `fmcomms2` source acquires normalized
IQ from a PlutoPlus/FMComms2 IIOD TCP server using Java sockets and XML parsing.
FMComms2 supports RF configuration, receiver selection and native FPGA decimation
where exposed by the device. The `rtlsdr` source acquires from a local or remote
`rtl_tcp` server and can manage a separately installed local server process.
These providers are in the independent `source_file`, `source_fmcomms2` and
`source_rtlsdr` modules, discovered through the source factory service.
See [file sources](docs/file-sources.md), [FMComms2 source](docs/fmcomms2-source.md)
and [RTL-SDR source](../source_rtlsdr/README.md).

The built-in `dummy` decoder emits raw-IQ integration records. Mission decoders
are separate Maven modules: [Elektro-L GGAK](../decoder_elektrol_ggak/README.md)
and [Hinode](../decoder_hinode/README.md). The
[shared decoder library](../decoder_base/README.md) provides common lifecycle,
configuration, DC blocking and monitoring support. Factories are discovered
through `ServiceLoader`; include mission JARs and their dependencies on the
module path or classpath to make them available.

Frame and monitoring outputs include synthetic consumers, SatDecode v1 ZMQ and
TCP/JTDP publishers. The [ZMQ](../distribution_zmq/README.md) and
[JTDP](../distribution_jtdp/README.md) providers are discovered independently.
`--store <folder>` adds decoded-frame recording alongside configured
outputs; see [frame recording](docs/frame-recording.md). FMComms2 can also record
source IQ with `source.recording.enabled=true`; the default destination is
Java's `user.home`. See [IQ recording](docs/iq-recording.md).

`source.output_frequency_offset` shifts source IQ by a signed frequency in Hz
before decoder processing. `-v` logs independent carrier/symbol/frame lock changes
and complete monitoring snapshots. See [runtime and CLI](docs/runtime.md).

All public timestamps use [UTC epoch nanoseconds](docs/time.md). Decoder authors
must follow the [decoder implementation specification](docs/decoder-implementation-specification.md),
including the ten mandatory `DecoderStatusKeys` metrics and unavailable-value rules.

## Build and run

Use JDK 25 or later and Maven. From the repository root:

```text
mvn verify
mvn -pl core -am verify
```

The full reactor produces separate [application deployments](../deployment/README.md)
in `deployment/target`. JSatDecode contains the runtime, both mission decoders
and providers; JSatInspector contains the application, API, core and source
providers. Extract the desired archive and use its `bin/jsatdecoder.bat` /
`bin/jsatdecoder.sh` or `bin/jsatinspector.bat` / `bin/jsatinspector.sh`.
These launchers use Java's module system and require Java 25 or later from
`JAVA_HOME` or `PATH`.

For core development, Maven copies dependencies to `core/target/test-dependencies`.
From the repository root on Windows:

```powershell
java -cp 'core/target/classes;core/target/test-dependencies/*' eu.dariolucia.jsatdecode.MainLauncher --help
java -cp 'core/target/classes;core/target/test-dependencies/*' eu.dariolucia.jsatdecode.MainLauncher --ui-demo
java -cp 'core/target/classes;core/target/test-dependencies/*' eu.dariolucia.jsatdecode.MainLauncher --config core/examples/dummy.properties --set source.file=C:/recordings/input.cf32 --headless -v
```

Use `:` instead of `;` as the classpath separator on Linux/macOS. The same core
JAR supports the module path and classpath and declares `MainLauncher` as its
main entry point; its dependencies are separate JARs. See
[Java modules](docs/java-modules.md) for module-path commands, exported packages
and service declarations.

Build and launch Inspector separately with `mvn -pl inspector -am verify` and
the commands in its [application guide](../inspector/docs/jsatinspector.md).
`MainLauncher --inspector` remains supported when the Inspector JAR is installed
on the same module path or classpath, through its optional application service.

Maven's Exec plugin runs self-contained API and core test harnesses. The full
reactor also runs source and distribution integration tests, including IIOD acquisition and recording.
These cover file sources, runtime, verbose logging, the ZMQ client, Swing
monitoring and Inspector. Failed
checks fail the build without requiring `-ea`; Surefire runs the JUnit tests
separately. Desktop and external-recording checks are opt-in; see the
[implementation guide](docs/implementation-guide.md) and the relevant module docs.

## Documentation

- [Source and distribution configuration reference](docs/configuration-reference.md) - All keys, defaults and ranges; recording frequency offset first
- [Framework specification](specs/JSatDecode_Specification.md)
- [Architecture and API contracts](docs/architecture.md)
- [Implementation guide](docs/implementation-guide.md)
- [Java modules and service providers](docs/java-modules.md)
- [Decoder implementation specification](docs/decoder-implementation-specification.md)
- [Runtime, CLI and output configuration](docs/runtime.md)
- [File-source formats and lifecycle](docs/file-sources.md)
- [FMComms2/PlutoPlus acquisition](docs/fmcomms2-source.md)
- [RTL-SDR acquisition and managed rtl_tcp setup](../source_rtlsdr/README.md)
- [Source IQ recording](docs/iq-recording.md)
- [Decoded-frame recording](docs/frame-recording.md)
- [ZMQ publisher configuration and mapping](docs/zmq-compatibility.md)
- [ZMQ client interface and Java client](docs/zmq-distribution-interface.md)
- [FFT and spectrum utilities](docs/spectrum.md)
- [Swing monitoring](docs/swing-ui.md)
- [RF/baseband spectra](docs/spectrum-ui.md)
- [Constellation display](docs/constellation-ui.md)
- [JSatInspector](docs/jsatinspector.md)
- [UTC time contract](docs/time.md)
