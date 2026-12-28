# Phase 2 continuation — 26 December 2026

The initial implementation and channel-bandwidth fix were committed and pushed
as `ed1bfe8` on `analyser`. This continuation adds the work below. Phase 1
qualification remains open as previously documented; the user authorised
Phase 2 work while that qualification is deferred.

## Implemented in this continuation

- Channel open and change dialogs accept an optional minimum and maximum rate
  search. Zero selects the automatic limit. Search limits outside the channel
  bandwidth or output Nyquist limit are rejected. The settings and a revision
  accompany each feature window and JSON export. Changing settings invalidates
  older results; changing channel identity/generation or search settings also
  clears the Inspector view and export control immediately. Settings are
  session-only. An external scanner may explicitly report that it does not
  support this extension.
- Relative IQ statistics now include a 64-bin instantaneous-frequency
  histogram and a plot of the measured bins, phase-amplitude gating and its
  retained-pair fraction, and an eight-window frequency trend/residual and
  relative power range. They are uncalibrated and subject to aliasing and
  modulation bias. Temporal analysis adds duration buckets and inter-onset
  statistics for events observable inside one snapshot, excluding partial
  boundary events from complete-duration statistics.
- Symmetric-peak evidence includes individual offsets and, where sufficiently
  separated, a three-bin centre-to-pair power ratio for narrow peaks. A
  sinusoidal phase-deviation index is offered only after a bounded constant-
  envelope single-tone phase-increment fit passes its stated applicability
  checks; the value and uncertainty are conditional on that model. Sinusoidal
  FM and PM can have the same phase trajectory; neither a symmetric pair nor
  the fit proves a transmitter, protocol or a general PM model.
- Rate analysis adds envelope-transition evidence, harmonic-supported ranking
  of observed peaks, explicit derived half/double alternatives, and targeted
  delay-product observations at up to three candidates using overlapping
  bounded windows. A numerical floor rejects floating-point residue on an
  ideal unmodulated carrier. The cyclic observations are dependent on the
  selected peaks and are not an exhaustive SCF or proof of a symbol rate.
- Modulation fusion uses the fraction of total transformed FFT energy in a
  power line and, when available, separated instantaneous-frequency peaks.
  These improve ranking of some generated examples without turning heuristics
  into calibrated probabilities or validated classifications.

## Synthetic qualification and limitations

The fixed reference definitions are in `PHASE2_SYNTHETIC_RATE_MATRIX.md` and
`PHASE2_SYNTHETIC_CLASS_MATRIX.md`. The rate matrix covers generated rectangular
BPSK and OOK at three rates, deterministic whole-window/chunk assembly, and a
noiseless CW negative case. It does not establish raised-cosine or general
streaming/partition performance. The class matrix covers eight generated
families at three nominal SNRs; coarse labels are counted as compatible and
are not claims of exact order. The first exploratory run exposed BPSK labels
ranked ahead of unrelated families due to peaks above a low median; the
power-line fraction and frequency-distribution changes reduce that problem on
these fixtures. The data are a diagnostic baseline, not P2-G04 qualification.

The initial rate-matrix run failed both the top-three fundamental and CW
negative tests: harmonics could outrank the BPSK fundamental and float residue
on a carrier could appear periodic. The implementation was changed to rank
observed peaks using harmonic support and reject tiny transition variation;
the final targeted tests passed. These adjustments remain heuristics, and the
broader P2-G03 matrix has not been run.

## Outstanding work

Phase 2 is **not complete or qualified**. In particular:

- The analyser and scheduling contract still lacks all specification-level
  configurable budgets/deadlines and typed artefacts; session settings do not
  persist. A noncooperative Java provider cannot be forcibly terminated safely.
- Signal/noise/interference quality estimates, detailed wide sideband and
  suppressed-carrier characterisation, continuous-time burst tracking and
  full measured rate/correlation plots require further implementation and
  validation. The present phase-model fit has a narrow applicability domain.
- Rate estimation requires broader algorithms and the complete P2-G03
  predeclared suite, including shaped signals, real streaming block partitions,
  short/partial windows, drift, severe noise, ambiguous and near-Nyquist cases.
- The full P2-G04 classifier and preregistered confusion matrix remain open,
  including shaped BPSK/QPSK/OQPSK/8PSK, ASK/OOK/QAM, 2/4-FSK,
  CPFSK/MSK/GMSK and AM/FM/PM, overlap and unknown cases. The matrix here uses
  rectangular pulses, one seed per case and broad family compatibility; it
  cannot justify the 90% gate. Do not equate compatible coarse alternatives
  with resolved modulation order.
- P2-G05 needs independently characterised captures; P2-G06 needs the
  complete multi-session/slow-provider, CPU/allocation/latency and UI-impact
  qualification on the specified reference workload and live hardware.
  Cross-platform and Windows checks also remain open.


The recorded class-matrix output is
`PHASE2_SYNTHETIC_CLASS_MATRIX_RESULTS_20261226.csv`. On this small matrix,
first-ranked labels were compatible with 8/8 cases at 30 dB, 6/8 at 12 dB,
and 2/8 at 3 dB; all 8 cases at 12 dB had a compatible alternative in the
first three. At 3 dB the remaining six cases had no compatible label, and the
2/8 compatible outcomes were broad amplitude-varying labels. Compatibility
includes unresolved composite families; these numbers are not a modulation-
order accuracy or the P2-G04 acceptance result.

