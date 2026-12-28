# JSatInspector

JSatInspector is a standalone Swing spectrum analyser and complex-IQ recorder
for discovered sample-source providers, including PlutoPlus IIOD, RTL-SDR over
`rtl_tcp`, and WAV/CF32/CS16
recordings. Application code lives
in `eu.dariolucia.jsatdecode.inspector` in the independent `inspector` module. It constructs no decoder,
decoder runtime, distributor or JSatDecode monitoring session.

The toolbar's RX overflow indicator shows a detected receive FIFO overflow or
an IIOD-reported overrun for the current source session. It also indicates when
FIFO monitoring is active, unavailable, or has failed. FIFO monitoring is
optional; a clear indicator does not prove that no samples were lost. The
indicator is reset when connecting a new source.

The [Inspector deployment](../../deployment/README.md) includes JSatInspector
and all runtime dependencies. After extraction, launch `bin/jsatinspector.bat`
on Windows or `./bin/jsatinspector.sh` on Linux/macOS. Both scripts use the Java
module system and forward all supplied arguments, including `--help`. Java 25 or
later must be available through `JAVA_HOME` or `PATH`; Maven is not needed at
runtime. A graphical desktop is required to open the application; `--help`
also works without a display.

To build and run Inspector with its source providers from the repository root on
Windows with Java 25 or newer:

```text
mvn -pl inspector -am verify
java --module-path 'inspector/target/classes;inspector/target/test-dependencies' --module eu.dariolucia.jsatdecode.inspector/eu.dariolucia.jsatdecode.inspector.JSatInspector
java -cp 'inspector/target/classes;inspector/target/test-dependencies/*' eu.dariolucia.jsatdecode.inspector.JSatInspector --help
```

Use `:` as the path separator on Linux/macOS. JSatInspector is packaged in its
own JAR, using API and shared core UI/registry components. The core launcher's
`--inspector` selector still works when the Inspector provider is installed.
Appending `--help` works without a display. No additional native libraries are needed.

The collapsible right sidebar groups software decimation, source, FFT, waterfall
and storage controls.
The left side contains a spectrum and a horizontally aligned waterfall,
separated by a resizable divider. The Waterfall settings group sets its drawing rate.
Select a source while disconnected. Its advertised configuration properties
appear with provider-specific types, choices and help text (including defaults
and ranges). Edits are retained when switching sources within the window.
FMComms2 is the default when installed; otherwise the first available provider
is selected. A missing saved provider is reported and falls back to an available
one. No connection is offered when no source providers are installed.

Setup-only settings and source selection are locked while connected. Advertised
runtime properties remain editable; **Apply source changes** submits them on the
management worker. FMComms2 supports live tuning frequency, RF bandwidth and gain;
RTL-SDR supports live frequency, tuner gain mode/gain, ppm, digital AGC and bias tee;
file-source settings require reconnecting. Invalid requests are reported without
restarting the source. Hardware failures follow the provider's failure semantics.
FFT window type, rate, size,
relative-dB range, averaging and waterfall drawing rate change while receiving.
Storage can be started/stopped independently of reception. Disconnect and window
close finish accepted recording data before releasing their workers.

The separate **Software decimation** group applies to every source. Select its
factor while disconnected; it stays selected when switching between sources.
Reconnect to apply a changed factor, so spectrum, waterfall and recordings all
use the same effective sample rate.

## Signal discovery and channels

Signal discovery is off at startup; the candidate table is hidden while the
scanner is off. Connect a source and use **Start scanner**
in the sidebar to view spectral candidates and, optionally, their overlays.
Offsets are relative to the effective input centre in Hz. A candidate is a
thresholded energy region, not a verified transmitter or modulation. Its
reported width is a threshold extent, not a calibrated occupied bandwidth;
coarse regions are particularly sensitive to a busy or coloured spectrum.
The scanner samples short, separated windows and can miss bursts between them.
The table's detected/observed window counts describe tracker evidence since
the candidate appeared; they are not a continuous duty-cycle measurement.

