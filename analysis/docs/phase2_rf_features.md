# Experimental RF feature providers

The Inspector starts the scanner explicitly, then opens one manually entered or
selected channel. A UI-opened channel suspends the wideband scanner; closing it
resumes the scanner. The channel spectrum displays the requested **full**
passband around its centre. FFT bins still have their original spacing (channel
sample rate divided by FFT size): narrowing the view does not improve resolution.
The channel output sample rate and the filter passband are distinct quantities.
The channel open/change dialogs accept minimum and maximum rate-search values
in Hz; zero means automatic at that end. Explicit maxima must not exceed the
lesser of the channel passband and output Nyquist frequency. These settings are
for the active Inspector session and are not yet saved across application
restarts. The same dialogs expose a per-provider deadline from 50 to 5000 ms
(default 750 ms). A scanner which does not support a non-default deadline or
explicit rate limits rejects them rather than silently ignoring them. The deadline
is session-only and applies to each provider call, not the whole window. A
change takes effect on the next analysed window; a call already in progress
retains its previous deadline and can still disable its provider on timeout.
The standard scanner applies deadline and rate bounds atomically when they are
submitted together.

The standard scanner can publish experimental RF evidence for the selected
channel. Its acquisition worker copies at most the latest 8,192 channel samples
into an owned, bounded snapshot every 0.5 input seconds. A separate coalescing
worker retains at most one waiting snapshot; an older pending window may be
replaced. The acquisition callback never waits for a feature provider. Input
sample index, source-derived timestamp, output rate, FIR delay, transient count,
channel ID, generation, rate-search bounds, provider deadline and configuration revision accompany
the observations. Results are rejected if the channel ID, generation or search
configuration is no longer current. This is sampled observation,
not continuous monitoring. Providers run in individual daemon executors with a
configurable per-call budget (default 750 ms), including an optional single
acyclic fusion pass; a provider that fails or times out is disabled for that
session and reported as unavailable. Java cannot forcibly stop uncooperative
provider code, so installed providers must be trusted and responsive. Reset runs
on the provider's own executor when the channel or generation changes.

`SignalFeatureFactory` is an API-only ServiceLoader contract. Its descriptor
contains identity, SPI version, minimum/maximum samples and limitations. The
standard provider discovers at most 64 factories, orders them by ID, rejects
duplicate IDs and isolates failures. The example in `analysis/examples/feature-provider`
contains an independent provider with module and classpath registrations.
Providers may declare a stride of 1–64 eligible processed windows; the default
is one. The standard rate provider uses a stride of two, beginning with the
first eligible window after a channel, generation or configuration reset. A
skipped provider is reported as `SKIPPED` with no earlier measurements reused;
coalesced input windows do not count as processed windows. Fusion providers are
not invoked on windows where their own primary pass was skipped. This is a
workload policy, not a measured performance guarantee.

Current providers, their scope and limitations:

- **IQ statistics:** mean relative power and I/Q means; magnitude mean,
  standard deviation and percentiles; raw I/Q power ratio and correlation;
  fraction of components with magnitude at least one; circular mean and
  percentiles and a 64-bin histogram of adjacent phase increments, plus relative power and mean-frequency
  change between non-overlapping same-generation windows. A possible-transient
  flag marks relative power changes of at least 6 dB between sampled windows;
  it cannot distinguish fading, AGC, bursts or interference. Phase increments require both
  amplitudes to exceed the larger of 10% of the window median, 1% of its 90th
  percentile and 1e-10 in relative units; the accepted-pair fraction is reported.
  This is a fade gate, not a measured SNR or a guarantee of valid phase. With
  three to eight ordered, non-overlapping windows at the same sample rate and
  channel generation, it reports a least-squares circular-frequency trend,
  trend residual and relative power range. Frequencies are unwrapped only to
  the nearest previous observation; large intervening frequency changes can
  alias. The history is reset on reconfiguration, overlap or reversed time.
  These are sample-dependent, not
  calibrated ADC clipping, hardware imbalance or dBm. Frequency is modulo the
  sample rate and modulation can bias it.
