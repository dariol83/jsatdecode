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