## Verification run

- Linux x86-64, Java 25.0.2, Maven 3.9.11, virtual X display:
  `mvn clean verify` passed for the full reactor. Analysis ran 138 JUnit tests
  and Inspector ran 44, without failures, errors or skips. This is a software
  regression run, not real-capture or SDR-hardware qualification.
- The standalone Inspector desktop smoke passed, including editing channel
  bandwidth/rate bounds and rejecting stale evidence from the prior channel
  generation or search configuration.
- The independent API-only feature provider was freshly compiled and delivered
  channel evidence with both the Java module path and the classpath.
- The first clean attempt failed to resolve the Maven clean plugin because the
  temporary proxy endpoint had changed. The proxy was refreshed and the full
  clean run above passed. The earlier exploratory rate failures and their fixes
  are recorded above, rather than counted as passing attempts.

## Further continuation: conditional noise and rate plots

Following `1f1abb2`, the spectral provider adds a conditional in-band noise
estimate based on a Hann periodogram and its median divided by `ln(2)`. A
positive excess over that model gives a model-dependent SNR observation. Every
such result explicitly states that a flat complex Gaussian noise spectrum and
noise-dominated median are assumptions which the analyser has not verified;
filtering, occupancy and interference can invalidate them. It is not a
calibrated hardware measurement. Synthetic tests compare the estimate with
known noise plus an in-band tone and check that a strong out-of-band tone is
excluded from the selected band. More validity and adverse-signal tests remain.

The Inspector also displays the measured phase- and envelope-transition FFT
spectra as 32 aggregated power buckets each across the configured rate range.
Markers identify observed top candidates; bucket heights and markers do not
establish a symbol rate. The phase-deviation model fixture now also tests three
indices from 0.25 to 1.2 rad, including an off-bin modulation frequency. This
is still a narrow single-tone model, not qualification for arbitrary PM.

A focused `mvn test` invocation could not execute the Inspector reactor because
its dependency-copy plugin requires upstream artifacts to have reached the
package phase. The subsequent verification uses the appropriate `verify`
lifecycle; the failed invocation is a build-command limitation, not a passing
check.

Verification of this further continuation: `mvn -pl inspector -am verify`
passed with Java 25.0.2 and a virtual X display. Analysis ran 140 JUnit tests
and Inspector 45, with no failures, errors or skips; the separate Inspector
desktop smoke also passed. The paced scanner-on load checks reported analysis
drops under this shared-host load; their passing assertions do not qualify
Phase 2 performance or demonstrate no impact on acquisition.

## Further continuation: weak-signal hypothesis retention

A diagnostic repeat recorded the envelope coefficient of variation and the
N-th-power spectral peak fractions alongside each class result. At 3 dB, the
BPSK fixture had high amplitude variation but a concentrated second-power line;
the previous combiner discarded the PSK interpretation solely because of the
amplitude variation. The combiner now retains a coarse PSK alternative when a
concentrated power line is observed, retains an FSK/FM/PM alternative when the
frequency distribution supports it, and explicitly lists unknown or overlapping
signals. These observations can also be produced by other signals or
interference; they are not validated family identifications.

The diagnostic rerun is recorded in
`PHASE2_SYNTHETIC_CLASS_MATRIX_NOISY_20261226.csv`. On this same, non-independent
fixture set, 30 dB still has 8/8 compatible at rank 1, 12 dB has 6/8 at rank 1
and 8/8 within three, while 3 dB has 2/8 at rank 1 and 4/8 within three. At
3 dB the BPSK result is an unresolved PSK alternative at rank 2; 4-FSK is an
unresolved FSK/FM/PM alternative at rank 2. QPSK, 8PSK, OQPSK and 2-FSK still
have no compatible family in the returned list. This is a regression fixture,
not independent validation or qualification of the ranking changes.

Verification of the weak-signal change: `mvn -pl analysis -am verify` passed
on Java 25.0.2; the analysis module ran 141 JUnit tests without failures,
errors or skips. This software regression run does not close P2-G04.

## Further continuation: linear correlation and lag view

Rate-feature autocorrelation uses a zero-padded FFT to obtain linear rather
than circular correlation, avoiding artificial end-to-start products. The
Inspector displays 32 measured samples of the phase-change autocorrelation as
a function of lag. This is a reduced view: peaks between plotted samples can be
missed, and a correlation peak is not a validated symbol rate. A synthetic
regression compares the displayed first-lag value with direct time-domain
correlation. The bounded feature result limit was raised from 128 to 192
measurements to accommodate the plotted lag samples. Broader rate-estimator
families and the full P2-G03 fixture and real-capture qualification remain open.
The first regression run failed because the new test's reference omitted
carrier-direction centering; the test reference was corrected.

Verification: `mvn -pl inspector -am verify` passed under Java 25.0.2 with a
virtual X display. Analysis ran 142 JUnit tests and Inspector ran 46, without
failures, errors or skips. The shared-host paced-load scanner-on checks reported
analysis drops, so this run does not qualify performance or acquisition impact.