- **Energy activity:** non-overlapping 64-sample mean-power windows, 20th
  percentile baseline, four-times-baseline onset threshold and 0.7-times-onset
  release threshold. Reports a sampled fraction and first/last timing within
  the snapshot; resolution is 64/channel-rate seconds. Complete events also
  yield duration histogram buckets and mean duration; observed interior onsets
  yield a mean inter-onset interval and an in-window inter-onset histogram.
  Events touching a snapshot boundary are
  counted as partial and excluded from complete-duration statistics. When the
  contrast is insufficient it returns inconclusive. Up to eight ordered,
  non-overlapping observed snapshots also contribute a block-weighted sampled
  fraction, snapshot event and partial-event counts, and pooled histograms of
  complete in-window durations and in-window onset intervals. A gap or inconclusive
  snapshot is not counted. Forward-moving overlapping windows are skipped;
  duplicate or reversed windows reset the history. Partial events are not stitched, so event counts are not unique continuous
  events. Continuous-time duty cycle and long-term inter-burst statistics are
  not established.
- **Carrier and sideband observations:** a Hann periodogram over the largest
  power-of-two valid tail, median density and local peaks at least ten times the
  in-band median. The strongest peak and a possible symmetric pair are selected
  within the requested passband and are relative to the channel centre; the reported spacing is not a symbol rate. Peaks may be
  unrelated or interference. The 5% and 95% cumulative in-band power offsets
  and their central-90% width describe the measured periodogram, including
  noise and interference; they do not establish symbol rate or transmitter-only
  occupied bandwidth. A conditional in-band noise and SNR observation
  uses the passband median periodogram divided by ln(2), then compares the
  integrated excess to the inferred noise power. The estimate assumes flat
  complex Gaussian noise with a noise-dominated median; the code does not
  verify those conditions. A filled band, filtering, interference and short
  windows can bias the result; it is not calibrated dBm or validated SNR.
  Independently of which peak is strongest, a symmetric pair around channel
  centre is reported with its offsets and centre-to-pair power ratio when both
  peaks are resolved. It may be a suppressed-carrier pattern, independent
  tones or interference; channel-centre uncertainty can hide a real pair.
  For separated narrow peaks, the centre-to-pair
  ratio integrates three Hann bins per peak, without noise subtraction; it is
  not the power of wide sidebands and does not establish a common source. A
  sinusoidal phase-deviation estimate is reported only if constant-envelope,
  unwrapped-adjacent-phase and low-residual single-tone model checks pass. The
  bounded least-squares fit includes a constant frequency offset and estimates
  phase-deviation amplitude from the fitted increment amplitude divided by
  `2 sin(pi f/fs)`. Its uncertainty includes the fit residual and one FFT bin
  of frequency resolution, and is not a calibrated confidence interval. A
  single-tone PM and an equivalent sinusoidal FM phase trajectory are not
  physically distinguishable by this fit; arbitrary PM and composite signals
  are outside this model.
- **Rate candidates:** spectra and zero-padded linear autocorrelation of centred squared
  envelope, absolute successive squared-envelope differences, and CFO-centred
  phase-change energy, with peak-to-local-median screening (20 times the
  local median, excluding the peak and two adjacent bins). Transition analysis is
  skipped when its mean is at most 1e-6 of mean squared-envelope power, avoiding
  floating-point residue on an ideal carrier. Observed spectral peaks are
  ordered by weighted power at up to six integer harmonics; this can bias the
  ordering and is not proof of a fundamental. Each spectral peak reports its
  local-median-relative strength and contiguous half-power FFT-bin width; both
  depend on the analysis window and the strength is not calibrated SNR. The top three peaks and
  correlation lags are alternatives within the configured
  interval. Their half/double interpretations are explicitly marked as derived,
  unconfirmed alternatives, not separately detected peaks. Up to three selected
  peaks, chosen across feature families in candidate-rank order, receive a targeted one-sample conjugate delay-product cyclic analysis
  using rectangular windows of up to 1024 samples with 50% hop. The mean and
  spread of per-window normalized magnitudes are reported; overlapping windows
  are not independent. The tested frequencies are also ordered by their cyclic
  strength; this ordering is dependent evidence, not confidence or a full SCF search.
  The envelope- and phase-transition spectra also publish 32 measured,
  search-band-normalised FFT power buckets each, for display alongside observed
  peak markers. Bucketisation is a display reduction, not a precision estimate.
  The correlation view samples 32 uniformly spaced lags; peaks between the
  displayed points may be missed. Bin spacing or
  lag-step resolution is reported. Harmonics, subharmonics, subcarriers and
  unrelated periodic components remain possible. For three to eight ordered,
  non-overlapping windows with the same channel, request, sample rate,
  generation and configuration revision, the provider also reports the mean,
  standard deviation and range of the rank-one phase-change spectral candidate.
  This is measured repeatability of that candidate, not confirmation of a
  symbol rate; harmonics can change rank between windows.
