# Phase 2 exploratory synthetic family matrix — preregistration

This fixed matrix is declared before implementing or running the evaluation. It
is diagnostic, not yet the P2-G04 acceptance set: rectangular symbol shapes,
shared-host results and generic family labels do not establish separation of
all required real-world modulation orders.

- Complex sample rate 8192 samples/s; 8192 samples per case; carrier offset
  90 Hz; 16 samples/symbol (512 symbols/s); deterministic seed 20261226 plus
  100 times the family index and the SNR index; additive independent Gaussian I and Q noise.
- Cases: BPSK, QPSK, 8PSK, OQPSK with half-symbol Q offset, OOK, 16-QAM,
  binary FSK and 4-FSK. Random uniformly selected symbols; rectangular pulses.
  FSK uses continuous phase and equally spaced levels ±256 Hz (2-FSK) or
  ±128/±384 Hz (4-FSK). OOK is either zero or one; QAM uses equal-probability
  levels ±1 and ±3 normalised to unit average power.
- Levels: nominal SNR 30, 12 and 3 dB relative to average signal complex power;
  signal generation is independent of the classifier. One fixture per family
  per level. Record the ordered returned family labels and abstentions. A coarse
  family is marked compatible when it explicitly includes the actual family,
  and exact family is marked separately. Input evidence comes from the same
  spectral, modulation, power-line and IQ-quality providers used by the engine.
  Treat composite alternatives and
  order ambiguity as such, never as validated classifications.
- Negative tests in `ModulationFusionTest` cover noise, unrelated tones, a
  gated swept pulse and impulses. The intended result is no `VALIDATED` status;
  this is not sufficient to establish low false-positive rates.
- A result outside top three, no output, or a coarse ambiguous label remains a
  failure or limitation in this diagnostic report; it must not be hidden by
  redefining the cases after observing results. Full P2-G04 still needs a
  preregistered, sufficiently broad supported/unsupported class matrix, weaker
  SNR boundaries, shaped signals, independent repeats and the specified
  top-rank criterion.

## Additional continuous-phase diagnostic (preregistered)

Generate one deterministic binary continuous-phase fixture each with
rectangular frequency pulses (MSK modulation index 0.5) and with a normalized
Gaussian frequency-smoothing kernel (BT=0.3), seeds 24001 and 24002 respectively.
Both use 8192 samples/s, 512 symbols/s, 8192 samples, 73 Hz carrier offset and
independent Gaussian component noise standard deviation 0.01. Record the
ordered hypotheses and whether a broad FSK/FM/PM family is present in the top
three. Do not equate frequency-histogram peaks or these broad alternatives with
validated MSK/GMSK classification. These two fixtures do not qualify the
complete CPM family or establish a detection rate.

## Independent continuous-phase check (preregistered)

Ten additional rectangular-frequency MSK fixtures (seeds 25000–25009) and ten
Gaussian-smoothed binary CPM fixtures (seeds 25100–25109) use the same sample
rate, symbol rate, carrier offset, noise level and BT defined above. Record
first-ranked and top-three broad FSK/CPM/FM/PM matches separately for each
family and retain all unvalidated alternatives. These seeds were not used for
the recent phase-coherence ordering change. This limited high-SNR check does
not qualify low-SNR behavior, CPM variants, interference or exact order.

## Highly oversampled PSK diagnostic (preregistered)

Ten BPSK and ten QPSK cases use seeds 26000–26009 and 26100–26109 respectively,
8192 samples at 8192 samples/s, 128 samples/symbol, 73 Hz frequency offset,
independent Gaussian component noise standard deviation 0.01, and rectangular
pulses. Record whether the correct broad PSK family is ranked first or within
the first three, and whether the continuous-phase broad family ranks first.
These are held-out seeds for the recent high-coherence heuristic, but only one
oversampling ratio and pulse shape; they are not complete classification
qualification.

## Phase-spread follow-up (preregistered)

After adding the phase-spread guard in response to the oversampled PSK results,
repeat ten MSK and ten Gaussian-smoothed CPM cases using seeds 27000–27009 and
27100–27109, and ten BPSK and ten QPSK cases with 128 samples/symbol using
seeds 28000–28009 and 28100–28109. All other generator parameters remain as
above. Report broad-family top-one and top-three counts and PSK/CPM ambiguity.
These seeds are new but use the same generator and operating conditions; this
is not an independent waveform-shaping or SNR qualification.

## Amplitude-distribution diagnostic (preregistered)