## Further rate-estimator continuation: shaped signals and cyclic ordering

The bounded cyclic method now selects observed candidates across feature
families in rank order, instead of filling the three slots from the first
feature alone. It reports an ordering of the tested candidates by measured
cyclic strength. These are dependent observations, not probabilities or
validated symbol rates.

The preregistered root-raised-cosine BPSK reference (three seeds, 512 symbols/s,
16 samples/symbol) passed its observed top-three check. Additional fixed
rectangular BPSK references passed with a 60 Hz/s carrier sweep and with
approximately three samples/symbol; a 512-sample window returned insufficient.
The fixture definitions are in `PHASE2_SYNTHETIC_RATE_MATRIX.md`. These checks
are limited: independent shaping/rolloff families, severe noise, ambiguous and
interference-only inputs, burst/partial windows, real streaming block
partitions, more drift and rates closer to Nyquist remain to be tested. P2-G03
is not qualified; the fixtures do not cover all synthetic qualification.
Real captures with independently established rates and live hardware remain
necessary for P2-G05 and P2-G06.

The preregistered 16-window complex Gaussian noise diagnostic initially
returned unvalidated rate candidates in 16/16 windows. Replacing the global
peak floor with a local median screen reduced that to 2/16 on the same fixtures;
the shaped, drift, three-samples-per-symbol and rectangular known-rate checks
still passed. This is a small, reused diagnostic set, not an independent
false-alarm measurement; low-SNR sensitivity and more adverse conditions remain
open. The local screen adds processing work and has not been performance
qualified on live acquisition hardware.

Observed nonlinear spectral peaks now report local-median-relative strength and
contiguous half-power FFT-bin width, with bin resolution and method caveats.
A noiseless fixture initially failed the new strength assertion because its
local spectral floor was zero and dB strength was therefore unavailable; adding
a small deterministic noise floor to the fixture made that check applicable.

Final verification of this continuation: `mvn -o -pl analysis -am verify`
passed with Java 25.0.2; 146 analysis JUnit tests ran without failures, errors
or skips, including the shaped, boundary, noise and peak-metadata fixtures. An
intermediate full run failed the noiseless strength assertion described above;
the final run passed after correcting the fixture. The noise-only baseline is
2/16 candidate windows on the reused fixed diagnostic, not a qualification of
false-alarm probability. The Inspector and whole reactor were not re-run for
this rate-provider-only continuation.

## Further continuation: in-band spectrum and modulation moments

The spectral provider now selects its median floor and strongest/symmetric
peaks inside the configured channel passband. A synthetic case with a stronger
out-of-band tone checks that it is not selected. The provider also reports the
5% and 95% cumulative in-band periodogram offsets and their 90% width. These
include noise and interference and are neither transmitter-only bandwidth nor a
symbol-rate estimate.

The modulation provider reports normalized fourth-order C40 and C42 cumulants,
explicitly stating its zero-mean and uncorrected population-estimator
assumptions. Deterministic BPSK, QPSK and Gaussian-noise fixtures exercise their
expected values. The activity provider reports an in-window inter-onset
histogram as well as a mean; it still does not infer events across gaps.
A relative-power-change flag marks changes of at least 6 dB across sampled
windows; it is a possible transient, not identification of its cause. A
synthetic test checks the flag and reset behavior. A two-worker synthetic test
checks that channels with different sample rates,
IQ powers and generations retain independent evidence and provenance. This is
not a full concurrent-session or performance qualification.

These additions do not complete Phase 2 or its synthetic qualification. The
outstanding classifier breadth, rate/false-alarm matrix, cross-window temporal
analysis, scheduling configuration and real-capture/hardware work remain open.

The hypothesis combiner also offers explicitly tentative two- or four-level
FSK/FM alternatives when its phase-increment histogram has the corresponding
number of separated peaks. Tests use constructed histogram evidence and
synthetic continuous-phase two- and four-level signals; the alternatives do
not prove modulation order or recovered symbol clusters. The repeated existing
class matrix is recorded as `PHASE2_SYNTHETIC_CLASS_MATRIX_LEVELS_20261226.csv`.
Its same-fixture compatible top-one counts were 8/8 at 30 dB, 6/8 at 12 dB and
2/8 at 3 dB; top-three counts were 8/8, 8/8 and 4/8 respectively. These broad
alternatives are not an independent classifier qualification.

## Independent noise, continuous-phase diagnostics and verification

The independent 64-window Gaussian noise rate diagnostic returned unvalidated
candidates in 6/64 windows; all six had spectral candidates and none had
correlation candidates. The original 16 windows used to adjust the screen were
not reused for this count. This limited diagnostic does not establish a general
false-alarm rate, and the 6/64 result remains an open weakness.

The preregistered MSK and Gaussian-smoothed CPM diagnostics initially placed
BPSK first in both cases; the broad FSK/FM/PM alternative was fourth for MSK and
third for the Gaussian-smoothed case. The combiner was adjusted to retain the
continuous-phase alternative in the first three when multiple power-line orders
are simultaneously strong. The same fixtures then placed it third for both,
but **BPSK remains the first-ranked candidate on both fixtures**. This is a
known classifier failure, not a successful MSK/GMSK identification. The two
fixtures and reordering are not an independent classifier qualification.

