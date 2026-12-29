# Phase 3 demodulation — assisted snapshot and streaming foundation

The initial Phase 3 implementation described below is extended in the later
continuation sections; Phase 3 is not yet complete. A ServiceLoader `SignalDemodulatorFactory` contract describes
provider identity and supported families. Independent trial objects accept
bounded blocks of up to 65,536 complex samples, retain their own state, return
immutable, bounded symbol lists and release resources on close. The standard
provider is registered on both the classpath and Java module path.

## Assisted fixed-parameter provider

`jsatdecode.demod.assisted_strobe` supports BPSK, QPSK, OQPSK (Q delayed by
half a symbol), 8-PSK, OOK, binary FSK, fixed-profile 4-FSK, full-response MSK and square 16-QAM. These are exploratory,
fixed-parameter trials; they **do not** perform carrier or timing acquisition,
matched filtering, equalisation or lock assessment. They must not be used to
claim a valid bitstream or frame lock. GMSK and residual-carrier PM/subcarrier recovery are not implemented by this provider; requesting them
throws `UnsupportedOperationException`. Other providers can advertise their own
families and mapping.

All frequencies are Hz, timing offset is in channel samples from the first
valid sample of the trial, and phase is radians at that sample. The user supplies
symbol rate, carrier offset, carrier phase, timing, amplitude scaling and OOK
threshold. Carrier rotation is phase-continuous within a contiguous trial;
linear interpolation obtains symbol strobes. The initial strobe at exactly
zero is skipped because interpolation requires a previous sample. OQPSK samples
I at the configured strobe and Q half a symbol later; the reported position is
that of I. FSK uses the local adjacent-sample phase increment and is not an
integrating, matched or optimal FSK detector. The scale for 16-QAM is one
constellation step, giving normalised levels ±1 and ±3; its decision order is
I sign, I inner/outer, Q sign, Q inner/outer, with positive and inner as zero.
BPSK uses I; QPSK/OQPSK use I then Q; OOK is zero for off; negative frequency
is zero for binary FSK. Per-symbol decision metrics are **uncalibrated** signed
values, positive favours bit 0; a zero metric is tied and the hard display
chooses zero. A symbol can carry one to eight ordered soft metrics so external
higher-order demodulators are not constrained to the initial profiles. They are not LLRs.

Each symbol carries a long input-sample index and fractional input-sample offset
for the channel output emission, so large indexes do not lose integer
precision. The result also reports channel decimation and FIR delay in input
samples; subtract that delay for the nominal filter-centre input position.
OQPSK's Q strobe is half a symbol after the reported I position. No timestamp or
valid/locked interval is inferred. A generation change, missing block, channel
rate/decimation or filter-delay change, initial transient, explicit reset or
invalid IQ resets internal state; overlapping blocks are rejected without
advancing it. Callers must dedicate a trial to one channel and forward only its
ordered samples. A source-rate mismatch returns `UNSUPPORTED` rather than
silently changing the configuration. The result is `ACQUIRING`, `TENTATIVE`,
`OVERLAP`, `UNSUPPORTED` or `INVALID`; none means confirmed lock or decode.

Inspector offers **Assisted demodulation snapshot** on an open channel. It asks
for the provider/family and all assisted parameters, then runs a fresh trial
on at most the last 65,536 retained channel samples on the management worker.
It is not a continuous receiver and does not change acquisition or recording.
The result plots a bounded subsample of the actual tentative symbol I/Q, shows
candidate bits and can export a non-overwriting JSON document
with the provider explanation/mapping, parameters, sample positions,
normalised symbol coordinates, raw soft metrics, hard signs and counts. A
snapshot can start at any point in a symbol and the user-provided timing/phase
must correspond to its first valid sample.

## Remaining Phase 3 implementation

Automatic candidate construction, budgeted trial scheduling, continuous
channel-stream subscription and cancellation, retry/pruning, carrier and timing
recovery, filtering/AGC, independent lock quality and stage plots are not yet
implemented. Residual-carrier telemetry, applicable GFSK/MSK/GMSK and other
mandatory waveform profiles need their own validated providers. Assisted
fixed-strobe tests do not satisfy the automatic or recovery quality gates.
Capture/hardware and controlled performance qualification remain open.

## Coarse PSK carrier acquisition

The ServiceLoader provider `jsatdecode.demod.coarse_psk` supports BPSK and
QPSK. On an initial block of at least 1,024 valid samples it takes the largest
power-of-two prefix up to 8,192 samples, finds the dominant FFT line after
raising IQ to the second or fourth power, and selects the frequency branch
nearest the supplied carrier-offset prior. It refines the FFT-bin frequency
from the phase difference between two non-overlapping power moments, provided
the correction stays within half a transformed-frequency bin. It then estimates phase from the
corresponding power moment and runs the fixed-strobe provider with the supplied
symbol rate and timing. A line must contain at least 2% of transformed power;
otherwise no symbols are returned. This is a heuristic, not a noise-calibrated
lock detector. M-fold frequency and phase ambiguity, FFT resolution, shaped
signals, noise, interference and unequal moments across the two halves may bias the refinement or make the result wrong. Carrier and timing
are not tracked after acquisition; changes, gaps, resets and invalid samples
cause a fresh acquisition. Blocks shorter than 1,024 samples do not acquire and
are not buffered. In Inspector select the coarse provider explicitly; the
carrier-offset field is a branch prior, not an asserted true carrier value.

