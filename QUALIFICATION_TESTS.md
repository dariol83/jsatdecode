# Qualification test record

## 2026-12-23: frequency-ordered candidate association

- Starting revision `947276684807e0aea3b62b1298f6d713ff0acb8d` on
  `analyser`. Compatible track/region pairs are now considered in increasing
  frequency distance, with deterministic tie breaking. This avoids assigning a
  stationary candidate's exact match to a stronger, more distant detection.
- The predeclared synthetic fixture uses two noisy complex CW signals at
  100 and 110 Hz at 1024 samples/s. The stronger signal moves to 108 Hz in
  the second rectangular 1024-sample window; the stationary 110 Hz signal
  must retain its track ID. A separate direct association regression checks
  the corresponding 100/110 to 108/110 transition.
- Linux x86-64, Temurin 25.0.5.1 and Maven 3.9.11: `mvn -o -pl analysis -am
  test` exited 0; 47 analysis JUnit tests, no failures or skips. Full reactor,
  live hardware and desktop tests were not run for this change.
- This remains a greedy association, not a global assignment or evidence of
  transmitter identity. Maximum pair count and lack of maximum-load performance
  qualification are documented in `analysis/README.md`. These checks do not
  close the broader Phase 1 implementation or quality gates listed below.

## 2026-12-23: tracker consecutive-hit reporting

- Starting revision `be5f4857115de5ee54e0daeb71401e692b76f0ec`. A missed
  observation now resets the consecutive-hit count to zero, including on the
  LOST event; a reacquired retained track keeps its ID and starts at one.
- On Linux x86-64, Temurin 25.0.5.1 and Maven 3.9.11, `mvn -pl analysis -am
  test` exited 0: 45 analysis JUnit tests, no failures or skips. This includes
  direct stale, lost and reacquisition assertions. The full reactor was not
  rerun for this change. Phase 1 gates remain unqualified as described below.

## 2026-12-23: bounded tracker replacement regression

- Starting revision `51a254c8060b6795d38c8287fff94e2bd44c96d7`, clean
  `analyser` checkout; Linux x86-64, Temurin 25.0.5.1 and Maven 3.9.11.
- Starting revision: `mvn clean verify` exited 0. HackRF's hardware test and
  two Inspector desktop tests were skipped; this was a headless environment.
- When the track limit was reached, an expiring track occupied its slot until
  after unmatched detections had been rejected. Matching now reserves existing
  tracks before retiring expired tracks, then admits new detections into freed
  slots in detector order. A lost track and its replacement can both appear in
  one result. Unexpired and matched tracks are not displaced.
- `mvn -o -pl analysis -am test` exited 0: 44 analysis JUnit tests, no failures
  or skips. New checks cover expiry/replacement, protection of a match that
  follows a stronger unmatched detection, and a deterministic two-window IQ
  sequence switching from 100 Hz to 200 Hz at 1024 samples/s. The latter uses
  a fixed noise seed and exercises the FFT, detector and tracker together.
- After the change, `mvn -o clean verify` exited 0 for the full reactor,
  including integration and deployment. The same HackRF hardware test and two
  Inspector desktop tests were skipped. This is a regression-build result,
  not Phase 1 acceptance.
- This change does not complete Phase 1. The gate statuses below remain in
  effect: the broader detection and lifecycle matrices, desktop and live
  performance, and independently referenced real-signal qualification have
  not been completed in this environment. No Phase 2 work was started.

## 2026-12-22: Phase 1 scanner integration and channel preview

- Working revision: baseline `c988a3e` on branch `analyser`, plus uncommitted
  Phase 1 changes. The supplied capture paths and 1 Msps rates are recorded in
  `Analyser_Implementation_Prompt.md` and the qualification diary.
- The broadband fixture initially failed at 48 bins instead of 64: its last
  16-bin group was rejected because one bin contained 56.5% of that group's
  power. The coarse check now excludes the strongest bin when evaluating the
  remaining energy. The 64-bin fixture, noise-only controls and adjacent-tone
  control pass. A second regression exposed that the coarse path ignored the
  configured minimum width; it now honors the bound.
- A zero-power channel initially displayed `MONITORING` once samples were
  available. A dedicated JUnit test reproduced the error; zero-power input now
  remains `WAITING_FOR_EVIDENCE`.
