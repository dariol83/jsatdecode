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