**Sensitivity (dB above noise)** sits next to the scanner toggle and sets the
detection threshold above the local noise median directly; like the other
scanner settings it applies when no scanning or channel session is active and
is saved with the preferences. **Scanner settings...** is available while
neither scanning nor channel sessions are active. It sets an analysis FFT size,
input-sample hop, local
threshold, minimum bin width, persistence, missed-window hold and candidate
limit independently of the display FFT. A hop smaller than the FFT size
overlaps windows; smaller hops increase processing load and may increase
analysis drops. **Use automatic** restores the provider's rate-dependent
defaults. Explicit settings are saved with the other preferences and reused
on the next analysis session; the hop is a count of input samples and does not
automatically change if the source rate changes. A provider that does not
support explicit settings reports an error instead of ignoring them.
Optionally enter up to 16 suspect-frequency masks as `lower Hz, upper Hz, label`,
one per line, using offsets from the effective input centre. For example,
`-1000, 1000, DC area` marks candidates overlapping that interval as suspect.
They remain visible and selectable, and the original IQ is not changed. These
masks remove their bins from the detector's noise reference. If too little
unmasked reference remains, the status reports unreliable bins or an
unavailable coarse reference instead of treating them as proof of no signal.
The optional **Flag high input values** setting counts samples in each observed
FFT window whose absolute I or Q component reaches the chosen threshold. It is
off by default. Choose a threshold appropriate to the source scaling; a high
count is a possible clipping warning only when that level represents full scale.
Samples between scanner windows are not included.

Start the scanner first. Select candidate rows (or leave the table empty for a manual channel) with
**Open channel...**: a single dialog shows one editable row per candidate with
offset and full usable passband (include the sidebands of interest), and opens
the selected row. The UI manages a single channel: opening a new one replaces
the current one. The provider checks its filter and frequency-span constraints
and reports rejected requests. The channel details are shown on separate rows (identity, offset, passband,
channel rate, relative power, continuity generation and sampled occupancy) —
not evidence of signal identity or continuous source reception.
**Change channel...** modifies the open channel's offset, passband and rate-search
interval in one dialog. The open dialog offers the same rate-search fields: zero
selects the automatic limit, while explicit bounds must fit the channel passband
and output Nyquist. Changing the interval invalidates prior RF evidence; these
settings are currently session-only. A per-provider deadline (50–5000 ms,
default 750 ms) can also be set in both dialogs; a provider which times out
is disabled for the analysis session. The extracted spectrum appears in the sidebar, relative to the
channel centre; its dB values are uncalibrated. Its horizontal span is the requested
full passband, while the actual FFT-bin resolution still depends on the channel
sample rate. It waits for a complete window of non-transient samples. The channel plot keeps a minimum width and scrolls
horizontally, so it stays visible at any window width. Opening a channel (manual offset or a selected
candidate row) pauses the scanner — the **Start scanner** toggle is disabled
while a channel is active — and closing the last open channel resumes it if
it was running. Channels opened from the UI are never dropped automatically,
even if their signal disappears; they stay until explicitly stopped. Stopping
the scanner leaves the open channel running. A source update or disconnect
stops the analysis session and its channel.
**Reset selected channel** clears only that channel's filter and retained IQ,
increments its continuity generation and restarts its transient interval.

**Export selected channel...** explicitly writes the retained channel history
as little-endian CF32 and creates a `.json` sidecar with rate, relative offset,
input index, source-derived time, FIR delay and continuity generation. Existing
files are not overwritten. The history is bounded and may contain startup
transients identified in the metadata; this export is independent of the main
IQ recorder. **RF evidence (experimental)** displays bounded sampled measurements and tentative
modulation/rate alternatives for the open channel. These are not decoded bits or
validated waveform identities. The phase-step frequency plot displays measured
histogram bins, not a symbol constellation. A second plot shows measured phase-
and envelope-transition spectral power across the selected rate-search range;
markers indicate the highest-ranked observed peaks, not validated symbol rates. The phase-change correlation view shows 32 sampled
lags of the zero-padded linear correlation; peaks between displayed points may
be missed. **Export RF evidence...** saves the current window's
provenance and results as non-overwriting JSON. See the [RF feature notes](../../analysis/docs/phase2_rf_features.md)
for methods, limits and remaining Phase 2 work. Analysis drops are shown separately from source and recorder
diagnostics. See [analysis notes](../../analysis/README.md) for current limits.
If the source delivers blocks larger than 131072 complex samples, lower its
block size to enable analysis; those blocks are counted as analysis drops.
Hover over the analysis drop count for busy-lock, full-queue and budget/size
breakdowns and, when supported, accepted/processed blocks and IQ-ring usage;
providers that report only a total leave category counts at zero.