## Experimental PSK timing grid

The separately selectable `jsatdecode.demod.timing_psk` provider adds a bounded
integer timing-grid search to coarse BPSK/QPSK carrier acquisition. It requires
an assisted symbol rate yielding an integer 2–64 channel samples/symbol. For
each possible block boundary it compares the mean squared magnitude of
carrier-corrected rectangular symbol integrals and selects the centre of the
best boundary. The timing field is ignored for this provider. Unsupported
sample-rate ratios return `UNSUPPORTED` with no symbols. This is a fixed,
one-time estimate, intended for approximately rectangular symbols; it does not
track timing drift or establish timing lock. Constant signals, pulse shaping,
noise and interference can produce misleading or ambiguous maxima.

## Bounded streaming trial runner

`DemodulationTrialRunner` is a reusable, single-channel worker for up to four
independent provider trials. The caller creates trials from factories on its
management thread and offers immutable channel blocks of at most 65,536
samples through a two-block nonblocking queue. One daemon worker serially
feeds the trials; a four-event queue holds results or isolated provider
failures. Input and output queue rejections have separate counters. The caller
must poll results and must preserve true source indices when blocks are lost.

The runner rejects overlapping input per trial, resets a trial before a gap,
generation, sample-rate, decimation, filter-delay or transient change, and
verifies each returned provider ID, family and generation. A newer generation
invalidates queued or in-flight results from older generations; an older
generation offered later is rejected. Create a new runner when changing the
channel identity. Cancellation removes queued results and requests provider
closure on the worker. A provider exception disables that trial without
stopping the others. The worker may still be occupied by an uncooperative
provider: cancellation and close cannot forcibly stop arbitrary Java code, and
each call has a configurable 50–5000 ms deadline (default 750 ms). A timed-out
trial is disabled; its executor is interrupted and its close is queued behind
the call, never concurrently with it. Other trials can continue. To bound
uncooperative threads, adding a new trial is refused while a timed-out or
closing provider has not terminated. Java cannot forcibly stop such code.

This runner initially provided standalone infrastructure. The later continuation
section describes the Inspector connection. Lock reporting, continuous plots
and live-resource qualification remain open.

## Trial planning, carrier tracking and 8-PSK continuation

`DemodulationTrialPlanner` proposes at most four candidates from observed
same-window combined rates and ranked modulation families. It uses the peak as
a tentative carrier prior and explicit default amplitude/timing; no rate or
family is validated. It selects only advertised providers, preferring the
integer-grid PSK provider when applicable. It does not start trials, consume live
updates, retry or prune; caller must check snapshot provenance and organise
execution. Unsupported/missing observations are not negative evidence.

`jsatdecode.demod.tracking_psk` is a separate BPSK/QPSK decision-directed
carrier-loop trial with fixed phase gain 0.01 and frequency gain 0.000025 per
sample, frequency correction clamped to ±0.05 rad/sample. The user supplies
symbol rate, approximate carrier offset and timing. It retains loop state across
contiguous blocks, resets on discontinuity and reports tentative symbols only;
timing tracking, lock assessment, loop tuning and strong-noise qualification
are not implemented. The assisted-strobe provider also offers 8-PSK, with
unit-circle Gray phase index bits MSB first. Its geometry-based signed metrics
are uncalibrated. Additional demodulators, continuous Inspector integration,
full automatic scheduling, and synthetic, capture and hardware qualification
remain open.

## Automatic trial controller and assisted MSK continuation

`AutomaticDemodulationTrials` is a management-thread component that combines
feature-based planning with the bounded runner for a single explicit channel.
It constructs up to four trials from fresh same-channel snapshots and accepts
ordered channel blocks separately. A configuration revision, generation or
sample-rate change cancels the existing trials and invalidates queued and
in-flight work; blocks from a different generation or rate are rejected.
Callers must preserve source indices and call `poll`; input and output drop
counters remain visible. Missing evidence does not reject running trials.
Provider failures and invalid/unsupported outputs remove a trial; a later
snapshot may retry the same plan at most twice per epoch. Memory is limited to
64 distinct attempted plans per epoch. There is no quality-based pruning or
automatic refinement yet. Construction failures are exposed on the controller;
failed output events may be lost when the bounded output queue is full. The later continuation section describes Inspector integration through rolling
channel history.
Planner candidates are ordered across modulation families for each rate, and
can use another advertised provider when a built-in preference is unavailable.
The planner still requires feature names and rate candidates it understands.
Descriptor discovery and planning run on the caller's management thread and
must only be used with trusted, bounded provider descriptors.

Runner construction and descriptor calls made by `add` now have the configured
per-call deadline as do processing and reset. A construction that ignores
interruption prevents additional admission until it terminates; a trial returned
late is closed on its construction thread. Arbitrary Java provider code cannot
be forcibly stopped. Provider discovery in the planner/controller is not
covered by that deadline, nor is the caller's use of a provider descriptor.

The assisted provider accepts the `MSK` family as a noncoherent adjacent-sample
frequency discriminator with user-supplied carrier offset and timing. It assumes
full-response, rectangular-frequency continuous-phase MSK; it does not validate
modulation index, track timing/carrier, integrate over symbols or support GMSK.
Its signed metrics and bit mapping are identical to the binary FSK profile.
A deterministic noiseless continuous-phase fixture tested 16,384 random bits
at 8 samples/symbol over four blocks with zero sign errors, using known timing
and CFO. This narrow reference is not Phase 3 qualification and says nothing
about fading, Gaussian shaping, drift or noise performance.

