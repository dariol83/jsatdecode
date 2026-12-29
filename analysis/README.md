# Signal analysis (experimental; development discontinued)

**Project decision, 2026-12-29:** Development of the analyser has been
discontinued. The `analyser` branch will be retained in the repository for
reference, and no further work is planned unless explicitly requested. This
decision supersedes the earlier implementation plans and forward-looking
statements in the documentation. The existing analysis and demodulation
results remain exploratory and are not qualified as reliable signal
identification or decoding.

The decision follows concerns about the value and reliability of the current
results, including an investigation of a CryoSat-2 recording. The limited
observations and their scope are recorded in the
[qualification test record](../QUALIFICATION_TESTS.md).

This headless module provides a periodogram, spectral detector and tracker,
bounded scanner ingress, and independently selected channel extractors. It
registers an optional `SignalScannerFactory` provider for both Java modules and
the classpath. Inspector discovers this provider at runtime and attaches it to
the existing effective-rate sample stream only when the user starts a scanner
or opens a channel. These are Phase 1 components, not a fully qualified Phase 1
implementation; see the gate status in `QUALIFICATION_TESTS.md`.

`PowerSpectrum` uses the existing FFT and symmetric windows. For input sample
rate `fs`, window coefficients `w[n]` and the unnormalized complex FFT `X[k]`,
its two-sided density is `|X[k]|² / (fs * sum(w[n]²))` in squared input units
per Hz. The FFT-shifted axis is `-fs/2` through `fs/2 - fs/N`. Integrating the
bins with spacing `fs/N` gives the window-weighted mean complex power. Window
equivalent noise bandwidth is `fs * sum(w²) / sum(w)²`; bin spacing alone is
not the resolving bandwidth. Values are relative to the source sample scaling,
not calibrated dBm. The input must be a contiguous window; this component does
not detect gaps or perform averaging. It uses no source leases beyond the call.

`ChannelExtractor` mixes by a signed frequency offset and applies a causal,
odd-length Blackman-windowed sinc low-pass FIR before integer decimation. The
FIR uses symmetric tap pairs and a duplicated circular history to reduce work;
its extra history memory is bounded by the configured tap count. Floating-point
summation order differs from direct convolution. An independently computed complex
convolution fixture checks the resulting numerical error.
Output blocks map each sample to its input emission index and report the group delay
and count of startup-transient samples. It rejects a sample-index gap until
reset. Its cutoff is the nominal sinc cutoff, not a guaranteed passband edge;
the caller must independently verify transition margin, usable receiver band,
and attenuation for each chosen configuration. `ChannelBank` adds bounded
history, source-derived timestamps and continuity resets. It tests each chosen
filter at 65 passband and stopband points for 0.5 dB passband and 60 dB stopband
targets; this sampled check is not a proof over all frequencies. The tests
check one 8 kHz/4 decimation configuration with a 600 Hz cutoff and 127 taps;
they do not qualify all parameter choices.

A channel offset can be changed explicitly without retuning the source. Its NCO
phase is carried into the new frequency step; the filter state and retained
history are cleared and its channel generation advances. New output is marked
transient until the FIR fills, and other channels are unaffected. Offsets that
would move the filter transition band outside input Nyquist are rejected. The
channel ID remains the same, but the new generation is a distinct observation;
automatic drift following is not implemented. Interrupting an in-flight command
can leave the retune applied, so inspect status before retrying.