## Radio and sample rates

FMComms2 uses its existing unprefixed source settings: tuning frequency in integer
Hz, bandwidth and PHY sample rate in Hz, gain mode and manual gain, RX channel,
FIR options, buffer sizes, timeouts and optional source-owned recording. The URI
is `ip:host[:port]`; bracket IPv6 addresses. Its full descriptor ranges match
the [source parser](../../core/docs/fmcomms2-source.md). Inspector retains its initial 137.1 MHz,
3 Msps PHY, 2 MHz RF bandwidth, RX1 manual gain 40 dB, FIR Off and 16384 complex
sample RX buffer. Source/CLI defaults remain unchanged.

The adapter's existing FIR-Off mode requires a PHY rate of at least 2.084 MHz.
Legacy Inspector preferences for 500 ksps, 1 Msps and 2 Msps still acquire at
4 Msps and apply software division by 8, 4 or 2, including the former additional
decimation factor. The editor displays that equivalent PHY configuration and
total software factor. New configurations set PHY rate and optional hardware
FPGA decimation directly; Inspector software decimation offers 1, 2, 4, 8, 16,
32 and 64. Software division uses stateful cascaded 63-tap Blackman half-band filters;
there is no unfiltered sample dropping. FIR state and decimation phase survive
source block boundaries. Startup is causal with zero initial filter history;
the signal has the filters' group delay.

The effective complex sample rate and full plotted frequency span are:

```text
effective sample rate = source output sample rate / software decimation factor
frequency axis = tuning frequency - effective rate/2 ... tuning frequency + effective rate/2
```

The analog RF bandwidth is independently configured and can exceed the effective
digital passband. The effective rate appears in the controls and recording name.
For example, PHY 4 MHz with FPGA factor 1 and software factor 8 yields 500 ksps.
Explicit FPGA division still requires supporting firmware; software division
works independently of it.

To receive 2 Msps from a PlutoPlus that supports FPGA factor 8, disconnect and
set **PHY sample rate** to `16000000`, **FPGA decimation** to `8`, and
**Software decimation** to `1`. The effective rate should display 2 Msps, and
the radio sends 2 Msps over the network. A PHY rate of `2000000` with FIR Off
is below the source's supported FIR-Off minimum. For a software-decimated
alternative, use a 4 Msps PHY rate, FPGA factor 1 and software factor 2; that
option transfers 4 Msps from the radio before Inspector reduces it to 2 Msps.

File sources show file path, sample rate, segment limits, repeat, real-time pacing,
block capacity and center-frequency metadata. CF32/CS16 require a sample rate;
WAV uses the header unless an explicit matching rate is supplied. Inspector uses
the source's actual output rate and center metadata for analysis and recording.
Nonrepeating files complete normally and unlock source selection for the next run.

### RTL-SDR settings