An earlier full reactor run failed the desktop lifecycle test while waiting for
a spectrum; its old assertion did not distinguish a worker failure from a
snapshot becoming unavailable between two reads. The test now retains the
observed immutable snapshot and checks the worker failure separately. An
intermediate focused rerun could not start its X server because the display was
already in use. The focused run on a new display and a subsequent `mvn clean
verify` passed; the full run used Java 25.0.2 with a virtual X display and had
153 analysis and 46 Inspector JUnit tests, without failures, errors or skips.
It preceded the final continuous-phase ordering change and diagnostic fixture.
After those changes, `mvn -o -pl analysis -am verify` passed with 157 analysis
JUnit tests, without failures, errors or skips. The full reactor was not rerun
after that last ordering change. The full-run scanner-on paced-load checks
reported analysis drops (2638 CF32 and 1212 CS16); they do not qualify Phase 2
performance or establish no acquisition impact.

Phase 2 implementation and synthetic qualification remain incomplete, including
rate false-candidate behavior, the broad classifier and independent class/SNR
matrix, cross-window temporal handling and configurable scheduling. Real
captures with independently established rates and signal types and live SDR
performance checks remain necessary for P2-G05 and P2-G06.

A further preregistered streaming diagnostic sends a generated 512-symbol/s
BPSK signal through the actual translating FIR and 2:1 decimator in one block
and in varied block sizes. The final 8192 output IQ samples and derived rate
results match exactly, and an observed candidate is within 1% of the known
rate. This is one deterministic fixed-window partition test; asynchronous queue
drops, gap/reacquisition and broader rates and filters remain to be qualified.

A subsequent exploratory change places the broad FSK/CPM/FM/PM family first
when successive phase increments are highly coherent and no separate frequency
levels have been established. On the same two continuous-phase fixtures, this
moves the broad family from rank three to rank one; BPSK remains an alternative.
Oversampled PSK, interference and other waveforms can also satisfy this heuristic.
The existing class-matrix and fusion regressions passed after the change, but
the threshold was chosen using these fixtures and is not independently
qualified. The full reactor was run before this last ranking change.

## Further continuous-phase and streaming diagnostics

A highly coherent phase-change ordering initially ranked the broad CPM family
first for all 20 oversampled PSK development cases. A subsequent guard requires
at least 5% of the normalized phase-increment histogram outside its two central
bins; the rule remains a heuristic, not a physical identification. On the
same 20 development PSK cases it restored the matching PSK family to rank one,
while retaining the broad CPM family at rank one on the 20 previously generated
MSK/gaussian-smoothed-CPM cases. The preregistered follow-up seeds in
`PHASE2_SYNTHETIC_CLASS_MATRIX.md` then gave 10/10 broad-family top-one and
top-three matches for each CPM group and 10/10 matching-family top-one and
top-three for each oversampled PSK group, with no CPM-first result for those
PSK cases. These held-out seeds use the same generators and high-SNR conditions;
they do not qualify other pulse shaping, SNR, carrier drift or interference.
The classifier remains preliminary and P2-G04 remains open.

A streaming partition test separately exercises the translating FIR and
2:1 decimator using one 512-symbol/s BPSK fixture. Its fixed final IQ window
and rate evidence agree exactly between one input block and varied input blocks.
This does not qualify asynchronous queue gaps or other signal/decimation cases.
The 64-window independent Gaussian noise study returned unvalidated candidates
in 6 windows; all six were spectral, none autocorrelation. No threshold was
retuned on that study. The small test is not a universal false-alarm guarantee.

The final analysis regression after the phase-spread change and follow-up
fixtures was `mvn -o -pl analysis -am verify`; 160 analysis JUnit tests passed
without failures, errors or skips. The full reactor passed before this final
ordering change; the whole reactor and live hardware were not rerun afterward.

## Further continuation: configurable provider deadline

The API, standard scanner and Inspector open/change-channel dialogs now expose a
per-provider call deadline in the range 50–5000 ms, default 750 ms. The
standard scanner can apply deadline and rate-search changes atomically as one
configuration revision. Evidence from an earlier revision is invalidated and
new snapshots and JSON exports include the deadline. The setting is session-only.
A call already in progress retains its old deadline; a provider that times out
remains disabled for that analysis session, and noncooperative Java code cannot
be forcibly stopped safely. Third-party scanners that do not advertise deadline
support reject non-default values.

The configured timeout, independent-provider continuation, changed-setting
invalidation, atomic configuration, export metadata and channel lifecycle were
exercised with synthetic data. `mvn -o -pl inspector -am verify` passed under
Java 25.0.2 with a virtual X display: 161 analysis and 46 Inspector JUnit tests,
no failures, errors or skips; the separate Inspector desktop smoke passed. An
independent feature provider compiled against the previous API delivered
synthetic channel evidence on both module path and classpath with the updated
engine. This validates the tested compatibility path, not every third-party
provider. Paced scanner-on checks again reported analysis drops; full
acquisition-impact and hardware performance qualification remain open. The
whole reactor was not rerun for this deadline change.

Configurable deadlines do not complete the entire scheduling/artefact scope or
Phase 2. Broader classifier and rate applicability, repeatability, temporal
handling, the complete synthetic matrices, capture comparisons and hardware
qualification remain open.