`SpectralDetector` compares each linear-density bin with a guarded local median
of neighbouring bins. It groups consecutive bins above the configured ratio;
its width is the threshold extent, not a 99% occupied-bandwidth measurement.
The centroid is weighted by power above the local median. It reports invalid
noise-reference bins and caps output regions, retaining the strongest excess
power first. A separate coarse path compares the median of each 16-bin group,
with an eight-bin hop, against the global median; two consecutive elevated
groups are required. It refines each
group extent with a five-bin local median and a six-times-global edge threshold.
Outward refinement is limited to one adjacent 16-bin group per edge.
The coarse centroid uses the union of the detected group core and refined
extent, to avoid bias from noise-trimmed edges, and is clamped to the reported
extent; its peak and excess power use only the refined extent.
The coarse path is vulnerable to occupied and coloured spectra, and its width
remains an approximate threshold extent. A local median can be contaminated by broad signals or adjacent
interference; zero reference power produces an invalid reference rather than
an infinite SNR. User-supplied relative-frequency masks label overlapping
candidates as suspect without hiding them or modifying IQ. Masked bins are
excluded from local and global noise references. If too few local reference
bins remain, affected bins are marked unreliable; the coarse reference is
unavailable when fewer than one quarter of the spectrum, or fewer than the
configured reference-bin count, remains unmasked. A local median more than four
times the unmasked global median is conservatively flagged as suspect: broad
signals or coloured noise may have contaminated it. Candidates remain visible,
but their local-reference ratios and SNR estimates are withheld. A missing
global reference also makes those ratios unavailable. This heuristic can flag
coloured noise and cannot detect a signal occupying the entire spectrum.
For local-median regions,
the peak-bin power divided by its local median and the sum of threshold-bin
excess divided by the sum of their local medians are reported separately in dB.
These are relative detector measurements, not calibrated SNR: the median is not
mean noise power, and references can be contaminated. They are unavailable for
coarse regions. Inspector has an explicit, off-by-default option to convert the
integrated ratio to estimated SNR under locally flat complex Gaussian noise with
exponentially distributed FFT-bin power. It divides the median by ln(2), then
subtracts estimated mean noise from detected-bin power. Finite and correlated
reference bins, threshold selection, interference and non-Gaussian noise can
bias the estimate; it applies only to the threshold extent. The detector does
not estimate calibrated SNR, classify signals, perform averaging or resolve overlapping emitters.
Multiple local maxima within one threshold region are marked as possible unresolved peaks;
this heuristic does not establish that the peaks belong to separate emitters.
Coarse-region/contained-local-peak links are geometry-only suggestions, bounded and
reported with truncation, not evidence that signals share a transmitter.

Each open channel reports the fraction of reliable sampled scanner windows in which
a detected threshold region overlaps its passband. This is sampled occupancy, not
continuous-time occupancy. Counters do not advance while scanning is off or when a
channel's passband has unreliable references, the global reference is unavailable,
or detections are truncated/rejected. An unrelated contaminated spectral region
does not pause a clean channel. Manual channels
remain open until closed. A channel opened from a candidate can optionally close
after a configurable number of consecutive reliable windows without that candidate;
zero disables expiry. The exact candidate ID is used, never a replacement ID. Scan
restart or discontinuity resets tracking, so the former ID is not rebound and a
finite hold can expire. Channel reset, retune and discontinuity clear the channel's
occupancy and missed-window counters. Expiry is applied when the input block is
processed, not as a sample-exact cutoff.

`SpectralSymmetry` provides bounded, deterministic suggestions formed from a
candidate and its immediate frequency neighbours when the three regions do not
overlap and their spacings differ by no more than a supplied tolerance. It does
not search non-adjacent peaks and does not establish a carrier, modulation or
shared transmitter. Inspector uses the smallest reported threshold width as its
spacing-asymmetry tolerance, limits suggestions to 64 and marks truncation.
That tolerance can be wider than one FFT bin when all regions span multiple
bins, so suggestions require inspection and can be coincidental.

An optional user-provided component threshold counts FFT-window samples where
`abs(I)` or `abs(Q)` is at or above that level. It is disabled by default;
whether a threshold represents ADC full scale depends on the source's scaling.
It does not prove clipping, and unobserved samples between FFT windows are not
included in the count.

