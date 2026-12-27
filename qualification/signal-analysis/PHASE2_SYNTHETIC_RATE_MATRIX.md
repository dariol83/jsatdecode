# Phase 2 synthetic rate matrix — preregistration

This fixed reference matrix is declared before implementing or running its
fixture. It is an initial rectangular-pulse subset of P2-G03, not the complete
rate qualification.

- Signal families BPSK and OOK; independent uniformly random symbols from seed
  `40100 + 100 * familyIndex + rateIndex`; 8192 samples at 8192 samples/s;
  rates 256, 512 and 1024 symbols/s; carrier offset 73 Hz; independent Gaussian
  noise with I/Q standard deviation 0.01 relative to unit symbol amplitude.
- The analyser search interval is 100–1500 Hz. The true rate must appear in
  the first three **observed** nonlinear spectral candidates of the appropriate
  family within max(1% of rate, 1 Hz), excluding derived half/double labels.
- Generate the same input through whole-window and 73-sample chunk assembly;
  results must be identical. This checks input assembly and deterministic
  numerical processing, not streaming-channel partition invariance.
- A noiseless CW at 73 Hz is a negative case: no rate candidate should be
  produced from the carrier alone.
- This matrix does not cover raised-cosine shaping, low SNR, burst windows,
  drift, near-Nyquist rates or true asynchronous streaming partition behavior.
  Those remain open even if this subset passes.

## Additional shaped-signal diagnostic (preregistered)

Root-raised-cosine BPSK with rolloff 0.35, span eight symbols, 16 samples per
symbol, 512 symbols/s and 8192 samples/s. Use seeds 8120–8122, carrier offset
73 Hz and additive Gaussian component standard deviation 0.01. The first
8192 output samples after discarding the filter startup are analysed with a
100–1500 Hz search. Record the observed spectral and correlation candidates;
the fundamental must appear in an observed top-three list within 5.12 Hz.
This fixture is not a substitute for an independent multi-SNR, multi-shaping
or streaming-partition qualification matrix.

## Additional drift and sample-rate boundaries (preregistered)

Rectangular BPSK at 8192 samples/s and 8192 samples, 512 symbols/s with carrier
frequency sweeping from 50 to 110 Hz (seed 9401), and 2730 symbols/s with
carrier 50 Hz (seed 9402). Both use independent Gaussian noise with component
standard deviation 0.01. Search 100–3500 Hz with full channel bandwidth 3500 Hz;
the actual rate must appear among the first three observed nonlinear spectral
candidates within 1% or 1 Hz. The near-Nyquist case has approximately three
samples per symbol, not two. A 512-sample window must report insufficient.
These are limited reference fixtures, not a complete drift or Nyquist sweep.

Noise-only diagnostic: 16 independent complex Gaussian windows, 8192 samples,
seeds 9600–9615, component standard deviation 1, same 100–3500 Hz search. Count
windows returning candidates; every observed candidate must remain bounded and
explicitly unvalidated. This characterises a limited false-candidate workload,
not a statistical false-alarm guarantee.

## Independent noise-only diagnostic (preregistered)

64 further independent complex Gaussian windows, 8192 samples, seeds
`13000..13063`, component standard deviation 1, 8192 samples/s and a
100–3500 Hz search. Count windows reporting at least one candidate; candidates
must remain inside the search range and explicitly unvalidated. This is a
separate diagnostic set from the 16 windows used to adjust the local-floor
threshold. The count estimates behavior only for this generator and is not a
universal false-alarm guarantee or a complete P2-G03 gate.

## Streaming extractor partition diagnostic (preregistered)

Generate one deterministic rectangular BPSK signal at 512 symbols/s, 16384 input
samples/s, centred 2000 Hz from the source centre, with Gaussian component
noise standard deviation 0.01 (seed 35021). Pass 18432 input samples through
identical 2:1, 1500 Hz cutoff, 127-tap channel extractors, once as one block
and once in a repeating sequence of 37, 7, 333 and 64 sample blocks. Compare
the final 8192 decimated IQ samples and the resulting rate evidence exactly,
and check an observed candidate near 512 Hz. This tests deterministic streaming
extractor partitioning for one signal and a fixed final window; it does not
qualify asynchronous queueing or timing across dropped blocks.