Before running the amplitude-distribution addition, generate five seeds for
each of rectangular OOK and 16-QAM at each nominal complex SNR 30, 12 and 3 dB;
use 8192 samples, 8192 samples/s, 16 samples/symbol and 73 Hz carrier offset.
Use seeds 33000 + 1000*family + 100*SNR-index + repeat, with independent Gaussian
I/Q noise scaled against measured complex signal power. Also run five pure-CW
and five complex-Gaussian-noise fixtures per nominal level (noise-only has no
meaningful SNR). Record the presence and position of the tentative OOK/ASK or
gated-carrier label and the raw low-amplitude fraction. CW, QAM and noise
outcomes are diagnostics of ambiguity, not proof of no false positives; pulsed,
fading and shaped signals are not covered. Assert that clean OOK examples
produce the alternative, never that a modulation is validated. Preserve all
results including misses and false alternatives.

## Multi-modal amplitude diagnostic (preregistered)

Use the preceding amplitude fixture generator and conditions with independent
seeds 37000 + 1000*family + 100*SNR-index + repeat. Record the reported number
of untimed magnitude-histogram concentrations and the rank of the tentative
QAM/ASK-or-multilevel-envelope alternative for OOK, 16-QAM, CW and noise. The
histogram is a sample-level distribution, not constellation clustering: OOK,
AM, pulse shaping, AGC and overlapping signals can all have multiple modes.
Assert a tentative alternative for clean rectangular 16-QAM; retain all other
outcomes and abstentions. This diagnostic is not the full P2-G04 matrix.

## Phase-transition moments diagnostic (preregistered)

Before running, generate rectangular BPSK, QPSK, 8PSK and continuous-phase
2-FSK at 512 symbols/s and 8192 samples/s, 8192 samples/window and 73 Hz
carrier offset. Use seeds `87000+1000*family+100*SNR-index+repeat`, repeats
0–4, nominal complex SNR 30 and 12 dB. FSK deviations are ±512 Hz. Add
independent complex Gaussian noise derived from signal power. Also run 20
complex Gaussian noise-only windows with seeds 92000–92019. Record the
phase-transition moment values and the ordered combined hypotheses, including
abstentions and false alternatives. Phase-transition peaks are sample-level
observations, not recovered symbol clusters. These fixtures use rectangular
pulses; shaped signals, real captures and wider SNR/oversampling ranges remain
separate checks.

## Shaped PSK/OQPSK follow-up (preregistered)

Before running, generate root-raised-cosine BPSK, QPSK, OQPSK and 8PSK with
rolloff 0.35, span eight symbols, 16 samples/symbol, 8192 samples at 8192
samples/s, and 129 Hz carrier offset. Use seeds `95000+1000*family+100*SNR-index
+repeat`, repeats 0–2 at nominal complex SNR 30 and 12 dB; Q in OQPSK is
staggered by half a symbol. Record the ordered hypotheses and whether a broad
PSK-compatible candidate occurs among the first three. This is a practical
synthetic diagnostic, not validation of individual constellation order or a
substitute for independent captures.

## Independent shaped-PSK follow-up (preregistered)

After examining the shaped-PSK diagnostic and preserving a PSK alternative in
the moderate-envelope-variation region, repeat the same signal families,
pulse shape and SNRs using fresh seeds `101000+1000*family+100*SNR-index
+repeat`, repeats 0–2, and a 211 Hz carrier offset. Record ranked hypotheses
and broad PSK matches in the first three. This is a held-out seed/CFO check with
the same generator, not qualification on captures or a universal accuracy
claim.

## Residual-carrier PM/subcarrier diagnostic (preregistered)

Before running the satellite-oriented ranking change, synthesize a constant
amplitude carrier with phase `0.65 * bit * sin(2*pi*1024*t)`, random BPSK data
at 512 symbols/s, 8192 samples/s and 8192 samples/window, with 73 Hz carrier
offset. Use seeds `106000+100*SNR-index+repeat`, repeats 0–4, nominal complex
SNR 30 and 12 dB and independent Gaussian noise. Search a 3500 Hz full channel.
Record the ranked residual-carrier PCM/PSK/PM hypothesis and the observed
symmetry and carrier-to-sideband ratios. The symmetric peaks can also arise
from unrelated signals; the test does not establish a transmitter or decoder.

## Pulse-shaped BPSK evidence follow-up (preregistered)

After examining the shaped-PSK results, repeat the RRC BPSK, QPSK, OQPSK and
8PSK sweep using fresh seeds `111000+1000*family+100*SNR-index+repeat`, repeats
0–2 at 30 and 12 dB, and 219 Hz carrier offset. Record ranked hypotheses,
including exact order alternatives. The second-power line can also occur for
ASK, AM and interference; this check does not validate modulation order.

## Amplitude-waveform ambiguity check (preregistered)

Before running, generate sinusoidal AM (modulation depth 0.8, 128 Hz tone),
random rectangular OOK and 16-QAM, five seeds per family at 30 and 12 dB
complex SNR. Use 8192 samples/s, 8192 samples, 512 symbols/s where relevant,
219 Hz carrier offset and seeds `118000+1000*family+100*SNR-index+repeat`.
Record ordered hypotheses and whether BPSK is suggested. The synthetic set
checks competing explanations; it is not an exhaustive false-alarm estimate.