## Shaping, SNR and drift diagnostic

The preregistered 18-cell RRC BPSK sweep covers rolloffs 0.25/0.5, rates
256/512/1024 symbols/s, nominal SNR 30/12/3 dB and a 30 Hz/s carrier drift.
The output is `PHASE2_SYNTHETIC_SHAPED_RATE_SWEEP_20261226.csv`. An observed
spectral top-three candidate and a cyclic-ordered frequency matched the known
rate in 18/18 cells. Autocorrelation matched in 4/18 cells: 3/6 at 30 dB,
1/6 at 12 dB and 0/6 at 3 dB. The cyclic frequencies are selected from spectral
candidates and are not independent confirmation. The misses, one seed per cell,
and lack of a single combined top-three ranking leave P2-G03 unqualified.

A limited exploratory reduction of the autocorrelation peak threshold from 0.2
to 0.05 changed the reused sweep's 12 dB autocorrelation matches from 1/6 to
2/6, left its 3 dB matches at 0/6, and produced the same 6/64 noise-candidate
count on the reused noise set. The change was not retained: it does not resolve
the weak-signal problem and has not been independently qualified. The recorded
CSV remains the result from the retained 0.2 threshold.

Verification of the retained threshold and preregistered sweep:
`mvn -o -pl analysis -am verify` passed under Java 25.0.2 with 162 analysis
JUnit tests, without failures, errors or skips. The generated sweep CSV matched
the stored result exactly. The whole reactor and hardware were not rerun for
this diagnostic-only continuation.

## Further continuation: rate candidate repeatability

The rate provider now retains up to eight rank-one phase-change spectral
candidates from ordered, non-overlapping windows with the same channel, request,
sample rate, generation and configuration revision. From three such windows
it reports the mean, population standard deviation and range of those measured
candidates. This is repeatability of a particular ranked observation, not
validation of a fundamental: harmonics or unrelated periodic signals may be
selected. Missing candidates, overlap, reversed time, channel changes and
configuration changes reset the history. The sampled-window architecture can
leave too few non-overlapping windows to produce these statistics.

The synthetic regression exercises repeated windows, configuration revision,
overlap and reset; it uses repeated deterministic IQ and does not qualify
repeatability across independent real signals or SNRs. `mvn -o -pl analysis -am
verify` passed with Java 25.0.2: 163 analysis JUnit tests, no failures, errors
or skips. The full Inspector reactor and hardware were not rerun for this
provider-only change. Other Phase 2 implementation and qualification gaps listed
above remain open.

## Further continuation: centred symmetric-peak evidence

The spectral provider now reports a resolved pair symmetric about the selected
channel centre independently of which peak is strongest. It reports both offsets,
spacing and a three-bin centre-to-pair power ratio when defined. A weak centre
may produce a tentative suppressed-carrier-or-independent-tones alternative;
the pair is not proof of a common transmitter. Channel-centre offset, wide
sidebands, interference and the lack of noise subtraction limit applicability.
A deterministic two-tone fixture checks the offsets, weak centre ratio and
unvalidated alternative. It does not qualify real suppressed-carrier signals.

`mvn -o -pl analysis -am verify` passed under Java 25.0.2 with 164 analysis
JUnit tests, without failures, errors or skips. The full Inspector reactor and
hardware were not rerun for this provider-only change. The remaining Phase 2
implementation and qualification gaps listed above remain open.

## Further continuation: sampled activity history

The activity provider retains up to eight ordered, non-overlapping observed
snapshots with the same channel, request, sample rate, generation and feature
configuration. It reports block-weighted sampled occupancy, sums of snapshot
and partial-event counts, and pooled histograms of complete in-window event
durations and in-window onset intervals. Forward overlapping snapshots are
skipped; duplicate or reversed snapshots reset the history. Inconclusive
snapshots and gaps do not contribute. Partial events are not stitched, so the
result is not a continuous duty cycle or a unique long-term event count.

Synthetic regressions cover aggregation, partial counts, weighted different-size
windows, the rolling eight-window bound, forward overlap, duplicate and
configuration reset. They do not qualify event continuity across gaps, burst
threshold robustness or real-signal performance. An initial offline `verify`
failed because the Maven jar plugin was not cached; the subsequent proxied
`mvn -pl analysis -am verify` passed under Java 25.0.2 with 166 analysis JUnit
tests, no failures, errors or skips. The full Inspector reactor and hardware
were not rerun for this provider-only change. Other Phase 2 implementation and
qualification gaps remain open.

## Further continuation: provider cadence and plot provenance

Feature factories can declare an eligible-window stride from 1 to 64; legacy
providers default to one and the built-in rate provider uses two. The first
eligible window after a channel, generation or configuration reset is analysed.
The engine reports scheduled skips explicitly with no recycled measurements and
does not execute a skipped provider's fusion pass. Inspector can hold the prior
rate plots across skips, labels their original input sample, and clears them
when channel, generation, configuration or sample order changes. Held plots
are visual history only and are not exported as current-window evidence.