Verification in this environment: the changed Java sources compiled with JDK 25;
two new tests plus the synthetic MSK test and five existing Phase 3 regression
methods passed using a small local assertion harness. The Maven test command
could not resolve Maven Central dependencies, so the complete Maven reactor and
JUnit suite have not been run here. Hardware/capture and all P3 quality gates
remain open, including recovery, lock metrics, live UI integration and broader
reference fixtures.

## Live Inspector trials, Gardner timing and 4-FSK continuation

Inspector now offers **Start automatic trials** and **Stop automatic trials**
for the selected channel. The optional `AutomaticTrialFactory` service keeps
Inspector independent of the analysis implementation; the standard analysis
module registers the service for classpath and module-path discovery. The
management worker polls the selected channel's rolling history and the latest
matching RF evidence at its normal 250 ms monitoring cadence. It strips already
consumed samples, keeps source indices and FIR provenance, limits each handoff to
65,536 samples, counts history samples missed between polls, and preserves gaps
when history or the bounded runner queue drops data. The runner resets trials
at such gaps. Starting, stopping, channel removal and scanner shutdown release
the session. Results are shown as bounded text with tentative status and drop
counts. A later continuation adds a live constellation and latest-block export;
the history poll remains different from a dedicated lossless stream subscription. Fast channels can routinely exceed the
retained/pollable history or processing budget; check the counters. RF evidence
is available for the channel currently monitored in Inspector; selecting another
channel can leave the trial waiting for matching evidence. Never infer a frame
or protocol lock from these outputs.

The controller prunes a trial only after 4,096 emitted symbols with mean
normalised I/Q energy below 1e-12. This intentionally narrow criterion is an
inconclusive insufficient-energy/fade indication, not a decoded-signal verdict.
The existing two-attempt per-plan budget still applies on fresh evidence. No
ranking, relative-EVM pruning, minimum dwell by elapsed time, burst-aware lock
assessment or validated noise/interferer rejection is implemented. Pruning
observes emitted results, so dropped result events can delay it.

`jsatdecode.demod.gardner_psk` supports BPSK/QPSK with assisted carrier,
initial timing and rate, 4–64 channel samples/symbol and linear interpolation.
It uses a normalised early/mid/late Gardner detector, a fixed proportional
coefficient 0.04 samples and integral coefficient 0.0001 samples per symbol,
with the period clamped to ±2% of its configured value. It preserves state
across blocks, resets after discontinuities, and reports tentative symbols and
fractional source positions. It does not acquire or track carrier, apply a
matched filter, estimate independent lock, or account for all pulse shapes.
The automatic planner prefers it for noninteger PSK samples/symbol where
available; integer ratios continue to prefer the existing coarse timing-grid
provider. A deterministic rectangular BPSK fixture with actual period 8.008
versus nominal 8 samples/symbol ran for 180,000 samples: after the first
16,000 samples, more than 20,000 symbols were scored, with no cycle slips,
fewer than 100 bit errors and mean timing error under 0.2 symbol. A QPSK test
checks exact block-partition invariance and reset after a gap. These are narrow
synthetic tests, not evidence of general convergence or qualification.

The assisted provider additionally accepts full-response 4-FSK with fixed
levels −3, −1, +1, +3 times Rs/4, using the adjacent-sample discriminator,
known CFO and timing, and Gray mapping 00, 01, 11, 10. Decision metrics are
uncalibrated and shaped, different-deviation or fading signals are not
qualified. A noiseless continuous-phase synthetic fixture scored 16,384
symbols over four blocks with zero symbol errors.

Verification: JDK 25 compiled the complete API, core, analysis and Inspector
modules on the module path. Focused synthetic methods were exercised with a
small local assertion harness, including existing PSK tracking/deadline cases,
MSK and 4-FSK, low-energy pruning, timing drift/partitioning, rolling-history
overlap/gap handling and the live evidence-to-tentative-symbol path. Maven
reactor/JUnit execution was attempted but could not resolve Maven Central in
this environment. UI interaction, real captures, sustained load, broad
noise/fading/clock-offset cases and the remaining Phase 3 quality gates still
require qualification. In particular this work does not implement residual
carrier PM/subcarrier recovery, GMSK, carrier recovery for the Gardner provider,
or a general quality-ranked trial scheduler.

## Combined carrier/timing tracking and live output continuation

`jsatdecode.demod.gardner_costas_psk` adds an independent BPSK/QPSK trial
combining the preceding fractional Gardner timing loop with an amplitude-normalised,
decision-directed carrier loop. Configuration supplies the initial carrier
prior, symbol rate and initial timing; this is not a blind wide-range carrier
acquirer. The carrier loop updates every channel sample with phase gain 0.01,
frequency gain 0.000025 and frequency-correction clamp ±0.05 rad/sample.
Carrier phase and frequency, timing phase and period all persist across
contiguous blocks and reset at gaps, transients, generation/format changes or
explicit reset. The output explains the estimated carrier correction and timing
period. Phase ambiguity remains (180° BPSK, 90° QPSK). It makes no carrier,
timing or frame-lock claim and has no matched filter, AGC, calibrated soft LLR,
cycle-slip detector, lock-loss metric or interference qualification. Noise-only
signals may still produce tentative symbol output.