- `mvn -o -pl analysis -am verify`: exit 0 after these fixes, 30 analysis JUnit
  tests, no failures or skips. This includes overlapping-window partition and
  work-limit tests, configurable FFT coordinate checks, and an extracted-channel
  spectrum test with a 125 Hz residual tone and continuity invalidation.
- `mvn -o -pl inspector -am verify`: exit 0 after scanner settings and preview
  integration; the HackRF hardware-dependent test was skipped. The later coarse
  minimum-width fix was rechecked with the analysis command above. The opt-in
  `InspectorWindowDesktopTest` exited 0 after exercising scanner settings
  apply/reset, selection, channel preview and existing controls.
- Both supplied recordings were compared with an independently computed SciPy
  channel extraction for one short segment each. The GGAK maximum complex error
  was 6.9998e-12; Hinode was 1.2138e-10. Both runs had zero observed analysis
  block drops for these short workloads. This validates only the specified
  channel calculations, not channel identity, detection recall or live
  performance. Commands, parameters, segment hashes and results are in
  `qualification/signal-analysis/DIARY.md` and its JSON files.

| Gate | Current status | Remaining evidence or implementation |
|---|---|---|
| P1-G01 | NOT QUALIFIED | Final full-reactor verification and all launch/preference preservation checks on the final revision. |
| P1-G02 | NOT QUALIFIED | Independent example passes module-path and classpath deployment checks; complete cancellation/failure coverage remains. |
| P1-G03 | NOT QUALIFIED | Complete predeclared signal, burst, overlap and SNR matrix; masks and quality flags. |
| P1-G04 | NOT QUALIFIED | Complete filter/alias and parameter-bound qualification beyond the tested fixtures. |
| P1-G05 | NOT QUALIFIED | Full lifecycle, overload and multi-session epoch tests. |
| P1-G06 | NOT QUALIFIED | End-to-end recorder off/on comparison under slow analysis and realistic load. |
| P1-G07 | NOT QUALIFIED | Complete desktop and responsiveness matrix; smoke checks alone do not satisfy the gate. |
| P1-G08 | BLOCKED | Verified tuning/channel reference data and live SDR workload. |

These statuses are not approval to proceed to Phase 2.

## 2026-12-22: source-pool isolation and overlapping tracks

- The one-buffer source-pool fixture initially failed: the scanner retained the
  source's only lease while its worker processed a block, preventing the next
  acquisition. Ingress now copies accepted IQ into a bounded analysis-owned ring
  and does not retain source-pool claims. The regression and a poisoned-buffer
  reuse test pass; ring wraparound preserves the expected scanner observations.
- A recorder comparison deliberately saturated analysis and verified byte-exact
  CF32 and CS16 output against analysis-off runs. The first attempt to run this
  test failed with `IllegalAccessError` because the test directly accessed the
  optional analysis module. Using the public scanner service preserved the
  module boundary and the focused test rerun passed. This is a synthetic direct
  recorder/analysis check, not a live source or end-to-end performance claim.
- Two overlapping-track fixtures initially exchanged IDs when region power
  order changed. Matching now requires the same detector method and widths
  within a factor of four; both fixtures pass. Fast width changes and other
  overlap cases can still split or misassociate tracks.
- `mvn -o -pl analysis -am verify`: exit 0 after these changes; 35 analysis JUnit
  tests passed. The focused Inspector/analysis regression command also exited 0.
- The four-channel GGAK replay was repeated once after the copy change: 1221
  blocks accepted and processed and zero observed analysis drops. This is one
  unwarmed exploratory run; no recorder, CPU, memory or live-hardware comparison
  was made. Both short real-capture channel exports remained byte-identical to
  the independently checked outputs. Details are in the qualification diary.

## 2026-12-22: initial signal-analysis periodogram

- Starting revision: `c988a3e` on branch `analyser`; Java 25.0.2, Maven 3.10.0, Windows 11 amd64.
- `mvn -o -pl analysis -am -DskipTests compile`: exit 0.
- `mvn -o -pl analysis -am test`: exit 0; three new JUnit tests, zero failures or skips. These cover signed bin locations, tone power, Hann integrated power and invalid samples; existing API tests also ran.
- `mvn -o clean verify`: exit 0 after adding the module; includes the existing integration and deployment checks. The HackRF hardware-dependent test was skipped.
- This is a partial Phase 1 implementation. P1-G01–P1-G08 have not been qualified for it. No manual desktop, real capture, or live performance checks were run for this change.