`CandidateTracker` associates regions by nearest centre within a configured
distance, tracks persistence and reports stale and lost observations. Matching
requires the same detection method and threshold widths within a factor of four;
this prevents obvious exchanges between narrow and coarse observations but can
split a track whose measured width changes abruptly. It uses greedy matching
by ascending compatible pair distance, with track ID and detector
order breaking ties. An augmenting-path pass maximizes the number of compatible
existing tracks retained. The result does not minimize total distance, so crossing,
merging and splitting signals may still be assigned
incorrectly; it does not estimate drift. Reset it on every retune,
rate change or known gap. A lost track is reported once and then removed.
`POSSIBLE_MERGE` marks a matched region and unmatched compatible prior tracks;
`POSSIBLE_SPLIT` marks a matched track and unmatched compatible new regions.
These flags describe ambiguity in the frequency/width association, not proof
that transmitters merged, split or share an identity. They are updated on the
next valid observation and may be retained while an observation is invalid.
When every local noise reference is unusable and no region is detected, the
window is not treated as a missed signal: published tracks are shown as stale,
consecutive-hit counts reset, and evaluated-window counts and missed-update
timeouts do not advance. The snapshot still reports the unreliable bins.
When the track limit is reached, matches to existing tracks are reserved first;
slots freed by expiry are then available to new detections in that same update.
Remaining unmatched detections are admitted in detector order, and rejected
detections are counted. The output can contain both an expired track and its
replacement, so a single update can report more tracks than the retained limit.
Association creates and sorts at most 256 × 1024 compatible pairs per update;
the augmenting-path pass may visit that graph repeatedly. Its cost at the
maximum limits has not been performance-qualified.
Published tracks report detected and evaluated window counts and their first and
last evaluation indices. These counts describe the sampled windows only and do
not establish continuous occupancy between observations. Inspector also shows
their ratio as the observed detection fraction. The first evaluated window is
the first detection: the ratio does not describe any period before the track
was created, and overlapping or skipped windows preclude interpreting it as a
continuous-time duty cycle.
The sampled activity label distinguishes insufficient evidence, detection in
every evaluated window, and intermittent detections. Intermittency may result
from weak signal or interference and is not proof of a transmitted burst.

`StreamingScanner` assembles contiguous windows, with optional overlap or
separation, and uses the first sample
timestamp of each contiguous segment as its time anchor. A sample-index gap
discards the partial window, resets tracks and increments a continuity
generation. Explicit reset is required for retunes and any other changes not
visible in sample indices. The default provider uses a 4096-point Hann FFT and
a hop of `max(4096, round(sampleRate / 4))` input samples. At high sample rates
most samples are not observed by this scanner; short bursts can be missed.
The provider also accepts explicit FFT size (4096 through 131072, power of
two), hop (4096 through 100000000 input samples), local threshold (0.1 to 100 dB),
minimum region width, persistence, missed-window hold and
candidate cap. A hop smaller than the FFT size overlaps windows. The minimum
hop keeps each maximum-size input block within the 32-window per-call limit;
more intensive choices can still cause analysis-only drops under load.
Calls accept at most 131072 samples and 32 windows;
larger workloads must be partitioned. `ScannerIngress` runs the scanner on one
worker and offers a bounded queue. It copies each accepted input block into a
preallocated analysis-owned ring before returning, so it does not retain source
pool buffers. A producer that cannot immediately acquire the ingress lock, or
whose block does not fit the remaining queue/ring capacity, records an
analysis-only drop. The default ingress has 16 queued-block slots and a 1 MiB
IQ ring. Its channel bank permits four channels and 16 MiB of channel-history
payload. Copying is bounded by the maximum 131072-sample block size; its
acquisition-thread cost still requires workload qualification. Shutdown
discards queued copies and waits for the current scan; there is currently no
deadline for a scan already in progress.
Blocks larger than 131072 complex samples are rejected as analysis-only drops;
configure the source to use smaller delivery blocks if this occurs.
Inspector stops the analysis session on disconnect or source updates, and
selected channels can continue while scanning is off. Opening a channel from
the Inspector UI suspends the wideband scanner until the last open channel is
closed; UI-opened channels use an indefinite hold and are never auto-dropped on
signal loss. The engine-level candidate-loss hold remains configurable through
the provider API for candidate-bound channels while scanning continues. A selected channel may
publish a 1024-point Hann preview up to four times per input second after enough
non-transient output is available. Preview bins contain relative linear power;
the UI shows `10 log10(power)` and a frequency axis relative to the channel.
Index gaps discard channel history and invalidate previews from the old
continuity generation. No absolute calibration or signal identity is implied.

Run the numerical tests with `mvn -o -pl analysis -am test` when dependencies
are already cached. `ReplayScanner` uses existing CS16/CF32 file-source
providers for paced, bounded, exploratory replay; its output can omit
observations under load. See `qualification/signal-analysis/DIARY.md` for the
capture commands and results. Automatic artefact detection, confirmed ADC clipping, true burst
occupancy, merge/split semantics and full provider lifecycle qualification remain work in progress; see
`Analyser_Implementation_Prompt.md` for the complete gates.

The [independent provider example](examples/scanner-provider/README.md)
demonstrates SPI registration and lifecycle without claiming signal detection.
It is checked on both the module path and classpath by the deployment tests.
