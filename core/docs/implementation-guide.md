# Implementation guide

This guide describes the implemented components and the constraints for changing
them. See [architecture](architecture.md) for ownership and threading details and
the component documents for configuration and public contracts.

## Build and module structure

The repository targets Java 25. The root Maven reactor builds these modules in
dependency order:

| Module | Responsibility |
| --- | --- |
| `api` | Public contracts and reusable FFT, monitoring, tap and time utilities; no external dependencies |
| `source_file` | WAV, CF32 and CS16 source providers |
| `source_fmcomms2` | FMComms2/PlutoPlus source provider |
| `source_rtlsdr` | RTL-SDR source provider using a local or remote rtl_tcp server |
| `distribution_zmq` | SatDecode ZMQ output and frame recording providers |
| `distribution_jtdp` | TCP/JTDP output providers and shared listener registry |
| `core` | Runtime, synthetic outputs, monitoring UI and reusable spectrum/UI components |
| `inspector` | Standalone JSatInspector application, acquisition, analysis and IQ recording |
| `decoder_base` | Shared lifecycle, configuration, DSP and monitoring helpers for decoder implementations |
| `decoder_elektrol_ggak` | Elektro-L GGAK decoder |
| `decoder_hinode` | Hinode telemetry decoder |
| `integration_tests` | Cross-module source and distribution checks; no production artifact |
| `deployment` | Independent application archives, launchers and packaged-deployment checks |

Each source and distribution module depends only on API among JSatDecode modules. Core and
Inspector discover source factories through `ServiceLoader`; Inspector selects
and configures providers using their API property descriptors, with FMComms2 as
the default when available. Live properties use the optional runtime-update
capability on the management worker.
`decoder_base` depends on API and jradio 1.121. Mission decoders use API and the
shared decoder library; their runtime/desktop qualification tests also use core
and the source providers.
Mission DSP, framing, lock detectors and accounting remain in the decoder
modules. Core has no dependency on these modules. Factories are discovered
through `ServiceLoader`.

The eleven Java modules each contain a `module-info.java`; `deployment` and
`integration_tests` are Maven-only projects. JPMS names, exported packages, service declarations and
module-path development commands are documented in [Java modules](java-modules.md).

Run from the repository root:

~~~text
mvn verify
mvn -pl decoder_hinode -am verify
~~~

The first command builds and checks the complete reactor; the second selects
one decoder and its reactor dependencies. Separate JSatDecode and JSatInspector
ZIP and tar.gz archives are created in `deployment/target`. Select either alone
with `mvn -pl deployment -am -Pjsatdecode verify` or `-Pjsatinspector`.
Each archive supplies its application's launchers, module path and runtime
dependencies. See the [deployment guide](../../deployment/README.md).

API, core and integration tests use executable Java harnesses bound to Maven's test phase.
These cover API contracts, bounded observation, FFT utilities, file sources,
runtime behavior, native-source protocol handling, ZMQ clients, Swing models and
Inspector behavior. Desktop and recording-dependent runners require their
respective environments and inputs; use their component documentation when
running them directly. A build result does not establish live hardware behavior
or mission performance on recordings that were not used in that run.

RTL-SDR protocol/managed-process checks, runtime integration and Inspector
configuration checks use JUnit. JUnit deployment checks also verify the RTL-SDR
JAR, guide and CLI example, module dependencies and isolated provider discovery.
All RTL-SDR build checks use repository fixtures and local sockets without
hardware or installed native executables. `-DskipTests` skips these checks.

## Implementation constraints

- Source delivery and decoder DSP own the functional timing. UI, logging,
  analysis and transport work must not block or pace that path.
- Observations use bounded storage and best-effort snapshots with explicit loss
  accounting. Functional frame queues have an explicit overflow policy;
  `FAIL_RUNTIME` is the default.
- Public framework APIs use Java SE types. Source, decoder and monitoring
  contracts do not expose transport, hardware, jradio or Swing types.
- All public `timestampNanos` values are UTC epoch nanoseconds. `UtcTime`
  supplies the shared host-anchored timeline. Only durations and scheduling use
  monotonic time; transports preserve supplied UTC instants. See [time](time.md).
