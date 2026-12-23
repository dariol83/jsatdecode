# Signal analysis (work in progress)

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
odd-length Blackman-windowed sinc low-pass FIR before integer decimation. Its
blocks map each output to its input emission index and report the group delay
and count of startup-transient samples. It rejects a sample-index gap until
reset. Its cutoff is the nominal sinc cutoff, not a guaranteed passband edge;
the caller must independently verify transition margin, usable receiver band,
and attenuation for each chosen configuration. `ChannelBank` adds bounded
history, source-derived timestamps and continuity resets. It tests each chosen
filter at 65 passband and stopband points for 0.5 dB passband and 60 dB stopband
targets; this sampled check is not a proof over all frequencies. The tests
check one 8 kHz/4 decimation configuration with a 600 Hz cutoff and 127 taps;
they do not qualify all parameter choices.

`SpectralDetector` compares each linear-density bin with a guarded local median
of neighbouring bins. It groups consecutive bins above the configured ratio;
its width is the threshold extent, not a 99% occupied-bandwidth measurement.
The centroid is weighted by power above the local median. It reports invalid
noise-reference bins and caps output regions, retaining the strongest excess
power first. A separate coarse path compares groups of 16 bins with the global
median after removing each group's strongest bin; two consecutive elevated
groups are required. The coarse path is vulnerable to occupied and coloured
spectra, and its extent is quantized in 16-bin groups. A local median can be contaminated by broad signals or adjacent
interference; zero reference power produces an invalid reference rather than
an infinite SNR. User-supplied relative-frequency masks label overlapping
candidates as suspect without hiding them or modifying IQ. Masked bins are
excluded from local and global noise references. If too few local reference
bins remain, affected bins are marked unreliable; the coarse reference is
unavailable when fewer than one quarter of the spectrum, or fewer than the
configured reference-bin count, remains unmasked. The detector does not estimate
SNR, classify signals, perform averaging, distinguish overlapping peaks or
calculate burst occupancy.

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
order breaking ties. This greedy assignment is not a global optimum, so crossing,
merging and splitting signals may still be assigned
incorrectly; it does not estimate drift. Reset it on every retune,
rate change or known gap. A lost track is reported once and then removed.
When the track limit is reached, matches to existing tracks are reserved first;
slots freed by expiry are then available to new detections in that same update.
Remaining unmatched detections are admitted in detector order, and rejected
detections are counted. The output can contain both an expired track and its
replacement, so a single update can report more tracks than the retained limit.
Association creates and sorts at most 256 × 1024 compatible pairs per update;
its cost at the maximum limits has not been performance-qualified.
Published tracks report detected and evaluated window counts and their first and
last evaluation indices. These counts describe the sampled windows only and do
not establish continuous occupancy between observations.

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
selected channels can continue while scanning is off. A selected channel may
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