For fractional PSK samples/symbol the automatic planner prefers the new
provider when advertised, falling back to fixed-carrier Gardner. For integer
ratios it keeps the coarse timing-grid trial and, if a slot remains in the
four-trial budget, proposes a separate combined tracking trial. The latter
still starts from the feature peak and the default timing, rather than inheriting
the coarse trial's estimates. Other family/rate candidates retain priority.

Inspector displays a downsampled constellation from the most recently received
actual automatic trial output block; its label identifies trial, provider,
family and symbol count. **Export latest automatic symbols** writes that block
as non-overwriting JSON, with trial ID, automatic parameter origin, provider,
configuration, status, channel generation, filter delay, source sample
positions, uncalibrated soft metrics and derived hard signs. These configuration
values are initial proposed parameters, not necessarily the final tracked
carrier/timing estimates. The export is a bounded latest block, not a complete
continuous recording. A generation/configuration change, input gap or rejected
block clears the stored plot/export observation; stale queued results before a
gap cannot repopulate it. Feature/session and plot updates do not touch the
source recorder. More complete stage plots, selected persistent soft-bit
streams, quality ranking and live-resource qualification remain open.

The independently generated deterministic rectangular-symbol fixture used
8.008 actual versus 8 nominal samples/symbol, initial fractional timing,
0.35 rad initial carrier phase, and carrier offsets −3 and +3 Hz at 8192
samples/s. For each BPSK/QPSK combination and each noise setting (no noise or
independent Gaussian I/Q noise with standard deviation 0.1 relative to unit
signal power, about 17 dB complex-input SNR), the first 30,000 of 200,000
samples were excluded for settling. Each of the eight cases then scored 21,228
symbols against known truth, after one fixed legal PSK phase rotation per run:
zero bit errors and zero symbol slips. This scores 21,228 BPSK bits or 42,456
QPSK bits per case; it does not score the discarded acquisition interval. The
predeclared acceptance is at least 20,000 symbols, no symbol slips and fewer than
1% bit errors per scored symbol. A separate QPSK case checks exact equality
between one 60,000-sample block and six 10,000-sample blocks and verifies a gap
against a new trial. These narrow high-SNR tests are not a measured operating
range or the full Phase 3 quality gate; no independent receiver comparison,
low-SNR sweep, burst, shaped-pulse, or hardware/capture evaluation was performed.

Verification for this continuation: the complete JDK 25 Maven reactor `package`
build passed, including analysis, source, Inspector, mission decoder,
integration and deployment modules. The Inspector JUnit suite skipped four
graphical-desktop tests in the headless environment; one HackRF test requiring
the POSIX native test double was also skipped. The paced scanner/receiver and
recorder checks ran, but did not qualify the new automatic trials under live
hardware load. A subsequent focused run recompiles the final Inspector label and exercises
live output/export, constellation rendering and combined carrier/timing tests. An old test that still marked
MSK unsupported was corrected to check the still-unsupported GMSK profile; the
live integration test now discovers the analysis provider through the same
ServiceLoader boundary used by Inspector.
In the full run's existing sustained-default-load fixtures with scanning enabled,
the CF32 and CS16 cases reported 918 and 74 dropped analysis blocks respectively
(out of 4,096 offers each); those tests still passed their existing acceptance
criteria. These fixtures did not enable the new automatic-trial UI. The counts
are environment-dependent and are not measurements of the new trial overhead.

## Assisted residual-carrier PM and BPSK subcarrier continuation

`jsatdecode.demod.residual_pm_bpsk` is an exploratory trial for a residual
carrier phase-modulated by a sinusoidal BPSK subcarrier. It uses the configured
carrier offset and initial carrier phase as priors; a narrow phase/frequency
loop follows a residual carrier offset (phase gain 0.002, frequency gain
0.000001 per sample, correction clamp ±0.02 rad/sample). The carrier-corrected
instantaneous phase is mixed with a user-specified subcarrier and averaged over
a rectangular symbol interval. The real output and its signed soft statistic
are in radians; positive supports bit 0. A block's mean absolute recovered
symbol phase is reported only as conditional evidence, not as a validated
modulation index. All nonempty output remains `TENTATIVE` and no carrier,
subcarrier, symbol, frame or protocol lock is claimed. An all-zero input block
produces no symbols and resets the trial.

This first profile requires a strong, unambiguous residual carrier, modest PM
phase excursions, a sinusoidal subcarrier, known subcarrier frequency and
phase, known integer symbol rate with 8–64 samples/symbol, and assisted symbol
centres. It rejects a subcarrier below 1.25 times the symbol rate or a nominal
carrier/sideband allocation outside Nyquist. The nominal bandwidth test does not
guarantee suppression of rectangular pulse sidelobes or PM harmonics. There
is no subcarrier acquisition/tracking, matched pulse-shaping filter, adaptive
symbol timing, calibrated LLR, validated modulation-index estimate, line-code
processing or FEC. Subcarrier phase error can cause polarity ambiguity or loss
of output; a user must adjust it. The frequency and phase refer to the first
valid sample of the actual snapshot/trial, not an absolute clock. The generic
amplitude and OOK-threshold fields are unused by this phase-based profile.
Automatic trial planning does not yet construct this parameterised profile.