## Shaping, SNR and drift diagnostic (preregistered)

Generate root-raised-cosine BPSK with rolloffs 0.25 and 0.5, span eight
symbols, rates 256, 512 and 1024 symbols/s, 8192 samples at 8192 samples/s,
carrier offset 73 Hz with a 30 Hz/s linear drift, and nominal SNR 30, 12 and
3 dB relative to generated complex-signal power. Use seed
`41000 + 100*rolloffIndex + 10*rateIndex + snrIndex`, one case per cell.
Search 100–1500 Hz within a 2000 Hz channel. Record independently whether
an observed spectral candidate, an autocorrelation candidate, or one of the
three cyclic-ordered frequencies is within max(1%, 1 Hz) of the known rate.
The per-method top-three lists are not a single combined top-three ranking.
This matrix is diagnostic, not the complete P2-G03 acceptance set: it has
one seed per cell and no queue drops, interference or independent pulse
families. Failures must be retained in the report rather than excluded.

## Local cyclic grid diagnostic (preregistered)

For deterministic rectangular BPSK at 8192 samples/s and 8192 samples, use
512 symbols/s, carrier offset 73 Hz, seeds 39000–39009, independent Gaussian
I/Q noise standard deviation 0.01 and search range 100–1500 Hz. Check that the
local cyclic grid tests at most the selected spectral frequency and one FFT
bin to either side, stays in the configured range, never selects a strength
below the centre strength and reports the 1024-sample cyclic-window resolution
rather than the finer grid spacing. Record whether a local-grid frequency occurs
within 1% of the known symbol rate, without treating it as independent evidence
or a validated symbol rate. Run a second case with a clipped search edge and
check the reduced number of trials. This is a fixed high-SNR fixture, not full
rate or CPU qualification.

## Phase-increment transition estimator diagnostic (preregistered)

Before implementation, generate independent rectangular 2-FSK, 4-FSK and BPSK
fixtures at 8192 samples/s and 8192 samples, 512 symbols/s, carrier offset
73 Hz and nominal complex SNR 30 and 12 dB. Use seeds 45000 + 1000*family +
100*SNR-index + repeat for repeats 0–4. Frequency levels are ±256 Hz for
2-FSK and ±128/±384 Hz for 4-FSK; phase remains continuous across symbols.
Use uniformly random independent symbols and measure generated signal power
before adding Gaussian noise. Search 100–1500 Hz. Report the first three
observed transition-spectrum and combined-rate candidates, false candidates on
independent complex Gaussian noise with seeds 49000–49019, and outcomes for
pure CW. Treat every candidate as an unvalidated rate or periodicity; 2FSK
and 4FSK are not inferred from this estimator. This small, rectangular-pulse
diagnostic does not by itself qualify shaped CPM or the full P2-G03 matrix.

## Independent smoothed-transition follow-up (preregistered)

After selecting a four-increment smoothing window from the preceding results,
use fresh seeds 52000 + 1000*family + 100*rate-index + 10*SNR-index + repeat,
three repeats each for rectangular 2-FSK, 4-FSK and BPSK at 256, 512 and
1024 symbols/s, nominal SNR 30 and 12 dB, sample rate 8192 samples/s,
8192 samples and 73 Hz carrier offset. FSK deviations scale with symbol rate:
±R/2 for binary and ±R/4, ±3R/4 for four-level signals. Search 100–1500 Hz.
Record top-three smoothed transition spectral and same-window combined matches
within max(1%, 1 Hz), retaining misses. These seeds and rates are new but use
the same rectangular generator; shaped CPM, severe noise, and the complete
P2-G03 matrix remain open.

## Combined-family rate diagnostic (preregistered)