Select **RTL-SDR via rtl_tcp** while disconnected. Both application deployments
include this provider. Configure `host` and `port` (defaults `127.0.0.1:1234`),
`frequency` in Hz, `sample_rate` in complex samples/s, `gain_mode` and `gain_db`.
The editor uses unprefixed provider keys; the CLI configuration file uses the
same keys with `source.` prepended. Defaults, ranges and all advanced fields
are listed in the [configuration reference](../../core/docs/configuration-reference.md#rtl-sdr-live-source).

Install `rtl_tcp` and the receiver's USB drivers separately. `server.mode=external`
connects to a running local or remote server. `server.mode=auto` can reuse or
launch a local loopback server; set `server.executable` when it is outside
`PATH`. Server fields, endpoint and sample rate require reconnecting. Frequency,
gain mode/gain, ppm, digital AGC and bias tee can be applied while connected.
The source stops only server processes it launched itself.

Inspector software decimation uses the configured RTL-SDR output rate, and its
CF32/CS16 recorder captures IQ after that software decimation. FMComms2's
`recording.*`, FIR, FPGA-decimation and PlutoPlus test controls do not apply.
`rtl_tcp` supplies no command readback, device timestamps or sample-loss counter;
requested tuning values and a clear overflow indicator cannot establish hardware
configuration or stream continuity. See the [source guide](../../source_rtlsdr/README.md)
for process setup, monitoring and tuner/bias-tee limitations.

## PlutoPlus test mode

With FMComms2 selected and disconnected, select **Test mode** below Connect to run
sample-delivery tests against the configured device URI. The progress dialog is modal, shows
the current parameters and phase, and provides Cancel. Other Inspector controls
are disabled until acquisition has stopped. Test samples are discarded; they
never reach the FFT, waterfall or a recording file. Normal Inspector settings
are retained for subsequent connections.

The test covers every combination of durations 5, 10, 30 and 60 seconds; rates
500 k, 1 M, 2 M, 3 M, 4 M and 5 M complex samples/s; and buffers of 4096, 65536,
131072, 262144 and 524288 complex samples. These explicit lists produce **120
runs** (4 × 6 × 5), about 57 minutes plus connection and diagnostic-log time.
Both Test mode buffers and the normal Inspector RX buffer control use complex samples.

Each run configures 2250 MHz, 5 MHz RF bandwidth and manual gain 50 dB. Rates
below 3 Msps use a 4 Msps PHY with native FPGA division by 8, 4 or 2 to obtain
500 ksps, 1 Msps or 2 Msps respectively. The actual network stream is measured;
there is no host-side decimation. Unsupported native division, configuration
errors, disconnects and missing reads are reported as failed runs.

STARTING discards two seconds after the first completed read. INITIALISING uses
the next read as T1, resets the counter and starts the requested interval. Reads
in COUNTING add their sample counts. Once the interval expires, EVALUATING uses
the next completion as T2 and adds that read's sample count exactly once. The
elapsed interval uses a monotonic clock; UTC timestamps identify read completions.
The T1 read is excluded, so the measured window contains every read completed
after T1 through and including T2. The table, CSV and diagnostic cumulative
counts use this same window for measured samples, average rate, dropped
percentage and estimated lost signal time.

After each run stops, the console receives its preallocated read diagnostic
log, including completion times, returned sample counts, read intervals and
cumulative delivery versus the expected rate. This reveals whether a pause is
followed by catch-up delivery or leaves a sustained deficit. Diagnostic capacity
exhaustion invalidates and stops that run instead of silently omitting reads.

The results dialog retains completed and failed runs, including partial results
after cancellation. It shows duration, rate, buffer size, effective duration,
expected and measured sample counts, measured rate, estimated dropped percentage
and estimated lost signal time. Significant deficits and errors appear in red;
the row status explains the assessment. Timing estimates do not establish which
device, driver or network component caused a deficit. A deficit is marked
significant when expected minus measured samples exceeds the larger of 0.1% of
the expected samples or 2 ms at the configured rate. The evaluation read is
already included in the measured count; no read-size allowance or additional
subtraction is applied to this deficit.
**Save CSV** exports the table through a file chooser, with confirmation before
replacing an existing file.

## Spectrum and waterfall

The application reuses `ComplexFft`, `Window`, `Spectrum`, `ExponentialAverager`,
`ComplexFloatRingBuffer`, `SpectrumFrame` and `SpectrumPanel`. Spectrum rendering
and frame construction are public reuse points. `SpectrumSettings` accepts powers of
two up to 131072. Inspector offers sizes 1024..131072, rates 0.5..30 Hz, and the
existing RECTANGULAR, HANN, HAMMING and BLACKMAN windows.

Hover over the spectrum or a populated waterfall row to see the absolute
frequency in MHz and signed offset from its center frequency in kHz. The readout
follows the cursor position and plot width; waterfall history retains each row's
frequency axis.

The manual min/max dB values also set the waterfall color scale. Values are
uncalibrated relative FFT-bin power: no dBm, FFT-size/window-gain or bandwidth
normalization is implied. None/Low/Medium/High/Highest averaging use linear-power
EMA weights 1, 1/2, 1/4, 1/8 and 1/16 respectively. Changing analysis parameters
resets the analysis history. Partial snapshots never become zero-padded FFTs.

One FFT worker owns its plans, reusable scratch and averaging. The source
callback publishes only bounded primitive latest-sample observations; it performs
no FFT or Swing work. Spectrum publication is coalesced to the latest immutable
frame, with at most 4096 reduced columns. The Waterfall group selects an integer
1..15 lines per second, default 4, independently of the spectrum update rate.
The waterfall adds newly processed rows at that cadence, without catch-up bursts
or repeated idle rows. Its pending queue and raster history are bounded (64 and
1024 rows). Its time axis uses the visible rows' observation timestamps, including
history drawn at different rates. The waterfall is independent of recording; dropping an overloaded
display update does not drop recorded samples. Snapshot contention/display
overruns are logged.

## IQ recording and loss reporting

The storage settings offer CF32 (default) and CS16. Both contain headerless
little-endian `I0,Q0,I1,Q1,...` **after** Inspector's filtering/decimation. CF32
stores IEEE float32 components, eight bytes per complex sample, preserving raw
float bits. CS16 stores signed 16-bit components, four bytes per complex sample:
each normalized float component is rounded after multiplication by 32768 and
saturated to -32768..32767. NaN becomes zero; infinities saturate to the matching
limit. Use the effective sample rate when replaying with an application supporting
the selected format; JSatDecode's `cf32` source supports CF32. No decoder
transformations are applied. The format is fixed for each recording.

```text
<actual center frequency Hz>_<effective samples/s>_<manual gain>_<UTC start>.<cf32|cs16>
137100000_500000_40_20261103T200000.cf32
137100000_500000_40_20261103T200000.cs16
```

The UTC start instant is captured once when recording starts and formatted as
`uuuuMMdd'T'HHmmss`: whole seconds, without fractional digits or a timezone suffix.
The remaining filename pattern is the same for both formats. The actual LO
readback comes from the existing source's monitoring data. Directories are
created as needed and `CREATE_NEW` protects existing files, including recordings
started in the same second with the same metadata and format.
Unknown file-source center frequency and gain use zero; fractional source rates
and gains retain decimal values in filenames. Runtime edits do not split or
rename an active recording, whose filename describes its starting settings.

Recording retains immutable float sample-block references in a bounded SPSC queue
(up to 64 MiB of retained float IQ and 65536 references), independently of the
selected file format. One independent writer serializes to a reusable 1 MiB
direct buffer. The acquisition callback does not perform disk I/O, serialization,
blocking queue insertion or console logging. Starting a file
opens it before publishing the recorder to acquisition. Stopping atomically
closes its submission gate and drains every accepted block, including an offer
concurrent with stop. Reception continues during storage setup and finalization.

Normal recordings preserve all accepted sample counts and order, with the chosen
format's representation. No finite buffer can guarantee losslessness if the
disk is indefinitely slower than the input. A full queue or disk error explicitly
stops that recording, logs the
failure, identifies the file as incomplete in the window, and leaves reception
running. A queue-overflow recording preserves its accepted contiguous prefix;
a partial failed write is truncated to a complete complex sample (eight bytes
for CF32, four for CS16) when the channel permits it. Window close may wait for
an operating-system write to return.

Management polling reports source failures, index discontinuities and all
IIOD-reported overruns to the console. The existing legacy IIOD protocol has no
hardware sample timestamps or comprehensive FIFO loss counter; hidden device or
kernel drops cannot be proven absent. Live PlutoPlus throughput and disk soak
qualification remain hardware-dependent. See [source limits](../../core/docs/fmcomms2-source.md).

## Saved settings and checks

On normal window exit, all settings (including storage format and waterfall
lines per second), sidebar visibility and window dimensions are stored in
`%APPDATA%/JSatInspector/settings.properties` on Windows, or
`~/.jsatinspector/settings.properties` elsewhere (also the Windows fallback when
APPDATA is unavailable). Writes replace the file atomically where supported.
Selected generic source settings use `source.id`, `source.software_decimation`
and `source.property.<existing key>`. Existing preferences without these keys
retain their previous FMComms2 behavior and defaults. Legacy fields remain valid.
The legacy RX buffer is saved as `rx_buffer_samples`. Older preferences containing only
`rx_buffer_bytes` are converted by dividing by four, preserving their receive
capacity; the sample-based key takes precedence when both keys exist.
Missing/invalid files restore defaults with a console diagnostic. Startup always
leaves connection and recording off. The JVM shutdown hook also joins acquisition
and storage and saves the last submitted valid settings on orderly termination.

Maven runs `SourceConfigurationTest`, `InspectorSettingsTest`, `InspectorReceiverTest`, `IqRecorderTest`
and `InspectorAnalysisTest` in the Inspector module. They cover
preferences, all rate/decimation combinations, streaming anti-alias filtering,
real loopback IIOD recording in both formats, exact binary data, bounded overload/disk
faults, concurrent stop/drain, maximum FFTs, averaging, cadence and Java2D rendering.
`InspectorWindowDesktopTest` is an opt-in desktop layout/control check; it uses
synthetic spectra and stub actions without connecting to a radio.
It also checks source switching, preserved drafts and runtime versus setup control
availability. Provider integration tests cover live IIOD updates with a local peer.
`InspectorApplicationDesktopTest` additionally verifies the actual launch/exit
and preferences lifecycle in a child JVM with isolated home/AppData directories.
Run `mvn -pl inspector -am verify` from the repository root for automated Inspector checks.
Desktop test runners require a graphical desktop; live reception and storage
measurements require a PlutoPlus and a suitable output device.

# FFT averaging domain

The FFT settings include a separate averaging-domain selector. `Linear power`
is the default and averages power before conversion to dB; `dB power (SatDump-like)`
converts each observation to dB first. The existing averaging
strength and FFT window remain unchanged. Changing the domain resets only FFT
averaging history, without reconnecting the source or interrupting recording.
The preference is stored as `fft_averaging_domain=LINEAR_POWER` or `DB_POWER`;
older preferences default to `LINEAR_POWER`. This matches SatDump's smoothing
order, not its window or absolute FFT scaling.

When a rate provider skips a scheduled analysis window, its plots may retain
and label the previous measured curve with its original input sample. Held
plots are cleared on a channel, generation or configuration change or when
sample ordering is invalid. The RF evidence export contains the current
snapshot only and does not include held plot data.

Additional rate views show immediate and smoothed frequency-transition spectra,
smoothed transition correlation, and the conditional conjugate-cyclic spectrum.
Each view identifies held observations by their original sample index during
its provider's scheduled skips and clears them on channel, generation or
configuration changes. Candidate frequencies, derived alternatives and their
applicability warnings are listed in RF evidence and exported with the current
snapshot. A conditional cyclic peak is not confirmation of a symbol rate.

RF evidence starts with a concise ranked list of rate hypotheses, observed
feature/method support, possible half/double interpretations and recurrence
across recent observed windows. The detailed feature measurements remain below
it. A scheduled skip keeps the last list visibly labelled with its source
sample; closing or changing the channel or configuration clears it. These are
practical starting points for analysing an unknown signal: a harmonic or a
transient may rank ahead of its symbol rate, and the ranked list is not a
calibrated probability or a decoder result.

The RF evidence text begins with ranked modulation hypotheses and the reason
for each, followed by ranked rate candidates and detailed measurements. These
are current-window initial assessments for an analyst; broad or competing
families can remain plausible until later demodulation or capture analysis.
When combined modulation evidence is unavailable, the display can fall back
to the basic modulation observations and labels that fallback.

The selected-channel evidence panel includes a **Noise and interference**
summary. The in-band excess/noise value is conditional on a flat Gaussian,
noise-dominated reference; it is marked suspect for low contrast, multiple
strong lines, section-level disagreement or a possible impulse/burst. Multiple strong spectral lines are an
investigative indication, not proof of interference. Expand the measurement
list for the numerical section spread, line offsets and temporal power ratio.
A passed check does not establish a correct SNR or exclude overlap, particularly
when a signal fills the analysis band.

The channel evidence includes tentative steady-activity and fade indications,
plus leading-modulation recurrence and data-quality cautions. The channel
spectrum's peak and sideband-region labels show the feature sample index; the
live spectrum frame can be newer. Dotted lines in correlation plots mark an
observed candidate lag, even if it lies between the reduced display points.

An open channel also offers **Assisted demodulation snapshot** for supported
ServiceLoader providers. This runs a fresh bounded trial on recent retained IQ;
you supply the family, symbol rate, frequency/phase, symbol timing and scaling.
The resulting bits are tentative and may be exported with symbol and soft-metric
metadata. This does not start a continuous decoder or establish lock. See
`analysis/docs/phase3_demodulation.md` for supported profiles and limitations.