The input must preserve the residual carrier and both modulation sidebands.
Each output position denotes the nominal symbol centre in input-sample units;
the reported filter delay is the channel FIR delay. Integration also needs the
future half of the symbol plus one interpolation sample before it can emit the
result. Gaps, retunes, transients, invalid samples and format changes reset the
carrier, subcarrier and integrate-and-dump state; overlaps are rejected.

The demodulator SPI now has optional, bounded provider-specific numeric
parameter descriptors and a `create(configuration, parameters)` overload.
Existing providers continue to use their original constructor and reject
unexpected extra values. Inspector's assisted snapshot dialog prompts for
provider-specific values when declared, and the JSON export records them under
`provider_parameters`. This extension does not alter automatic-trial inputs or
the existing snapshot/automatic export conventions.

A deterministic independent transmitter generated 12,000 random rectangular
symbols at 512 symbols/s and 8,192 samples/s, with a 1,024 Hz sinusoidal
subcarrier, 0.6 rad subcarrier phase, 0.8 rad PM index, 0.4 rad initial carrier
phase and carrier offsets −1/+1 Hz. Four cases used no noise or independent
Gaussian I/Q noise of standard deviation 0.05 (approximately 23 dB complex
input SNR). After excluding the first 1,000 symbols for settling, each case
scored 10,999 known-truth bits with zero errors and zero symbol slips; the last
symbol was not emitted before the end of the fixture. The test fixes the
subcarrier frequency/phase and symbol timing, and does not qualify blind
acquisition. Separate synthetic checks compare one 60,000-sample block with six
10,000-sample blocks and exercise reset on gap and invalid IQ; the final focused
checks also cover zero input, large source indices and Inspector's
provider-parameter/export path. This is not a general operating envelope or the
complete Phase 3 quality gate. Carrier/subcarrier acquisition, varied PM
indices and pulse shapes, lower SNR, burst/fade/interference, real captures,
hardware and live-resource qualification remain open.

Verification: the JDK 25 full Maven reactor `package` run passed, including
mission decoder and provider-integration modules. It preceded the final
all-zero-input guard and constellation-unit label; a subsequent focused
analysis/Inspector package run covers those changes, large sample indices,
parameter forwarding and JSON export. Four graphical-desktop tests and one
HackRF native-test-double test were skipped. In the full run's existing
sustained-default-load scanner fixtures, 3,015/4,096 CF32 and 4/4,096 CS16
analysis blocks were dropped; the fixtures still met their existing checks and
did not activate the new assisted PM trial. These environment-dependent
drops do not measure PM trial performance, but leave live load and continuity
qualification open.

## Assisted live trials and subcarrier tracking continuation

Inspector's **Start assisted live trial** accepts the same provider, waveform
and provider-specific settings as the assisted snapshot. It uses the optional
live-trial service and does not require RF feature classification to succeed.
Starting a new assisted or automatic session replaces the previous live session;
**Stop live trials** stops either. The latest actual symbol block is plotted and
can be exported with `assisted=true`, its trial ID and the user-supplied
provider parameters. This export is bounded to the latest block, not a
continuous soft-bit recording. Automatic trials continue to use feature
snapshots and are labelled/exported as automatic.

The live adapter polls the selected channel's bounded rolling history, removes
overlap and sends at most 65,536 new channel samples at a time to the existing
two-block runner. Provider construction and processing use the runner's
750 ms per-call deadline. It counts rejected runner input blocks, dropped
results and missed history samples; queued or in-flight work invalidated at a
gap is discarded but is not included in the rejected-input counter. A dropped
block or true source-index gap invalidates old results, clears the
displayed symbol block and resets the provider before subsequent samples.
In-flight results from before a discontinuity cannot repopulate the plot.
Retunes/generation or channel format changes also reset the trial. A channel
sample-rate change requires the user to start a new assisted trial. This is a
bounded monitoring path, not a lossless subscription: a fast channel, stalled
worker or short history can cause gaps. No timing or frame lock follows from
an active trial or a constellation. The optional SPI methods for assisted live
sessions and user-parameter provenance have defaults so existing automatic
service providers remain compatible; a provider that does not implement the
extension explicitly reports it unavailable.

`jsatdecode.demod.residual_pm_tracking_bpsk` is a separate residual-carrier PM
provider built on the fixed-subcarrier trial. Alongside the carrier PLL it mixes
the recovered PM phase with cosine and sine at the supplied subcarrier prior,
integrates both over each symbol and applies a decision-directed BPSK
subcarrier loop. At every symbol it applies phase gain 0.08 and an integral
gain of 0.00004 rad/channel-sample per symbol, with frequency correction
clamped to ±0.02 rad/channel-sample. Its output I/Q is the actual recovered
symbol pair in phase-radian units; the signed I metric favours bit 0. The
reported correction is relative to the supplied subcarrier frequency, and a
180° phase/polarity ambiguity remains. Initial carrier and subcarrier
frequency, nominal symbol rate and symbol timing are still user-supplied.
The loop has no validated acquisition-range, lock/loss detector, adaptive
timing, matched filter, calibrated LLR or frame/protocol validation; it can
produce tentative symbols on noise and may fail to acquire near an ambiguous
phase or under fading and interference. The previous fixed-subcarrier provider
remains selectable with its original behavior.