- **N-th power lines:** FFT of normalized complex samples to powers 2, 4 and 8.
  The displayed carrier residue is ambiguous modulo sample-rate/order; it is
  not an unwrapped carrier estimate or proof of PSK order. A line's fraction
  of total transformed FFT power helps distinguish a concentrated line from a
  peak above a low median; off-bin leakage reduces the fraction.
- **Modulation evidence:** untimed raw-sample magnitude variation, normalized
  second/fourth complex moments, normalized fourth-order C40/C42 cumulants,
  and phase-increment coherence. Cumulants assume zero-mean input, use
  population estimators without finite-sample or noise corrections and are
  affected by carrier offset and pulse shape. It may show a
  tentative CW, broad PSK/continuous-phase, FSK/FM/PM or amplitude-varying
  interpretation. These are intentionally coarse heuristics and are sensitive
  to CFO, pulse shape, noise and interference. There are no calibrated posterior
  probabilities, validated modulations, recovered bits or decoded protocols.
- **Exploratory fusion:** an independent provider consumes the immutable primary
  measurements from the same window and emits ordinal CW, PSK-order and broad
  FSK/FM/PM or amplitude-varying alternatives when simple evidence thresholds
  are met. With high amplitude variation, concentrated power-line or frequency
  evidence is retained as a coarse alternative alongside an explicit unknown or
  overlap outcome. Two or four separated phase-increment histogram peaks may
  additionally yield a tentative 2-FSK/two-level-FM or 4-FSK/four-level-FM
  alternative. Highly coherent successive phase increments with measured
  frequency spread can place the broad FSK/CPM/FM/PM family first, but
  oversampled PSK and interference also fit; these are not recovered symbol
  clusters or modulation proof.
  Missing evidence yields inconclusive. Line strengths are
  correlated and the alternatives are not calibrated or qualified classifications.

The optional JSON RF evidence export is versioned, refuses overwrites, records
channel/filter and window provenance, provider versions, measurements,
uncertainty, methods, statuses and explanatory hypotheses. Absolute RF centre
is marked unknown rather than inferred. Channel IQ export remains separate.
These Phase 2 observations are exploratory and the qualification gates remain
open; see the current qualification reports and measured limitations.

Rate plots in Inspector may hold the last measured curve during a scheduled
skip. A held plot is marked with its original input sample; it is cleared when
channel, generation, configuration or sample ordering changes. The feature
snapshot and JSON export still contain only the current window's observations.

The rate provider additionally groups observed spectral and autocorrelation
peaks whose frequencies differ by at most the larger stated resolution. Groups
are ordered by the number of represented method types, then derived features,
then best original rank. The reported frequency is an actual member peak, not
an interpolated mean. Counts describe correlated observations, not independent
votes or confidence. Observed half/double groups indicate ambiguity, not proof
of a fundamental. Missing methods are not negative evidence; cyclic strengths
are dependent on selected spectral candidates and are not counted as another
independent method. At most three groups are emitted within the result budget.

IQ statistics also include the fraction of sample magnitudes below one quarter
of the sample 90th percentile. A sizeable fraction can add an exploratory
OOK/ASK-or-gated-carrier alternative when other classifier prerequisites are
met. This is an untimed distribution: noise, pulse shaping, fading and bursts
can give similar results, and it does not establish symbol levels or bit rate.