## 2026-12-22: initial channel extraction primitive

- `mvn -o -pl analysis -am -DskipTests compile` and `mvn -o -pl analysis -am test`: exit 0. Six analysis JUnit tests passed in the latter, including three extractor tests.
- Synthetic checks cover positive and negative 1500 Hz mixer offsets at 8 kHz, factor-four decimation and 37-sample partitioning; outputs matched the unpartitioned run exactly. A 1600 Hz out-of-channel tone was below -60 dB power for the tested 600 Hz cutoff, 127-tap filter. The tests also check reset after a gap and startup transient count.
- This does not establish passband ripple, all stopband frequencies, performance, timestamps, or usable-band validation. P1-G04 is not passed. Neither external recording has been processed or qualified.

## 2026-12-22: initial detector and tracker

- `mvn -o -pl analysis -am -DskipTests compile` and `mvn -o -pl analysis -am test`: exit 0. Ten analysis JUnit tests passed; the four new tests exercise a fixed-seed noise-only control, two separated tones, output capping, zero-noise reference, persistence, tracking, loss and reset.
- These are narrow synthetic checks, not the P1-G03 reference suite. Broad/modulated signals, bursts, overlap, calibrated accuracy, false-alarm rates across SNRs, realistic drift and real recordings remain untested. P1-G03 and P1-G05 are not passed.

## 2026-12-22: streaming scanner and ingress

- `mvn -o -pl analysis -am test`: initially exit 1 because independently rounded block timestamps differed by one nanosecond for partitioned input. Anchoring each continuous segment to its first timestamp corrected the issue; the rerun exited 0 with 15 analysis JUnit tests, zero failures or skips, plus existing API checks.
- Tests cover arbitrary block partitioning, timestamp and tracking equivalence, gap reset, bounded work rejection, leased-buffer release, backing-capacity budget rejection and worker failure cleanup. P1-G05 and P1-G06 are not qualified: source/recorder integration, saturation under realistic load, rapid lifecycle changes and hardware pool headroom remain untested.
- After the API and ingress changes, `mvn -o clean verify` exited 0 for the full reactor, including existing integration and deployment checks. The HackRF hardware-dependent test was skipped. This is a regression-build result, not Phase 1 acceptance.

## 2026-12-22: Inspector effective-rate tap

- `mvn -o -pl inspector -am -DskipTests compile`: exit 0.
- After adding a test-scoped analysis dependency, `mvn -o -pl inspector -am -Dtest=DiscoveryTapTest -Dsurefire.failIfNoSpecifiedTests=false test` exited 1 before Inspector tests: its existing dependency-copy execution requires reactor dependencies to have been packaged (MDEP-187). The same command through `verify` exited 0; four JUnit tests passed and the existing Inspector receiver/recorder checks also ran.
- Tests exercise legacy and leased effective-rate delivery, retained lease ownership, failure isolation and a test-only scanner connection. This is an internal acquisition hook only: no production component installs it, and there is no UI or provider integration. Recorder byte comparison with an active production scanner, retune epochs, overload, real captures and P1-G01–P1-G08 remain unqualified.

## 2026-12-22: source provider discovery baseline

- Baseline: `01bd496eae1df74f535ba53e947f2cf8c6e12e04`, branch `analyser`; Windows 11 amd64, OpenJDK 25.0.2, Maven 3.10.0.
- Before the fix, `mvn clean verify` and `mvn -pl inspector -am verify` both exited 1 in `FileSourceTest.discovery`: its exact provider set omitted the HackRF provider added to the core test dependencies. Neither command reached Inspector.
- After updating the expected set, `mvn clean verify` and `mvn -pl inspector -am verify` both exited 0. The reactor included provider integration and deployment checks. The HackRF hardware-dependent test was skipped; no live hardware qualification is claimed.
- This verifies the existing build and discovery contract; it does not qualify or implement the proposed signal-analysis framework.