For synthetic verification, an independent transmitter generated 16,000 random
BPSK symbols with a 0.8 rad PM index, 512 symbols/s at 8,192 samples/s,
nominal 1,024 Hz subcarrier with offsets −0.6/+0.6 Hz, initial subcarrier phase
0.8/2.4 rad, 0.4 rad initial carrier phase and +1 Hz carrier offset. All eight
combinations of subcarrier offset, phase and either no noise or independent
Gaussian I/Q noise of standard deviation 0.05 (about 23 dB complex-input SNR)
scored 13,999 bits after discarding the first 2,000 symbols for settling; the
last symbol was not emitted before the fixture ended. After one global legal
polarity choice per case, each had zero bit errors and zero symbol slips. The
predeclared acceptance requires at least 13,990 bits, zero slips and fewer than
1% bit errors. One 60,000-sample PM/BPSK signal was also checked
against six 10,000-sample partitions and a gap reset. These cases are narrow
assisted, high-SNR tests, not an acquisition range or a comparison against an
independent receiver.

Additional synthetic checks pass a parameterised PM waveform through the
assisted live session without any feature snapshot, score over 3,500 known bits,
verify source coordinates, gap resets and stale in-flight-result suppression,
and exercise the parameterised provider-construction deadline and late cleanup.
An Inspector integration test discovers both services, starts a tracked PM
trial without evidence, and verifies that the output and user parameters reach
the live adapter; JSON export preserves the same provenance. Real captures,
weak-carrier/low-SNR/fade/interference sweeps, varied pulse shapes and rates,
carrier/subcarrier ambiguity decisions, hardware, GUI interaction and the
live-resource/throughput quality gates remain open.

Verification in this continuation: the JDK 25 full Maven reactor `package`
build passed, including analysis, Inspector, mission decoders, integration
and deployment. Four desktop tests and one HackRF native-test-double test were
skipped. A subsequent focused analysis/Inspector run covers the final legacy
factory-dispatch and provider-reset visibility fixes. The existing paced scanner
fixture reported 661 dropped CF32 analysis blocks out of 4,096 offers in the
full run (and 3,256 in the focused rerun), while the corresponding full-run
CS16 case reported none. These fixtures passed their existing checks and did
not enable the assisted PM trial; their variable losses do not quantify the
new trial's cost, but reinforce the need for live throughput qualification.

## Residual-carrier PM symbol-timing tracking continuation

`jsatdecode.demod.residual_pm_timing_bpsk` is a separately selectable assisted
snapshot or live trial. It retains the preceding residual-carrier PLL and
BPSK subcarrier phase/frequency tracker, and adds a fractional symbol-timing
loop. The user still supplies approximate carrier and subcarrier frequencies,
initial phases, nominal symbol rate and initial symbol-centre timing. The
nominal channel samples per symbol must be an integer from 8 through 64; the
tracked period may vary continuously around that nominal value. The existing
fixed-timing providers remain unchanged and selectable.

The provider translates the recovered PM phase to complex subcarrier baseband.
It evaluates rectangular matched sums at the current, early and late symbol
centres, using interpolation and an energy-normalised Gardner-style timing
error. The timing update uses proportional gain 0.04 channel-samples per
symbol, integral gain 0.0001 channel-samples per symbol, and a period clamp of
±2% around the configured nominal period. The last uncalibrated timing error
and current period are reported in the explanation; they are not lock or
quality measurements. Carrier, subcarrier and timing state persist across
contiguous blocks and reset at gaps, transients, invalid input, explicit reset
or channel-format changes. Output coordinates represent nominal source symbol
centres with the channel FIR delay separately reported. The late timing
measurement and interpolation require approximately one symbol of subsequent
channel samples before a decision can be emitted. An all-zero input block
produces no symbols and resets the trial; noise-only input can still produce
tentative output.

A deterministic transmitter generated 320,000 complex samples of residual
carrier PM with random rectangular BPSK symbols, 0.8 rad PM index, 0.35 rad
initial carrier phase, +1 Hz carrier offset, nominal 1,024 Hz subcarrier with
−0.4/+0.4 Hz offset and 0.7 rad initial subcarrier phase. Nominal sampling was
8,192 samples/s and 512 symbols/s; the actual symbol periods were 15.984 and
16.016 samples. The initial symbol boundary was fractional. For every one of
the eight combinations of actual period, subcarrier offset and either no noise
or independent Gaussian I/Q noise with standard deviation 0.05 (about 23 dB
complex-input SNR), the first 3,000 symbols were excluded for settling. Each
case then scored 16,979 or 17,019 known-truth symbols with zero bit errors and
zero symbol slips after one global polarity choice. Mean absolute symbol-centre
error was between 0.0030 and 0.0036 symbol in these cases. The predeclared
acceptance was over 16,000 scored symbols, no slips, fewer than 1% bit errors
and mean timing error below 0.2 symbol. The results exclude the acquisition
interval and finite tail that cannot yet be emitted.

Further synthetic checks cover the 8 and 64 samples/symbol boundaries,
60,000 samples in one block versus six partitions, gap reset, all-zero and
non-finite input, unsupported rates, large source indices and channel filter
delay metadata. A noise-only fixture verifies that output remains tentative
and does not claim lock. A maximum-size 65,536-sample block is also exercised through
the bounded assisted live runner, and Inspector's service path selects and
streams this provider without requiring a feature snapshot. These are narrow
assisted tests, not a validated tracking or acquisition envelope. Low-SNR,
weak-carrier, burst/fade/interference, shaped pulses, varying loop settings,
independent-receiver comparisons, real captures, GUI interaction and sustained
live-resource qualification remain open. No carrier/timing/frame lock, line
code, FEC or protocol identification is asserted.