The quality provider includes a 32-bin raw magnitude histogram relative to
p90 and a count of prominent smoothed concentrations. The final histogram bin
includes its upper tail. Multiple concentrations may add a QAM/ASK-or-multilevel
alternative. They are not symbol-rate-sampled constellation clusters: OOK,
analogue modulation, shaping, fades and interference may look similar, and
noise can merge the concentrations.

Where result capacity allows, autocorrelation candidates include peak strength
relative to lag-zero energy and the contiguous lag width at half peak height.
The width is clipped at the analysed lag limits and is not a confidence
interval. Frequency uncertainty uses the larger of the two adjacent-lag
frequency steps; rate mappings are nonlinear and a single symmetric number is
only a conservative resolution bound. Supplemental peak metrics may be
omitted to preserve the fixed result-size budget and repeatability history.

For each selected spectral candidate, the cyclic delay-product method also
examines a bounded local grid at that frequency and, where within the requested
range, its two adjacent FFT-bin frequencies. It reports the strongest tested
point, its strength, the number of grid trials and whether that point lies at
the tested boundary. Its stated frequency resolution is the cyclic window's
sample-rate/window-length, not the finer search grid. These observations use
the same IQ data as the initiating spectral candidate, so are dependent and do
not validate a symbol rate. A complete four-measurement group is emitted only
when capacity allows; the additional work has not been performance-qualified.

### Additional frequency-transition and conditional conjugate-cyclic rates

Two ID-bound ServiceLoader feature providers add bounded complementary rate
observations. The frequency-transition provider forms normalised adjacent
complex phase increments, then takes the magnitude of the difference between
successive one-increment averages and between successive four-increment
averages. Constant carrier frequency rotates both averages together and does
not change their difference. All contributing samples must pass the relative
amplitude gate, and at least 75% of the eligible positions must be valid; zero
is inserted at invalid positions. The output includes the accepted fraction,
measured 32-bucket spectra, sampled linear autocorrelation, candidates, and
available peak strengths and widths. The smoothed feature improves noise
suppression at the cost of temporal resolution and may suppress high-rate
transitions. Infrequent transitions, fading, noise, interference, phase
modulation and pulse shaping can all bias or erase these features.

The conjugate-cyclic provider conditionally selects a fourth-power FFT line
whose largest-bin fraction is at least 0.1, and selects the carrier branch
nearest the mean adjacent phase-increment estimate. It evaluates
`x[n] * x[n-lag]` with lags 2, 4, 8, 16 and 32, removing twice that conditional
carrier, using a Hann window and screening up to three peaks per lag against
20 times a local-median floor. The displayed cyclic spectrum sums positive
and negative frequency power. The carrier assumption, peak lag and number of
contributing lags are reported. This branch choice can be wrong, the method is
not a general carrier estimator, and all lags share the same samples; a cyclic
peak can represent interference, a harmonic, or another waveform. It is not a
validated symbol rate or an independent confirmation of the other features.

The frequency-transition provider fuses only observations from the current
window. It groups measured candidates by stated resolution, retains a
highest-ranked conditional conjugate-cyclic alternative when present, and
emits at most three combined groups. This selection can displace another
candidate. Half/double interpretations are explicitly derived rather than
observed peaks and respect the configured search range. Each group reports
samples per observed period, observed cycles, and flags for fewer than four
samples per period or fewer than eight periods; these are applicability
warnings, not proof of a symbol rate or calibrated confidence. The actual
power-of-two tail length and discarded valid prefix are reported. Existing
and new providers run every second eligible processed window; skipped windows
contain no reused evidence. Inspector can hold each plot across its own
provider's skip with its original sample label; exported evidence is the
current window only. The additional CPU and allocation cost requires controlled
performance and hardware qualification.

The combined rate list records how many of up to eight analysed,
non-overlapping windows contained a candidate within the larger reported
frequency resolution. A window with no candidate is included in the observed
window count. History resets on channel, generation, request, sample rate or
configuration changes, overlap, reversed timestamps, or an explicit reset;
gaps remain unobserved. These counts help compare persistent and transient
periodicities and are not calibrated confidence values.