- Every decoder exposes the ten `DecoderStatusKeys` in descriptors and
  snapshots throughout its lifecycle. Unavailable measurements use `NaN` and
  unsupported lock detectors use `UNKNOWN`. Carrier, symbol and frame lock
  describe independent internal detectors. Output delivery/drop counters belong
  to runtime and distributors. See the
  [decoder implementation specification](decoder-implementation-specification.md).
- Processing uses blocks, primitive reusable buffers, bounded memory and
  explicit ownership. Public immutable blocks and snapshots retain their own
  storage; callbacks must not assume that caller arrays can be reused as shared
  mutable storage.
- Runtime owns configured components, stops acquisition before decoder flush,
  drains functional output, and closes each component once. Callbacks use
  nonblocking stop requests; management operations perform joins.
- Public and protected APIs document ownership, threading, time units and
  blocking behavior. Complex processing methods explain their state changes and
  numerical decisions.

## Sources, runtime and recording

### Implementing a source, decoder or distributor with pooled IQ

A source can opt in to `LeasedSampleSource` while retaining the legacy
`SampleSource` contract. Acquire within a fixed budget, initialize the complete
valid region through the writable lease, publish its offset and count, then
construct a `LeasedSampleBlock` and deliver it synchronously. The source owns
and closes both its block claim and its original lease on every path. A source
must report pool exhaustion as a failure under its existing failure policy,
not silently drop, wait indefinitely or allocate an unbounded fallback. Do not
retain a scoped write accessor after the callback or modify published storage.
Close the pool when acquisition ends; already retained consumer claims remain
valid until those consumers close them. Check the source's `leasedStatistics()`
on the management thread after its asynchronous consumers drain.