Verification: the JDK 25 full Maven reactor `package` build passed, including
analysis, Inspector, mission decoders, integration tests and deployment. Four
graphical-desktop tests and one HackRF native-test-double test were skipped. A
subsequent focused analysis run includes the noise-only no-lock-claim check.
The existing sustained-default-load scanner fixture reported 2,349 dropped
CF32 analysis blocks out of 4,096 offers and two dropped CS16 blocks in the
full run; it passed its existing checks and did not enable this PM timing
trial. These environment-dependent losses do not quantify the new trial's
cost, but live throughput and continuity remain unqualified.

## Automatic PM, channel streaming and exploratory additional recovery

The automatic planner can now construct the tracking PM/BPSK-subcarrier trial
when the same feature snapshot contains a residual-carrier PM alternative, a
positive rate candidate and an observed, symmetric, non-truncated pair of broad
sidebands around the carrier peak. The carrier and mean sideband offsets are
initial priors, not a confirmed modulation or carrier/subcarrier estimate. The
current provider requires 8–64 integer samples per symbol, so the rate is
rounded only when within one percent of that grid. The explicit `subcarrier_hz`
and default phase are forwarded to the provider and preserved with the latest
observation/export. Poor or absent evidence produces no automatic PM trial.

The standard scanner now offers one bounded extracted-channel subscription per
scanner session. Inspector consumes it on a separate worker, coalesces only
contiguous blocks with matching extraction metadata, and sends source-indexed
blocks to the bounded trial runner. Stream overflow and blocks skipped while
waiting for matching RF evidence are reported; gaps, transient samples and
channel-generation changes cause trial resets. A scanner provider that does not
implement the subscription continues to use the previous history polling
adapter. The stream and trial queues can still drop data under load: this is not
a claim of lossless or hardware-qualified real-time processing. The existing
sample recorder and acquisition callback are unchanged.

The Gardner and Gardner/Costas providers now support an OQPSK hypothesis: their
Q timing samples are offset by half a symbol, with a corresponding aligned
carrier detector. Automatic construction uses the tracking provider when its
rate is suitable. The initial carrier, rate and timing remain tentative; there
is no matched filter, calibrated lock detector or general pulse-shape guarantee.
An independent rectangular OQPSK signal test with phase 0.25 rad, 0.3 Hz CFO,
16 samples/symbol and block partitioning scored over 10,000 bits after 1,000
symbols of settling with zero errors. This narrow reference is not general
OQPSK qualification.

A separate `jsatdecode.demod.noncoherent_fsk` ServiceLoader provider implements
an instantaneous-frequency discriminator, per-symbol integration, and
integer-grid timing acquisition for binary FSK, rectangular MSK and an
exploratory noncoherent GMSK/GFSK case. The FSK2 family can be used for GFSK;
the GMSK family denotes a modulation-index-0.5 candidate. Nominal deviation
is configurable for FSK2; zero means symbol rate / 4. MSK/GMSK reject a
nominal deviation inconsistent with modulation index 0.5. CFO and rate are supplied priors,
only 8–64 integer samples/symbol are supported, and the timing grid does not
track sample-clock drift. There is no Gaussian BT estimation or matched CPM
sequence detector. An automatic 2-FSK trial may use the circular frequency mean
and phase-increment 10th/90th percentiles as tentative centre/deviation priors;
these can be biased by interference, noise, data imbalance or pulse shape.

Independent random-bit, continuous-phase synthetic transmitters used 16
samples/symbol, 0.2 Hz CFO and either rectangular frequency pulses or Gaussian
frequency smoothing with standard deviation 0.4 symbol. Binary FSK, MSK,
Gaussian-smoothed FSK and a Gaussian-smoothed h=0.5 candidate each scored at
least 10,000 bits with zero errors after acquisition. These fixtures do not
establish a complete GMSK BT operating envelope, cover noise or fades, compare
to an independent receiver, or demonstrate tracking of time-varying CFO.

A 4,096-symbol decision-axis dispersion is reported for BPSK/QPSK/OQPSK trials
when finite energy exists. It is a fitted axis-amplitude statistic, depends on
the chosen waveform and samples, and is not an EVM calibration or a carrier,
timing or frame-lock assertion. Existing negligible-energy pruning and bounded
retry behaviour remain; there is not yet a general evidence-ranked scheduler or
validated quality/lock-based pruning.

Remaining implementation includes robust OQPSK acquisition/tracking over
fractional timing, CFO, shaped pulses and noise; FSK/GFSK/GMSK clock and CFO
tracking, pulse/BT-aware modelling and additional profiles; adaptive OOK and
16-QAM recovery; separate carrier/timing lock and loss reasons; evidence-based
refinement, scheduling and pruning; richer monitoring and continuous bounded
bit/soft export. Full synthetic, real-recording, hardware, GUI and sustained
live-load qualification under the Phase 3 quality gates is still required.

Verification for this continuation: the complete JDK 25 Maven reactor package
passed after the PM, stream and additional demodulator changes. A subsequent
focused analysis test run covered the final FSK prior construction and axis
metric; Inspector stream integration was checked separately. Four desktop tests
and one HackRF native-test-double test were skipped in the headless environment.
The existing sustained scanner-load fixture reported 1,809 CF32 analysis drops
out of 4,096 offers in that full run; it did not exercise the new live trial
stream and is not a measurement of its capacity. Live-resource qualification
and capture-based comparisons therefore remain open.