Inspector shows the current ranked periodicities and half/double possibilities
at the top of RF evidence, with support and recurrence when available. Rank
is an aid for investigating unknown signals; normal signals may yield a
harmonic, multiple plausible rates or no candidate. On a scheduled skip the
last summary is marked with its original input sample; it is cleared when
its provenance changes. A fallback list uses the basic spectral and
correlation results if the combined provider is unavailable. The exported
snapshot remains current-window evidence and may include recurrence counts;
it does not embed a held summary.

### Ranked modulation hypotheses

The modulation feature provider measures second-, fourth- and eighth-order
circular moments of sufficiently large adjacent-sample phase changes. Both
samples must pass a relative amplitude gate, the increment is centred on the
window's circular mean, and changes smaller than pi/8 are excluded. The
accepted fraction, transition count and fraction accompany the moments. These
are untimed sample-level observations; pulse shaping, phase noise, FSK,
interference and residual frequency drift can alter them. They are not symbol
clusters, recovered timing or calibrated class probabilities.

The hypothesis provider uses suitable transition moments alongside existing
power-line, envelope and frequency evidence. Separated frequency levels can
support an FSK-family hypothesis even without a narrow spectral line; missing
or unavailable providers are not treated as negative evidence. Where fourth-power evidence
conflicts with binary-looking transitions, QPSK/OQPSK can rank ahead of BPSK,
while both remain visible. Moderate amplitude variation preserves a broad PSK
alternative; a concentrated second-power line can suggest BPSK even for a
pulse-shaped envelope, alongside AM/ASK/QAM alternatives. A strong narrow
carrier and a measured symmetric pair can place the residual-carrier
PCM/PSK/PM family near the top. Symmetric peaks do not prove a shared source,
and their spacing is not necessarily a subcarrier or symbol rate.

Inspector shows the current window's ordinal modulation hypotheses and brief
supporting explanations above the rate summary and detailed evidence. If the
combined provider has no hypotheses, basic modulation observations can be
shown as a fallback. The list is an aid to signal investigation; it is not a
calibrated probability, recovered bitstream or validated decoder result. The
JSON export remains the current feature snapshot and includes provider
hypotheses and measurements.

### Wide sideband region observations

The spectrum provider also searches for broad excess-power regions independently
on each side of **both** the selected channel centre and the strongest local
peak candidate. Their reference offsets are explicit. The strongest peak need
not be a carrier; in a suppressed-carrier signal the centre reference can be
more useful. Observations use the existing Hann periodogram and stay within the
requested full passband and Nyquist interval, without wrapping at an edge.
A minimum of 32 in-band FFT bins is required. Frequency blocks contain
`max(4, FFT-size / 512)` bins; a guard of that many bins on either side of the
reference reduces leakage. A region comprises at least two consecutive blocks
with mean power density above both 2.5 times the conditional median/ln(2)
background and 1e-9 of the reference-bin density. Only complete blocks count.

For each available side, detection, number of regions, and the strongest region's
inner/outer offsets, excess-power centroid and peak, 5%–95% excess-power width,
integrated relative excess power and peak-bin concentration are reported. A
region touching the final complete block is flagged as potentially truncated.
A pair yields average absolute centroid offset, offset asymmetry and left/right
excess-power ratio. A carrier-to-selected-regions ratio is included only when
the reference is a local peak exceeding 20 times the conditional background;
the peak power uses five bins. These are sample-window relative measurements,
not calibrated dBm or proof of a carrier, common source, physical modulation,
symbol rate or transmitter-only occupied bandwidth. Multiple regions are not
merged: the strongest is characterised and a count is supplied. Frequency
resolution is limited by the FFT and block sizes. The conditional background
assumes a flat, noise-dominated median; filtering, noise, leakage, fading,
interference and a substantially occupied passband can bias detection and power.
Single tones, especially close or leaking tones, can imitate a region. A roughly
symmetric broad pair with a narrow peak can contribute a residual-carrier
modulation **alternative**, not a confirmed classification.

