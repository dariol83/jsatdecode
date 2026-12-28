# Noise, SNR and interference diagnostics — synthetic plan

Use deterministic 8192-sample complex IQ at 8192 samples/s and a 2000 Hz full
analysis band. Before tuning, exercise the following controls through the
spectrum provider and Inspector summary:

- Independent zero-mean white complex Gaussian noise windows, and a known
  in-band single carrier plus noise: check noise/SNR estimates and that ordinary
  spectral variation is not routinely flagged. The carrier may itself be the
  desired signal and must not automatically be called interference.
- Two well-separated in-band carriers plus noise: report multiple concentrated
  lines, their offsets and relative strengths as possible interference or
  overlapping signals, without asserting transmitter identity.
- A deliberately coloured noise background or a wide occupied subsection:
  detect substantial differences between in-band subregion medians and mark
  the flat-noise assumption suspect, retaining raw conditional measurements.
- Noise with a short, strong burst: report possible impulsive activity and
  reduced SNR applicability, while explicitly allowing desired bursts/fading.
- Noise-only, zero input, insufficient spectral bins, out-of-band tones and
  independent noise seeds: no invalid numeric results, no fabricated evidence,
  explicit insufficient assessments where appropriate.
- Independent Gaussian broadband signal plus Gaussian noise has the same
  distribution as stronger Gaussian noise: no single-window test can separate
  them. Document that a passing flatness check cannot prove the true noise
  level or the absence of interference.

## Results — 28 December 2026

The six automated synthetic-analysis tests passed, including a known carrier's
conditional noise/SNR against its generated power, a second independent line,
a coloured background, an occupied broad subsection, a short noise burst,
zero data, a narrow passband, and a tone outside the passband. In 32 separately
seeded Gaussian-noise controls, 0 were flagged uneven, 0 impulsive, and 0
passed the empirical integrated-excess contrast screen. This finite set is not
a false-alarm guarantee. Three Inspector summary tests cover suspect, low
contrast, missing and unavailable results. Existing Phase 2 feature tests
passed alongside them.

The full `mvn -pl inspector -am verify` regression passed before the final
low-contrast screen; the final implementation was then rerun with the targeted
analysis and Inspector tests through `package`. A subsequent multiple-line
SNR caution was rerun with the targeted analysis tests. The full regression skipped four
desktop lifecycle tests in the display-free environment and one HackRF test
without hardware. The paced simulated IIO workload reported analysis drops with
the scanner enabled, including 1,808 drops in each 4,194,304-sample CF32/CS16
stress run, and 116 CF32 / 2 CS16 drops in the 8,388,608-sample default-load
runs; scanner-off runs recorded none. These observations do not attribute drops
to this change or establish real-hardware performance. Confirm thresholds,
noise/SNR bias, overlapping signals, impulse response and resource use with
independent captures and live hardware before formal qualification.
