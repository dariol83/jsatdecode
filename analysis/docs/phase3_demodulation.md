# Phase 3 demodulation — assisted snapshot and streaming foundation

This is the first Phase 3 implementation, not the complete automatic trial
framework. A ServiceLoader `SignalDemodulatorFactory` contract describes
provider identity and supported families. Independent trial objects accept
bounded blocks of up to 65,536 complex samples, retain their own state, return
immutable, bounded symbol lists and release resources on close. The standard
provider is registered on both the classpath and Java module path.

## Assisted fixed-parameter provider

`jsatdecode.demod.assisted_strobe` supports BPSK, QPSK, OQPSK (Q delayed by
half a symbol), 8-PSK, OOK, binary FSK, full-response MSK and square 16-QAM. These are exploratory,
fixed-parameter trials; they **do not** perform carrier or timing acquisition,
matched filtering, equalisation or lock assessment. They must not be used to
claim a valid bitstream or frame lock. GMSK, 4-FSK and residual-carrier PM/subcarrier recovery are not implemented by this provider; requesting them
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

This runner is infrastructure, not yet connected to the Inspector's channel
stream or automatic trial construction. Inspector still runs assisted snapshots;
continuous UI updates, trial deadlines, acquired demodulators, lock reporting,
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
failed output events may be lost when the bounded output queue is full. The
controller is not yet connected to Inspector's live channel stream or UI.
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