Synthetic tests cover cadence, invalid strides, fusion, reset, and plot
provenance and clearing. A provider compiled against the prior API delivered
evidence on both the classpath and module path. Under Java 25.0.2 with a
virtual X display, `mvn -pl inspector -am verify` passed: 169 analysis and 48
Inspector JUnit tests; one hardware-dependent HackRF test was skipped. The
separate Inspector desktop smoke passed. The full run preceded the final UI
ordering guard; the focused panel tests were rerun after it. An earlier offline
reactor run could not resolve an uncached dependency, and an ingress test was
corrected to retry its intentionally nonblocking offer within a bounded time.

The paced synthetic scanner-on tests still reported 1555 CF32 and 886 CS16
analysis offer drops in this run. They do not establish the performance gate or
prove the cadence removes acquisition impact. Wider classifier and estimator
implementation, the complete synthetic qualification matrices, independently
characterised captures, hardware, and reference-workload performance remain
open. Phase 2 is not complete or qualified.

## Further continuation: grouped measured rate candidates

The rate provider groups actual spectral and autocorrelation candidates within
reported resolution, ranks groups by represented method types and derived
features, and reports observed half/double groups. Its representative remains an
actual measured peak. Support counts are not statistical confidence and the
methods are correlated; a group can represent interference or a harmonic. The
bounded output reserves space for the provider's history measurements and the
cyclic statistic is not counted as independent confirmation.

The existing 18-cell RRC BPSK/drift diagnostic (two rolloffs, three rates and
three SNRs, one deterministic seed per cell) produced 18/18 grouped top-three
matches; see `PHASE2_GROUPED_RATE_SWEEP_20261227.csv`. These are the earlier
fixtures, not a held-out or complete P2-G03 matrix. The existing independent
noise diagnostic still produced candidate peaks in 6/64 noise-only windows.
Tests additionally check grouping, explicit observed harmonics, excluding
interpretations, and result limits. Java 25 `mvn -pl analysis -am verify`
passed before the diagnostic output column was added; the updated diagnostic
and grouping tests were subsequently rerun successfully. Hardware, captures,
Inspector and the full reactor were not rerun for this provider-only change.
Phase 2 estimator and classification work and qualification remain open.

## Further continuation: amplitude-distribution alternative

The quality provider reports the fraction of raw magnitudes below one quarter
of their sample 90th percentile, when that percentile is nonzero. The fusion
provider can report an OOK/ASK-or-gated-carrier alternative for a substantial
low-amplitude population when its existing evidence prerequisites are met.
Fading, noise, bursts and shaping can produce similar observations; no timed
symbol levels or validated modulation are claimed.

The preregistered diagnostic results are in
`PHASE2_AMPLITUDE_DIAGNOSTIC_20261227.csv`. The tentative alternative appeared
in 5/5 OOK cases at 30 dB, 5/5 at 12 dB and 0/5 at 3 dB. It appeared in 0/15
16-QAM, 0/15 CW and 0/15 noise-only cases. These are small, rectangular-pulse
fixtures and cannot establish classifier accuracy or a false-alarm rate. Java
25 `mvn -o -pl analysis -am verify` passed (173 analysis JUnit tests, no
failures/errors/skips). Inspector, full reactor, real captures and hardware
were not rerun. Broader classification, rate estimation and their complete
synthetic and real-signal qualification remain open.

## Further continuation: untimed amplitude concentrations

The quality provider reports a 32-bin magnitude histogram scaled by the sample
p90 and a bounded count of prominent smoothed concentrations. The combiner may
present QAM/ASK or a multilevel envelope as an alternative. It does not claim
timed symbols, constellation clusters, QAM order, or independence from fading,
OOK, analogue modulation and interference. Histogram and threshold details are
carried with the measurements.

The independent-seed, preregistered diagnostic results are in
`PHASE2_AMPLITUDE_MODES_DIAGNOSTIC_20261227.csv`. The alternative occurred in
5/5 16-QAM cases at 30 dB and 0/5 at both 12 and 3 dB; in OOK it occurred in
5/5, 5/5 and 2/5 respectively. No tested CW or noise cases produced it (0/15
for each). These small rectangular-pulse sets demonstrate both ambiguity and
noise sensitivity, not P2-G04 qualification. Java 25 `mvn -o -pl analysis -am
verify` passed (174 analysis JUnit tests, no failures/errors/skips). Inspector,
full reactor, captures and hardware were not rerun. Broader Phase 2 work and
qualification remain open.

## Further continuation: autocorrelation peak metrics

The rate provider reports normalised linear-autocorrelation peak strength and
half-height lag width when measurement capacity allows, and reserves room for
history. Width is clipped at the analysed lag limits and is not confidence.
The autocorrelation frequency resolution now uses the larger adjacent-lag
frequency step, correcting the previous smaller-step value that understated
resolution on the higher-frequency side.

A periodic, 32-sample on/off envelope checks the 256 Hz lag candidate, its
analytical zero-padded linear-correlation strength `(4096-32)/4096`, bounded
peak width and adjacent-lag resolution. Under Java 25,
`mvn -o -pl analysis -am verify` passed (175 analysis JUnit tests, no failures,
errors or skips). The existing 18-cell shaped-BPSK grouped diagnostic still
returned the known rate in its top three for 18/18 cases. This does not qualify
other rates, shapes or signal types; Inspector, full reactor, capture and
hardware testing were not rerun. Broader Phase 2 implementation and
qualification remain open.