Inspector shows a same-window summary for both reference choices ahead of the
existing detailed measurement list. The existing channel-spectrum plot provides
the spectral view. A missing side or missing ratio is not zero power or a
refutation; it can also mean insufficient passband, resolution or contrast.

### Noise, SNR and possible interference checks

The spectrum provider also assesses, independently of its conditional flat
Gaussian noise/SNR calculation, whether this particular window offers obvious
reasons for caution. At least 128 in-band FFT bins and a positive finite median
are required. The in-band bins are split into eight equal sections; the spread
between the second-highest and second-lowest section median is reported. A
spread over 4 dB marks the flat reference and the conditional in-band SNR
suspect. This comparison tolerates one anomalous section at either end of the
ordered set; it can still be affected by desired signals, passband filtering,
coloured noise and interference. It is not a statistical confidence interval.

The provider counts local spectral maxima above 20 times the conditional noise
density and reports the strongest two offsets and their relative peak density.
Multiple lines flag a possible overlap for inspection and make the integrated
SNR suspect because their contributions cannot be separated; a wanted carrier,
modulation, leakage or other signals can also create them. A separate temporal
check compares the largest 64-sample mean power with the median block power;
a ratio over eight flags possible impulsive activity and marks the conditional
SNR suspect. It can also indicate a desired burst, a fade, or gain variation.
The checks describe the selected channel window and use relative units; they do
not identify an interferer or calibrated ADC overload. Their output includes
assessed/suspect flags; unavailable checks are not negative evidence. Inspector
summarises the result alongside the pre-existing detailed numerical measurements.

A separate low-contrast screen marks the conditional SNR suspect unless the
integrated excess/noise ratio exceeds `max(0.10, 4/sqrt(in-band bins))`. This
empirical guard does not establish a calibrated detection probability, and may
also flag weak real signals.

The earlier `noise.flat_gaussian.*` and `snr.if_flat_gaussian` observations
remain available, including when marked suspect, for analyst comparison. The
SNR denominator integrates the estimated noise across the requested in-band FFT
bins; its numerator includes excess power from **all** signals in that band, not
necessarily the selected transmitter. A noise-only window may produce a positive
excess by chance. Section agreement and lack of an impulse do not verify a
noise-dominated median, establish signal/noise separation, or rule out
interference: in particular, a band-filling Gaussian signal can be statistically
indistinguishable from stronger Gaussian noise. Real captures and target-hardware
performance remain necessary to determine practical accuracy.

### Activity, quality-aware hypotheses and evidence annotations

The activity provider additionally reports `activity.possible_continuous` when
64-sample block power is stable and adjacent complex-sample coherence exceeds
0.6. This is a tentative sampled-window indication, not continuous occupancy;
correlated noise, interference and modulation can also produce it. It reports
`activity.possible_fades` for interior runs of at least two blocks below one
quarter of the window's 80th-percentile block power, provided low blocks cover
at most one quarter of the window. First fade start and last fade end have one
block of time resolution. Gating, a burst boundary or other power changes can
also fit; boundary-touching dips are not counted as complete fades. The existing
burst threshold, event and sampled occupancy measurements remain separate.

The modulation combiner retains up to eight analysed, non-overlapping windows
of leading family names, including windows with no candidate. It publishes the
number of observed windows, exact leading-family matches and conflicting leaders;
these are not independent confidence scores. History resets on channel,
generation, request, sample-rate or configuration changes and reversed sample
or time order; an overlapping window is not added. Gaps between sampled
windows are not observed and do not imply continuity. Same-window conditional
noise/SNR, impulse and power-transient flags accompany the hypotheses as quality
cautions; missing quality data is marked unavailable and does not disprove a
family. Quality cautions do not automatically discard or reorder hypotheses.

Inspector shows activity and modulation recurrence/quality summaries. The channel
spectrum overlays the measured strongest peak and up to two selected broad
sideband regions. Their labels include the feature snapshot's first input sample:
the displayed channel spectrum is updated independently and need not represent
the same sample window. A dotted marker in a correlation panel represents the
observed rank-one autocorrelation candidate lag; the plotted correlation curve
is a separate 32-point reduction and need not sample that peak exactly. Overlay
state is cleared when current feature provenance is invalidated.