Decoders still implement `Decoder.accept(ComplexSampleBlock)`. A decoder may
also implement `LeasedDecoder.acceptLeased` to avoid the legacy adapter copy.
Use `block.withView` for synchronous processing; the callback view and its
accessors cannot escape or move to another thread. The caller owns the borrowed
block: never close it. If processing continues after return, retain a separate
claim before handoff and close it on completion, rejection, cancellation and
failure. Keep mutable filter, timing, FEC and tap scratch local to the decoder
instance and its serialized functional worker. See the normative
[decoder specification](decoder-implementation-specification.md#iq-block-ownership-and-scratch)
and the [migration guide for existing decoders](decoder-iq-migration-guide.md).

`FrameDistributor` implementations receive immutable `AnnotatedFrame` values,
not pooled source IQ. Queue those values within the documented bounds; preserve
the existing overflow, error and drain policy. Never capture a borrowed IQ view
in an output task. A new component that actually distributes IQ asynchronously
must define an explicit ownership handoff, retain its own block before enqueueing
and close it on every queue and worker exit path. Frame payloads and metadata
remain independently owned even after the source and its pool close.

The [architecture](architecture.md#data-ownership-and-time) documents the
individual pool budgets, size-class rounding, exceptional sizes and diagnostic
scope. Pool payload caps are not total-heap limits. Include slow-writer,
queue-full, source failure, EOF, cancellation, concurrent retain/close and
shutdown tests when changing an ownership path; verify all retained claims drain.

### Built-in sources and recording

CF32 and WAV sources share bounded float32 little-endian file streaming,
sample-range selection, repeat, optional realtime pacing and pull monitoring.
WAV accepts float32 stereo RIFF, extensible float and common RF64 recordings.
The CS16 source reads headerless little-endian signed 16-bit IQ and normalizes
components to floats by dividing by 32768.
File sources are one-shot and preserve recording indices while timestamps
continue across repeat passes. See [file sources](file-sources.md).

The FMComms2/PlutoPlus source implements TCP IIOD in Java SE. Setup validates
settings before acquisition; hardware configuration and buffer reads belong to
the source. Exactly one RF receiver supplies the public complex stream.
`source.fpga_decimation=1/2/4/8/16` selects native streaming decimation, with
capability/readback checks and no software fallback. See
[FMComms2 source](fmcomms2-source.md).

The `rtlsdr` provider connects to an `rtl_tcp` server, converts CU8 I/Q to
float32, supports leased blocks and applies live tuning/gain/ppm/AGC/bias
updates on its acquisition connection. Auto mode can manage a separately
installed local server process. Both application deployments include the
provider, while core and Inspector retain only test dependencies on its concrete
implementation. See the [RTL-SDR guide](../../source_rtlsdr/README.md) and
[configuration reference](configuration-reference.md#rtl-sdr-live-source).

`source.output_frequency_offset` applies a signed IQ rotation between source and
decoder. Zero or absence selects the direct path. Runtime consumes this setting
before source-factory validation, uses each block's output sample rate and
preserves phase, indices, timestamps and immutable ownership. Source-owned IQ
recording precedes translation. See [runtime](runtime.md).

FMComms2 CF32 recording uses a bounded source-owned queue and writer. Defaults
are disabled recording, `user.home`, a 64 MiB queued-IQ bound, 4 MiB serialization
batches and `STOP_RECORDING` failure handling. Configuration identity defaults
to the properties-file stem; `source.recording.name` overrides it. Acquisition
performs no recording filesystem work, and completion joins writer finalization.
See [IQ recording](iq-recording.md).

`--store` / `storage.folder` adds frame-file output alongside the selected live
distributor. It records length-prefixed topic, CBOR metadata and payload bodies
using bounded `FAIL_RUNTIME` queueing, management drain/flush and `CREATE_NEW`
file protection. See [frame recording](frame-recording.md).

The management caller drives `awaitCompletion`, including failure detection and
merged monitoring publication. `-v` / `logging.verbose` logs observed lock
changes and periodic metric tables from that caller. See [runtime](runtime.md)
for CLI precedence, lifecycle, callback and configuration contracts.

## Distribution and reusable subscriber

ZMQ publishers use SatDecode v1 frame, status and event envelopes. Frames have
three multipart parts; monitoring messages have two. Socket operations,
serialization and publication run on bounded-output workers, outside sample
delivery. PUB acceptance cannot establish downstream delivery. Generic monitoring
snapshots provide observation times, not per-metric last-change times. See
[ZMQ compatibility](zmq-compatibility.md).

The [ZMQ distribution interface](zmq-distribution-interface.md) defines the
complete client-facing contract. `distribution.zmq.client` exposes `ZmqClient`,
`ClientStatus`, `FrameKey`, `MonitoringKey` and `MonitoringMetricKey` through Java
SE callbacks. Callbacks receive complete envelopes, including nested metadata,
UTC nanoseconds, integer/floating values, binary arrays and explicit null.
Containers are unmodifiable; arrays belong to the caller and are never reused.

One daemon worker owns SUB sockets, monitors and serial callbacks. Connection
state, valid-message inactivity and receive rate are independent observations.
Callbacks return promptly and use `requestStop`; management close joins the
worker. The client retains bounded multipart input, rejects malformed CBOR or
schemas, and drains rejected multipart messages to preserve message boundaries.
It provides no application delivery queue, replay or acknowledgements.

## Monitoring UI and JSatInspector

The optional Swing UI reads monitoring and bounded taps on an observer worker.
The EDT consumes immutable models through a coalescing publication slot. FFT,
averaging, display reduction and constellation history run outside painting and
DSP. Missing observations and unavailable SNR remain explicit; the UI does not
infer decoder locks. Closing the monitoring window stops observation while
decoding continues. See [Swing UI](swing-ui.md),
[spectrum UI](spectrum-ui.md) and [constellation UI](constellation-ui.md).

JSatInspector is a separate application module, built with
`mvn -pl inspector -am verify`. Its direct entry point and the compatible first
launcher argument `--inspector` use the same application. It uses the source
registry, FFT utilities and spectrum
renderer with application-local software filtering/decimation. Its independent
writer offers headerless little-endian CF32 and normalized, saturated CS16.
Queue overflow ends recording while acquisition continues. Spectrum refresh and
waterfall cadence are independently configurable. See
[JSatInspector](jsatinspector.md).

Inspector RX buffers are measured in complex samples, with default 16384 and
bounds 1..1048576. FFT sizes extend through 131072. Its count-only PlutoPlus test
mode owns fresh sources and bounded preallocated read diagnostics; management
handles progress, cancellation, joins and post-run logging. Counts include reads
after T1 through the T2 evaluation read exactly once. Loss significance uses
`max(0.1% of expected samples, 2 ms at the configured rate)`. The explicit test
lists contain 120 combinations. See the Inspector and source documents for
measurement-boundary and native-rate constraints.