## Follow-up integration verification

After the rate grouping, amplitude evidence and correlation metric changes,
Java 25 `mvn -pl inspector -am verify` passed under a virtual X display, with
175 analysis and 48 Inspector JUnit tests; one hardware-dependent HackRF test
was skipped. The separate Inspector desktop smoke passed. Paced scanner-on
checks reported 76 dropped analysis offers for CF32 and none for CS16 in this
run; shared-host timing varies and these observations do not establish the
P2-G06 performance gate. Targeted histogram regressions additionally verify
normalisation, amplitude scaling, zero input and bounded result size. This does
not replace the missing broad synthetic matrices or real-capture and hardware
qualification.

## Further continuation: bounded local cyclic grid

The existing cyclic delay-product estimator now also tests a selected spectral
frequency and up to one FFT bin on either side, subject to the configured
search bounds. It reports the strongest tested frequency and strength, trial
count and boundary flag, with the cyclic window's nominal frequency
resolution. The search is dependent on its initiating spectral candidate, is
not a validated symbol rate, and does not establish a maximum outside its
three-point grid. Complete measurement groups are omitted if result capacity
is unavailable. The additional CPU cost has not been performance-qualified.

The preregistered ten-seed high-SNR rectangular BPSK diagnostic returned a
local-grid frequency within 1% of the known rate in 10/10 cases; details are in
`PHASE2_LOCAL_CYCLIC_GRID_20261227.csv`. It also checked grid bounds, no loss
relative to the centre, conservative window resolution, and a clipped search
edge. Java 25 `mvn -o -pl analysis -am verify` passed (179 analysis JUnit
tests, no failures/errors/skips), followed by successful focused tests after
ensuring optional output groups are atomic. These results do not qualify other
signal families, shaped/noisy signals, full-reactor behavior or performance.
Phase 2 implementation and qualification remain open.

After the cyclic-grid change, `mvn -o -pl inspector -am verify` and the
separate Inspector desktop smoke passed under Java 25 with a virtual X display:
179 analysis and 48 Inspector JUnit tests, with one hardware-dependent HackRF
test skipped. The paced scanner-on run recorded 457 CF32 and one CS16 dropped
analysis offers. This shared-host run does not isolate the cost of the new
cyclic search or establish P2-G06; controlled profiling and hardware
qualification remain required.

## Further rate-estimation implementation: phase transitions and conjugate cyclic

The rate work now includes two additional ServiceLoader providers, same-window
candidate fusion, observed-versus-derived half/double labels, actual window
length and prefix provenance, few-cycle and near-Nyquist warnings, and Inspector
plots for their measured evidence. The phase-transition provider has unsmoothed
and four-increment-smoothed features; the conditional conjugate-cyclic provider
uses a fourth-power line and a coarse carrier-branch assumption. The combined
list deliberately retains one highest-ranked conditional cyclic alternative if
available, potentially displacing another candidate. All output remains
exploratory: the methods share samples, can return harmonics or unrelated
periodicities, and cannot validate a symbol rate.

Synthetic outcomes are preserved as CSVs alongside this report:

- The original 30-case transition diagnostic, used to select smoothing,
  produced 30/30 combined top-three matches. A fresh 54-case rectangular
  2-FSK/4-FSK/BPSK rate/SNR set produced 54/54 with the final combined
  providers. These sets use related generators and are not the complete gate.
- The 36-case rectangular BPSK/QPSK/OQPSK/8PSK/OOK/16-QAM family set produced
  36/36 combined matches. It was examined during development, so is an
  exploratory regression set rather than a held-out accuracy estimate.
- Following local-floor tuning, the fresh 18-case rectangular OQPSK set had
  18/18 conditional cyclic top-three matches but **14/18 combined** matches.
  The fresh 12-case RRC-shaped OQPSK set had 12/12 for both. These small sets
  share generators with development cases; misses are retained and P2-G03 is
  **not qualified**. The first 12-cell shaped set and earlier seeds were used
  during tuning and are retained as exploratory results.
- The limited noise-only tests returned frequency-transition candidates in
  1/20 windows and conjugate-cyclic candidates in 0/20; this is not a false-
  alarm guarantee. Pure CW and insufficient/zero-energy inputs are checked.
  Streaming extractor partition invariance was rechecked for the added
  transition provider on the existing BPSK fixture.

A Java 25 `mvn -o -pl inspector -am verify` and the separate Inspector desktop
smoke passed on the final code: 196 analysis and 51 Inspector JUnit tests,
with one hardware-dependent HackRF test skipped. Module metadata lists both
new ServiceLoader providers, and a synthetic test exercises provider discovery,
same-window fusion, and scheduled skips. The final paced scanner-on run
recorded 56 CF32 and two CS16 dropped analysis offers; this shared-host run
does not isolate cost or establish P2-G06.

Remaining rate qualification includes the complete preregistered P2-G03
matrix, more shapes and families (including CPM/FSK and satellite PM/subcarrier),
weak/noisy and interfering inputs, short/partial windows, drift, near-Nyquist,
multiple true streaming partitions and gaps, carrier-branch ambiguity,
independently characterised captures and controlled performance/hardware tests.
The 14/18 combined OQPSK outcome may require a further ranking iteration.
Phase 2 classification and other non-rate scope also remain open.

