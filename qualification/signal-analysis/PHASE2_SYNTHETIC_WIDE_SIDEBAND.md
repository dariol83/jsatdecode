# Wide sideband synthetic checks — preregistration

Before implementation is exercised, generate independent complex IQ with 8192
samples at 8192 samples/s. Unless otherwise stated, use a 2000 Hz full channel,
Gaussian I/Q noise standard deviation 0.001, and integer-bin complex tones
with seeded random phases. The algorithm is not given the expected lobe edges.

- Residual carrier at +128 Hz with unit amplitude and two broadband lobes at
  carrier offsets ±200–400 Hz, formed by equal-amplitude 0.01 complex tones at
  4 Hz spacing. Check peak-reference lobe centroids, width, left/right balance
  and integrated carrier-to-selected-sideband power against known tone power,
  allowing for block resolution and Hann leakage.
- Suppressed carrier, centred on the channel: the same broad lobes without the
  carrier. Check both channel-centre reference lobes are found; do not require a
  carrier ratio or infer that the strongest peak is the carrier.
- One-sided lobe, a lobe extending to the channel edge, ideal CW and independent
  complex Gaussian noise. Check missing side, edge flag and no invented broad
  pair for the specified clean CW/noise fixtures. Check a narrow tone is not
  silently described as proof of a broadband modulation.
- Additional deterministic asymmetric and off-bin cases are recorded as
  diagnostics. All results are in relative IQ power; a conditional estimated
  background is used. Interference, filled bands, fading, and reference errors
  may violate its assumptions. Synthetic tests do not qualify real signals.

## Executable fixtures and limits

`WideSidebandObservationTest` exercises these cases directly through the
spectrum provider and checks that broad symmetric evidence can contribute a
ranked residual-carrier alternative. It also checks asymmetric lobes around an
off-bin carrier, the reported passband-edge flag, and 32 independent
noise-only seeds for false paired detections. `WideSidebandSummaryTest` checks
the Inspector's reference, edge and unavailable-data presentation. These are
finite deterministic synthetic cases; a no-pair outcome does not guarantee no
single-sided noise detections or a general false-alarm rate. The equal-amplitude
multitone lobes approximate a broadband spectrum but are not a physical
modulator or a substitute for propagation, receiver filtering, fading and
interference. Independent real captures and live hardware remain necessary to
assess practical detection, bias, false alarms, CPU load and UI behaviour.

A further physical-waveform fixture applies random binary phase modulation to a
300 Hz subcarrier and then phase-modulates a carrier by 0.6 radian. Its carrier
is offset by +128 Hz, with 64 symbols/s at 8192 samples/s. Confirm the
peak-referenced broad regions are present on both sides and centred near the
subcarrier; no exact shape or modulation-index accuracy is claimed.

## Results — 28 December 2026

- Eight wide-sideband JUnit tests passed. The symmetric multitone fixture
  measured centroids −299.1/+299.1 Hz, 90% widths 208/208 Hz, left/right
  balance approximately 0.00 dB and carrier/selected-sidebands ratio 19.91 dB.
  The asymmetric, off-bin fixture measured reference +127 Hz, centroids
  −268.8/+360.0 Hz, asymmetry 91.2 Hz and left/right −1.23 dB. The
  deterministic binary phase-modulated subcarrier fixture detected both broad
  regions; 32 independent noise-only windows produced no detected pair.
- `mvn -pl inspector -am verify` passed using Java 25. The analysis module
  ran 219 JUnit tests and Inspector ran 58 (four desktop lifecycle tests skipped
  without a display); one HackRF source test was skipped without hardware. The
  additional phase-modulated fixture was run separately after that verification.
- The included paced synthetic IIO load reported 1,808 analysis drops with the
  scanner active for each 4,194,304-sample CF32 and CS16 run in this environment;
  the scanner-off cases reported zero. This is a workload observation, not an
  attribution to this change or a real-hardware performance qualification.
  End-to-end load and responsiveness should be measured on target hardware.
