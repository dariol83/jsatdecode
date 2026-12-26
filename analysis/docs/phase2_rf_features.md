# Experimental RF feature providers

The Inspector starts the scanner explicitly, then opens one manually entered or
selected channel. A UI-opened channel suspends the wideband scanner; closing it
resumes the scanner. The channel spectrum displays the requested **full**
passband around its centre. FFT bins still have their original spacing (channel
sample rate divided by FFT size): narrowing the view does not improve resolution.
The channel output sample rate and the filter passband are distinct quantities.

The standard scanner can publish experimental RF evidence for the selected
channel. Its acquisition worker copies at most the latest 8,192 channel samples
into an owned, bounded snapshot every 0.5 input seconds. A separate coalescing
worker retains at most one waiting snapshot; an older pending window may be
replaced. The acquisition callback never waits for a feature provider. Input
sample index, source-derived timestamp, output rate, FIR delay, transient count,
channel ID and generation accompany the observations. Results are rejected if
the channel ID or generation is no longer current. This is sampled observation,
not continuous monitoring. Providers run in individual daemon executors with a
750 ms per-call budget, including an optional single acyclic fusion pass; a provider that fails or times out is disabled for that
session and reported as unavailable. Java cannot forcibly stop uncooperative
provider code, so installed providers must be trusted and responsive. Reset runs
on the provider's own executor when the channel or generation changes.

`SignalFeatureFactory` is an API-only ServiceLoader contract. Its descriptor
contains identity, SPI version, minimum/maximum samples and limitations. The
standard provider discovers at most 64 factories, orders them by ID, rejects
duplicate IDs and isolates failures. The example in `analysis/examples/feature-provider`
contains an independent provider with module and classpath registrations.

Current providers, their scope and limitations:

- **IQ statistics:** mean relative power and I/Q means; magnitude mean,
  standard deviation and percentiles; raw I/Q power ratio and correlation;
  fraction of components with magnitude at least one; circular mean and
  percentiles of adjacent phase increments, plus relative power and mean-frequency
  change between non-overlapping same-generation windows. These are sample-dependent, not
  calibrated ADC clipping, hardware imbalance or dBm. Frequency is modulo the
  sample rate and modulation can bias it.
- **Energy activity:** non-overlapping 64-sample mean-power windows, 20th
  percentile baseline, four-times-baseline onset threshold and 0.7-times-onset
  release threshold. Reports a sampled fraction and first/last timing within
  the snapshot; resolution is 64/channel-rate seconds. When the contrast is
  insufficient it returns inconclusive. Continuous-time duty cycle and
  long-term inter-burst statistics are not established.
- **Carrier and sideband observations:** a Hann periodogram over the largest
  power-of-two valid tail, median density and local peaks at least ten times the
  median. The strongest peak and a possible symmetric pair are relative to the
  channel centre; the reported spacing is not a symbol rate. Peaks may be
  unrelated or interference. No modulation-index estimate is made without a
  justified phase-modulation model.
- **Rate candidates:** spectra and circular autocorrelation of centred squared
  envelope and CFO-centred phase-change energy, with peak-to-median screening;
  top three peaks and correlation lags are alternatives. A targeted one-sample
  conjugate delay-product cyclic observation is evaluated at one selected peak;
  it is dependent evidence, not an independent full SCF search. Bin spacing or
  lag-step resolution is reported. Harmonics, subharmonics, subcarriers and
  unrelated periodic components remain possible.
- **N-th power lines:** FFT of normalized complex samples to powers 2, 4 and 8.
  The displayed carrier residue is ambiguous modulo sample-rate/order; it is
  not an unwrapped carrier estimate or proof of PSK order.
- **Modulation evidence:** untimed raw-sample magnitude variation, normalized
  second/fourth complex moments and phase-increment coherence. It may show a
  tentative CW, broad PSK/continuous-phase, FSK/FM/PM or amplitude-varying
  interpretation. These are intentionally coarse heuristics and are sensitive
  to CFO, pulse shape, noise and interference. There are no calibrated posterior
  probabilities, validated modulations, recovered bits or decoded protocols.
- **Exploratory fusion:** an independent provider consumes the immutable primary
  measurements from the same window and emits ordinal CW, PSK-order and broad
  FSK/FM/PM or amplitude-varying alternatives when simple evidence thresholds
  are met. Missing evidence yields inconclusive. Line strengths are correlated
  and the alternatives are not calibrated or qualified classifications.

The optional JSON RF evidence export is versioned, refuses overwrites, records
channel/filter and window provenance, provider versions, measurements,
uncertainty, methods, statuses and explanatory hypotheses. Absolute RF centre
is marked unknown rather than inferred. Channel IQ export remains separate.
This implementation is an initial Phase 2 slice: it does not yet meet all
required Phase 2 functionality or qualification gates; see the phase report.