## Practical rate-hypothesis presentation and recurrence

Following the clarified operating objective, rate estimates are presented as
ranked starting points for a human analysing an unknown signal. A wrong or
missing candidate in an individual edge case is a limitation to characterise,
not by itself evidence that a functional rate estimator has not been built.
This clarification does not change the recorded P2-G03 acceptance criteria or
claim that the formal qualification gate has passed.

The combined provider now records candidate recurrence across up to eight
non-overlapping analysed windows, including windows with no candidate; history
is reset on provenance changes, overlap, reversed time or explicit reset. It
compares only observed candidates within their reported resolution and does
not change the estimator's ranking or assign probabilities. Inspector places
ranked rates, support, recurrence and half/double possibilities at the top of
the RF evidence, and labels a held summary with its original sample. If the
combined result is unavailable it can show the existing basic rate groups.
Detailed evidence and current-window export remain available separately.

Java 25 `mvn -o -pl inspector -am verify` passed under a virtual X display:
198 analysis and 54 Inspector JUnit tests, with no failures or errors in those
modules; the hardware-dependent HackRF test was skipped. The standalone
Inspector desktop smoke passed. Tests cover recurrence, missing candidates,
the eight-window limit, overlap and provenance resets, real provider discovery
and scheduled skips, ranked presentation, held provenance and fallback.
An earlier targeted `test` invocation could not complete Inspector's dependency
copy because reactor artifacts had not reached the package phase; the final
`verify` run packaged them and passed. The paced scanner-on tests recorded
225 CF32 and one CS16 dropped analysis offers in this shared-host run; controlled
performance and live-hardware qualification remain open. No real captures were
used in this iteration.

## Practical modulation hypotheses

The modulation feature provider now reports gated, CFO-centred second-,
fourth- and eighth-order phase-transition moments when sufficient transitions
are present. The combiner uses those observations with the existing spectral
and amplitude features, keeps conflicting PSK-order alternatives, and gives
fourth-power evidence priority over binary-looking transitions when the two
conflict. A moderate-amplitude-variation case may retain a broad PSK
alternative; concentrated second-power evidence can add a BPSK alternative for
pulse-shaped signals. Separated frequency levels can support an FSK-family
hypothesis without a narrow spectral line, and unavailable providers do not
supply evidence. Strong carrier plus a symmetric pair can place a
residual-carrier PCM/PSK/PM alternative near the top. These are ranked
hypotheses for investigation, not probabilities or protocol validation.
Inspector presents the ranked list and explanations before the detailed RF
evidence and can fall back to basic modulation observations when fusion has no
hypotheses.

Synthetic diagnostics are preserved alongside this report:

- In the 40 rectangular cases at 30 and 12 dB, BPSK and QPSK/OQPSK were
  ranked first in their 20 cases, and the broad FSK family was first in all
  ten 2-FSK cases. The explicit 8PSK label was first in five high-SNR cases;
  the five 8PSK cases at 12 dB returned a broad PSK-family hypothesis. No
  modulation hypotheses were emitted for 20 independent Gaussian noise-only
  windows. This is a small, signal-specific set, not a false-alarm guarantee.
- The held-out 24-case RRC-shaped BPSK/QPSK/OQPSK/8PSK set at 30 and 12 dB
  retained a broad PSK-compatible hypothesis in the top three in 24/24 cases.
  The family-level result does not mean the precise PSK order was identified.
  A further fresh shaped set confirmed that BPSK appeared as an alternative
  for the six tested BPSK cases. The earlier shaped sweep was examined during
  tuning and is retained as a development diagnostic.
- In ten synthetic residual-carrier PM/BPSK-subcarrier examples the residual
  family appeared second. The selected symmetric-peak spacings ranged from 848
  to 1039 Hz for a 1024 Hz subcarrier, illustrating why the pair spacing is a
  clue rather than a precise subcarrier estimate. For 30 AM/OOK/16-QAM
  diagnostic cases, the new BPSK alternative was not emitted; other signals
  and interference may still create it.
- Targeted regressions check ideal CW, phase-moment invariance to constant
  frequency offset and amplitude scaling, noisy-transition gating, conflict
  ordering, existing PSK/CPM families, and ranked-summary fallback behavior.
  An initial regression incorrectly ranked OQPSK as BPSK; the power-line
  ordering was corrected and the regression was rerun successfully.

The classifier is a practical initial assessment, with broad alternatives when
signal characteristics overlap. The full formal P2-G04 matrix, independently
characterised captures, hardware and controlled P2-G06 performance checks remain
open; individual synthetic misses do not mean the analysis functionality is
absent.

Java 25 `mvn -o -pl inspector -am verify` passed under a virtual X display:
212 analysis and 56 Inspector JUnit tests, with no failures or errors in those
modules; the hardware-dependent HackRF test was skipped. The standalone
Inspector desktop smoke passed. A residual-carrier top-three assertion was
added after that full run and passed in a focused analysis test. The paced
scanner-on run recorded 171 CF32 and ten CS16 dropped analysis offers on this
shared host; it does not isolate classifier cost or establish the performance
gate. No real captures were used in this iteration.
