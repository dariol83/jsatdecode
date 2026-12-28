# Phase 2 activity, quality, recurrence and plot checks

Synthetic plan: generate coherent continuous carriers, independent white noise,
a carrier with an interior dip, and gated carrier bursts. Check tentative
continuous/fade indications, including no inferred signal from noise alone.
Exercise same-window quality warnings, modulation-history across sampled gaps,
resets on configuration/generation changes and exclusion of overlapping observations. Check candidate
and sideband overlay positions and clearing with synthetic result snapshots;
all overlays refer to the measurement window, not necessarily the live FFT
frame. Check repeated, conflicting and unavailable modulation hypotheses.

## Results — 28 December 2026

- `PhaseTwoCompletionTest` passed on deterministic synthetic coherent carrier,
  fading carrier, gated burst and independent noise. It checked the fade start
  within one 64-sample block and confirmed that the tested noise was not called
  continuously coherent. Fusion fixtures checked quality cautions, repeat and
  conflicting leaders, overlapping-window exclusion, configuration/generation
  reset, an inconclusive window, and a sampled gap. The added inconclusive/gap
  assertions were rerun separately after the full reactor build.
- Inspector tests passed for activity and modulation summaries, measured
  correlation candidate lag, feature-region coordinates and unavailable-data
  clearing. Tests paint the panels in a headless environment; they do not assess
  human readability or frame-to-frame visual responsiveness.
- `mvn -pl inspector -am verify` passed using Java 25: 228 analysis JUnit tests
  and 64 Inspector JUnit tests, with four desktop lifecycle tests skipped in the
  display-free environment; one HackRF source test was skipped without hardware.
- On this shared host, the paced synthetic IIO stress run reported 1,808
  analysis drops in each 4,194,304-sample scanner-on CF32/CS16 run. For the
  8,388,608-sample default-load runs it reported 195 CF32 and 0 CS16 analysis
  drops, with zero scanner-off drops. These are observations, not proof that
  this change caused the drops or that acquisition/recording met its gate.

Remaining qualification includes broader synthetic SNR, burst/fade duration,
multiple-signal and false-alarm matrices; independent known-signal capture
replay; desktop interaction/readability; and controlled reference-machine and
live-hardware performance, latency and acquisition/recording impact. All these
indicators are conditional and intended to guide investigation, not certify a
modulation, interferer, fade or continuous-time duty cycle.