## FSK, GFSK and GMSK tracking continuation

`jsatdecode.demod.tracking_fsk` adds a separate streaming noncoherent recovery
provider; the earlier integer-grid provider remains available. It supports
binary CPFSK and rectangular MSK, Gaussian binary CPFSK (FSK2 plus a nonzero
`gaussian_bt`), GMSK with h=0.5, and rectangular 4-FSK. GMSK requires deviation
`symbol_rate / 4`; other values and Gaussian 4-FSK are explicitly unsupported.
The parameters are `deviation_hz` (zero defaults to symbol rate / 4) and
`gaussian_bt` (zero means rectangular; nonzero 0.2–2 is accepted). GMSK
requires a nonzero BT. Assisted settings also expose timing phase gain,
timing rate gain and frequency tracking gain; zero disables that correction.
Supported input timing is 4–64 channel samples/symbol, including fractional values. These are implementation bounds, not a fully
qualified operating envelope or an automatic BT estimate.

The chain uses a phase-increment frequency discriminator, an optional
Gaussian receive filter derived from BT, interpolated Gardner timing and
bounded decision-directed frequency-centre tracking. Narrow BT timing is
measured on a short discriminator average aligned with the Gaussian receive
filter, rather than on the more heavily smoothed detector input. Binary
Gaussian candidates use a bounded 16-state, five-symbol-response max-log
sequence detector with 32-symbol traceback. This is a reduced-memory
noncoherent detector on frequency observations, not an optimal coherent CPM
receiver. Its frequency loop is constrained to ±0.75 nominal deviation around
the supplied initial centre; frequency or clock errors outside its capture
range, long unbalanced runs and incorrect shape/deviation assumptions may
prevent convergence.

Output `I` is discriminator frequency divided by nominal deviation and `Q` is
zero. Binary soft values are uncalibrated signed metrics, positive for the
negative-frequency bit; rectangular 4-FSK maps levels -3, -1, +1, +3 to 00,
01, 11, 10. Symbol source positions refer to the recovered symbol centre with
receive-filter and discriminator delay removed; the API's channel-filter delay
must still be subtracted separately. Gaussian decisions arrive 32 symbols later
than those source positions. The provider reports estimates and tentative
status, never a calibrated carrier or timing lock. It withholds bits for a
constant carrier lacking positive and negative frequency evidence, returns
`INSUFFICIENT` for near-zero input, rejects overlapping blocks, and resets its
filters, timing, frequency estimates and trellis on gaps, transient samples or
generation changes.

The automatic planner uses measured phase-increment frequency percentiles as
centre and deviation priors, chooses the tracking provider for eligible binary
and 4-level FSK, and can schedule a BT=0.3 Gaussian alternative. A GMSK
alternative is constructed when measured deviation is roughly compatible with
h=0.5. These are bounded competing hypotheses, not a determination that the
signal has a particular shaping, BT or modulation index. Gaussian 4-FSK,
BT below 0.2, calibrated lock reporting, continuous soft export and blind
pulse-shape estimation remain unsupported.

Independent continuous-phase synthetic transmitters used random binary or
4-level data, 8,192 samples/s, approximately 512 symbols/s, fractional clock
periods of 15.990 and 16.010 samples, carrier offsets of -13 to +13 Hz, a 3 Hz
frequency drift, and independent Gaussian IQ noise. After a fixed 2,500-symbol
settling exclusion, rectangular binary FSK and MSK, GFSK BT=0.35 and GMSK
BT=0.2/0.3/0.5 each scored 12,000 bits with zero errors and zero source-index
slips at noise standard deviation 0.01 per component. Rectangular 4-FSK
scored 21,000 bits with zero errors at standard deviation 0.005. For GMSK
BT=0.3 at standard deviation 0.08 (approximately 18.9 dB input SNR), two
independent fixed seeds each scored 12,000 bits with zero errors and no slips;
the predeclared threshold was <=1% BER and no slips. The tests also compare
one-block and irregular partition output, gap reset against a fresh trial,
zero/carrier-only input, and automatic-prior construction. A conjugated GMSK
fixture at 0.37 amplitude also recovered more than 10,000 bits without errors
after explicitly applying one global polarity inversion.

**Known limitation:** the same predeclared noisy criterion failed for GMSK
BT=0.2: seed 441 produced 122 errors and 21 source-index slips in 11,981 scored
bits; seed 442 produced 236 errors and 30 slips in 11,980 scored bits. These
cases remain diagnostic tests, not passing qualification results. No general
claim is made for weaker signals, arbitrary BT, carrier/clock capture ranges,
bursts, interferers, clock wander, hardware or real recordings. Independent
receiver comparisons and the full FSK portions of the Phase 3 quality gates
remain open.

Verification: the JDK 25 full Maven reactor package passed during development;
a subsequent focused analysis run covers the final narrow-BT timing average,
configurable loop gains and added source-position checks. Four graphical desktop
tests and one HackRF native-test-double test were skipped. The existing
sustained scanner fixture ran concurrently with other test work and reported
3,356/4,096 CF32 and 2,293/4,096 CS16 analysis drops; it did not activate this
FSK provider. These numbers do not characterize FSK trial throughput, and
sustained live operation with competing trials remains unqualified.