Before running, generate rectangular BPSK, QPSK, OQPSK, 8PSK, OOK and 16-QAM
at 256, 512 and 1024 symbols/s, with 8192 samples at 8192 samples/s, 73 Hz CFO,
and complex SNR 30 or 12 dB. Use seed 61000+1000*family+100*rate-index+SNR-index;
independent uniformly random symbols, half-symbol stagger for OQPSK and a
Gaussian I/Q noise level derived from measured signal power. Record whether the
true rate lies in the combined observed top-three list within max(1%, 1 Hz),
without counting derived half/double interpretations. The set has one seed per
cell and rectangular pulses and is a diagnostic rather than the full P2-G03
gate. Retain all misses and do not infer modulation type from a rate result.

## Conjugate cyclic OQPSK exploration (preregistered)

Before implementation, test a bounded nonconjugate delay-product cyclic feature
on fresh rectangular OQPSK fixtures: 8192 samples at 8192 samples/s, rates
256/512/1024 symbols/s, 73 Hz CFO, 30 and 12 dB SNR, seeds
`71000+100*rate-index+10*SNR-index+repeat` for repeats 0–2. I and Q symbols are
independent and the Q transitions are staggered by half a symbol. Record
observed candidate and combined top-three matches, treating the fourth-power
carrier estimate, lag choice and cyclic features as conditional and correlated.
Include a noiseless carrier and 20 Gaussian-noise windows as negatives. The
experiment uses rectangular signals; it does not qualify shaped OQPSK, other
waveforms, low SNR, large CFO ambiguity or the complete P2-G03 gate.

## Independent conjugate-cyclic follow-up (preregistered)

After the cyclic-alternative retention policy was selected, generate fresh
rectangular OQPSK fixtures using seeds `75000+100*rate-index+10*SNR-index+repeat`
for three repeats at 256/512/1024 symbols/s and 30/12 dB complex SNR. Use
8192 samples at 8192 samples/s, CFO 173 Hz and search 100–1500 Hz. Record the
conditional cyclic and combined top-three matches within max(1%, 1 Hz), without
counting derived half/double interpretations. This held-out seed/CFO set still
uses the same rectangular generator and does not qualify shaped waveforms,
near-Nyquist rates, interference or large carrier-branch ambiguity.

## Shaped OQPSK cyclic diagnostic (preregistered)

Before running, generate root-raised-cosine OQPSK with rolloff 0.35, span eight
symbols, half-symbol Q offset, 8192 samples at 8192 samples/s and 173 Hz CFO.
Use rates 256/512/1024 symbols/s and complex SNR 30/12 dB, with seeds
`77000+100*rate-index+10*SNR-index+repeat` for repeats 0–1. Scale Gaussian
noise from measured signal power. Record conditional cyclic and combined top
three within max(1%, 1 Hz), retaining misses and abstentions. This diagnostic
is not the complete P2-G03 matrix.

## Independent shaped OQPSK follow-up (preregistered)

After examining the preceding 12-cell shaped diagnostic and allowing up to
three local cyclic peaks per lag, rerun with the same RRC shape, rates and
SNRs but seeds `79000+100*rate-index+10*SNR-index+repeat`, repeats 0–1, and CFO
93 Hz. Record cyclic and combined top-three matches, including misses. This
is held out from the multi-peak adjustment but still shares the generator and
does not substitute for real captures or the complete rate matrix.

## Independent local-floor cyclic follow-up (preregistered)

After changing cyclic peak screening to use a local median, use fresh OQPSK
seeds `81000+100*rate-index+10*SNR-index+repeat`, repeats 0–2, with rectangular
pulses and 173 Hz CFO; and fresh seeds `83000+100*rate-index+10*SNR-index+repeat`,
repeats 0–1, with the preceding RRC shape and 93 Hz CFO. Both use 256/512/1024
symbols/s, 30/12 dB SNR, 8192 samples at 8192 samples/s and a 100–1500 Hz
search. Record conditional cyclic and combined top-three matches within
max(1%, 1 Hz), retaining misses. These held-out seeds share the earlier signal
generator and do not establish P2-G03 qualification.
