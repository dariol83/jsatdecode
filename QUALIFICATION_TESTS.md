# Qualification test record

## 2026-12-29: analyser development discontinued

The project owner decided to discontinue analyser development and retain the
`analyser` branch for reference. The current results do not provide enough
value or reliability to justify further work at this stage. No further
analyser work is planned unless explicitly requested. Earlier phase plans and
outstanding gates remain a historical record, not a commitment to continue.

The decision followed an exploratory investigation at revision `3b917ac` of
a CryoSat-2 I/Q recording sampled at 500 ksample/s. With a 300 kHz channel and
automatic rate search, 25 selected 8,192-sample windows were passed through
the feature analyser and automatic trial planner. Seven windows included a
residual-carrier PCM/PSK/PM alternative; none produced an automatic PM trial.
For example, at 221 seconds the planner received a 125 kHz rate candidate and
a roughly 58 kHz broad-sideband centroid spacing, rather than the documented
16 kbit/s data rate and 64 kHz subcarrier. In a separate experiment, the
default 10 kHz channel excluded the subcarrier sidebands.

These are limited observations from one recording and selected windows, not a
statistical assessment or a completed qualification gate. The original
Inspector session's channel settings are unknown; the capture and diagnostic
programs are not included in the repository. No implementation or test-suite
run was performed for this documentation decision.

## 2026-12-26: Phase 2 continuation

See [`qualification/signal-analysis/PHASE2_CONTINUATION_20261226.md`](qualification/signal-analysis/PHASE2_CONTINUATION_20261226.md)
for the additional implementation, synthetic matrices and remaining Phase 2 work.

## 2026-12-26: initial Phase 2 and channel bandwidth

See [`qualification/signal-analysis/PHASE2_IMPLEMENTATION_20261226.md`](qualification/signal-analysis/PHASE2_IMPLEMENTATION_20261226.md)
for the implemented slice, verification and outstanding Phase 2 requirements.
Phase 2 is not complete or qualified.

## 2026-12-25: single-channel UI, one-shot channel dialog, sensitivity control

UI changes per user review: (1) **Open channel...** is now a single dialog with
one editable row per selected candidate (offset + full passband columns); the
selected row opens the single channel. (2) **Change channel...** modifies the
open channel's offset *and* bandwidth in one dialog, via a new
`Session.reconfigureChannel(id, request)` API implemented in `ChannelBank`
(ID and candidate binding preserved, filter/history restart, generation
advances). (3) A **Sensitivity (dB above noise)** spinner sits in the scanner
panel and updates the stored threshold directly. (4) The channel table was
removed (`ChannelTableModel` deleted): the UI manages one channel, shown as a
status line plus spectrum; opening a channel replaces the current one. Spec §4
rows updated accordingly. Coverage: `ChannelBankTest.reconfigureKeepsIdAndCandidateBindingAndRestartsHistory`,
updated `InspectorWindowDesktopTest` (single multi-row open dialog,
change-channel dialog, sensitivity spinner, hold=0), and the lifecycle desktop
test. Full reactor `mvn verify`: BUILD SUCCESS, exit 0 (analysis 113 tests,
Inspector 44 JUnit tests plus all desktop/exec mains).

## 2026-12-25: UI-opened channels suspend scanner and are never auto-dropped

Follow-up to the §5.0 decision 7 change after a UI report: opening a channel
from a selected candidate row (candidate-bound, finite hold) left the
scanner running and the channel was auto-removed when the candidate was
lost. Decision 7 now covers **any** channel opened through the Inspector UI
(manual offset or candidate row): opening one suspends the wideband
scanner, closing the last open channel resumes it if it was running, and
UI-opened channels use an indefinite hold (the hold prompt was removed from
the UI; the engine/API candidate-loss hold remains configurable). The
scanner toggle is disabled while any channel is active. Coverage:
`DiscoveryLifecycleDesktopTest.openingChannelSuspendsScannerAndClosingLastChannelResumesIt`
(manual and candidate-row paths, suspend/resume, toggle state, hold=0) and
`ChannelBankTest.indefiniteHoldCandidateChannelIsNeverDroppedOnSignalLoss`
(engine never expires a hold-0 candidate channel across 10 signal-less
windows). Full reactor `mvn verify`: BUILD SUCCESS, exit 0 (analysis 112
tests, Inspector 44 JUnit tests incl. the updated desktop test).

## 2026-12-25: manual-channel scanner suspend/resume (spec §5.0 decision 7)

Spec change implemented: activating a manual channel suspends the wideband
scanner; closing the last manual channel resumes it if it was running;
candidate-bound channels do not suspend it; manual channels are never
auto-dropped on signal loss (engine already exempts `candidateId == 0` from
the hold, covered by `ChannelBankTest`). Implemented in `JSatInspector`
(suspend on manual open, resume on last manual close, explicit start/stop
clears the suspension) and reflected in the UI (scanner toggle disabled
while a manual channel is active, status message on pause/resume).
`DiscoveryLifecycleDesktopTest.manualChannelSuspendsScannerAndClosingItResumesScanning`
verifies the full sequence on a virtual desktop against the real receiver
and production scanner: start → manual open (suspended, toggle off+disabled)
→ close (resumed) → candidate open (still scanning) → close. Full reactor
`mvn verify`: BUILD SUCCESS, exit 0 (Inspector 44 JUnit tests incl. the new
desktop test, analysis 111 tests).

## 2026-12-25: sustained default-load replay through the real receiver path

`SustainedDefaultLoadTest` (new exec test in the Inspector module) runs 1,024
paced IIOD reads of 16,384 complex 4 Msps samples through the real
`InspectorReceiver`, factor-2 software decimator, IQ recorder and production
`jsatdecode.local-median` scanner session at default settings
(4096-point FFT) plus four 25 kHz decimation-32 channels, for both CF32 and
CS16, scanner OFF and ON. Linux x86-64, OpenJDK 25.0.5.1, shared host.

- OFF/ON recordings were byte-identical for both formats at 8,388,608 effective
  2 Msps complex samples each; recorder and source failure counters clean;
  source pool drained with zero outstanding leases, exhaustions and invalid
  releases; all accepted analysis blocks processed before close.
- Exact drop accounting held: offers 4,096 = accepted + dropped in every ON
  run. Measured analysis drops: CF32 ON 3,306 accepted 790 (cold first run);
  CS16 ON 26 accepted 4,070 (warm). OFF-run producer lag was 44–311 ms, so the
  simulated producer itself lagged on this shared host; these are not
  controlled reference-host numbers.
- Gate impact: this strengthens P1-G06's synthetic evidence (byte-exact
  recorder preservation under sustained scanner + four-channel load with exact
  drop accounting through the unchanged receiver path). It does **not**
  close P1-G06/P1-G07: the sustained drop counts at default settings on this
  host confirm the channel-extraction hotspot finding, and a zero-drop or
  bounded-drop claim still requires a defined reference computer and a
  physical SDR workload (P1-G08).

Full reactor `mvn verify`: BUILD SUCCESS, exit 0 (analysis 111 tests,
Inspector 43 JUnit tests plus all exec mains including the new 36-check run).

## 2026-12-25: broader Phase 1 stress and synthetic matrices

Three new deterministic test classes extend the Phase 1 evidence without
hardware, real captures or a Windows host; all tolerances were fixed before
running. Linux x86-64, OpenJDK 25.0.5.1, Maven 3.10.2.

- `ScannerLifecycleStressTest` (P1-G05): four sessions with interleaved
  feeders and 1,000 retune/scan-toggle/open-close cycles each, with exact
  per-session offer accounting (accepted + dropped == offered), full drain
  and worker-leak checks; 200 rapid open/offer/scan-toggle/close cycles; a
  saturated single-slot ingress against a one-window-per-block worker
  (300 leased offers) verifying drop-category accounting
  (lock+queue+budget == dropped), zero outstanding source-pool leases after
  every offer and after close, and drain to processed == accepted; and a
  cross-session gap test where a 1,024-sample gap resets only the affected
  session (new generation, no reused track ID) while the other session is
  unchanged. Finite stress, not an exhaustive proof of all thread schedules.
- `PhaseOneDetectionMatrixTest` (P1-G03): three-tone mixtures at both
  frequency signs fully tracked (10 seeds each), resolvable close tones
  (100/130 Hz) producing two distinct tracks, a half-window burst detected once
  (NEW/STALE/LOST, one detected window, no false local-median tracks), faster
  drift (10 bins/window) retaining a single track identity, an extended
  CW recall/false-track sweep (complex-input SNR −7.45 to 9.03 dB; only the
  9.03 dB row is a mandatory 20/20 with zero false tracks), and a DC-area
  suspect mask that labels the overlapping candidate (`DC area`) while the
  unmasked 200 Hz candidate stays clean.
- `ChannelExtractorMatrixTest` (P1-G04): decimation factors 16 and 32 alias
  rejection (max aliased power 1.93e-14, pass power error 3.8e-06), varied
  block partitions (sizes 1..333) matching whole-block output exactly, and
  parameter-validation rejections. Finite configurations, not a bound for
  every supported parameter combination.

Results: `mvn -pl analysis -am test` — 111 analysis tests, 0 failures, 0 errors,
0 skipped. Full reactor `mvn verify` — BUILD SUCCESS, exit 0; Inspector 43
tests, 0 failures. (`mvn -o clean verify` is not runnable in this
environment: maven-jar-plugin 3.5.1 was not cached and a core exec test
needs non-clean target state; `mvn verify` covers the same gates here.)
Gate impact: P1-G03/G04 now cover a broader stated matrix; P1-G05 has
stronger multi-session, rapid-lifecycle, saturation-accounting and
epoch-isolation evidence. P1-G01 (Windows), P1-G06/P1-G07 (reference-host
sustained load) and P1-G08 (real captures/live SDR) remain as previously
documented. These are synthetic regression results, not qualification
against real signals.

## 2026-12-24: concurrency and performance follow-up

See [`qualification/signal-analysis/PHASE1_CONCURRENCY_PERFORMANCE_20261224.md`](qualification/signal-analysis/PHASE1_CONCURRENCY_PERFORMANCE_20261224.md)
for the latest session, source-update and load investigation, plus remaining
qualification work. Full qualification remains open.

## 2026-12-24: additional non-hardware qualification

See [`qualification/signal-analysis/PHASE1_SYNTHETIC_EXTENDED_20261224.md`](qualification/signal-analysis/PHASE1_SYNTHETIC_EXTENDED_20261224.md)
for the latest synthetic, simulated-source, graphical and load results, the
coarse-detector corrections, and the remaining gate work. This assessment
supersedes earlier status interpretations below. Full qualification remains open.

## 2026-12-23: expanded synthetic qualification

See [`qualification/signal-analysis/PHASE1_SYNTHETIC_20261223.md`](qualification/signal-analysis/PHASE1_SYNTHETIC_20261223.md)
for the current gate-by-gate evidence, fixes, commands, synthetic performance
results and remaining work. This newer assessment supersedes earlier status
interpretations below. Full qualification has not been achieved.

## 2026-12-23: Phase 1 scope decisions and implementation

The decisions in §5.0 of `Analyser_Implementation_Prompt.md` supersede the
earlier scope interpretations in this historical record. The selected Phase 1
implementation now includes explicit known/unknown usable-span handling,
tentative unresolved-peak and coarse-parent links, channel sampled occupancy,
and a configurable candidate-ID hold. Inspector supports replay through existing
file sources; a headless product mode is not required. The earlier references
below to continuous-time occupancy, headless product mode, and the six resolved
points as outstanding implementation gaps describe the status at those dates,
not the current agreed scope.

Synthetic checks cover usable-span metadata and boundaries, multiple versus
single peaks, bounded geometric links, occupancy, invalid and truncated windows,
candidate loss and recovery, and a public-provider IQ sequence that opens a
channel and observes its expiry. These checks do not qualify sensitivity,
identity association, coverage under interference, real receivers, performance
under sustained load, or the end-to-end Phase 1 gates. The qualification gate
table below remains authoritative until the outstanding qualification is run.

On Linux x86-64 with Java 25.0.5.1 and Maven 3.9.11, `mvn clean verify`
passed the full reactor, including integration and deployment checks. Two
Inspector desktop tests were skipped without a graphical display, and one
HackRF test was skipped without hardware. The build is regression evidence,
not qualification against real captures or live operating conditions.

## 2026-12-23: synthetic receiver and graphical verification

- Revision `efe9ed07c03347c8730caad079685e1e11925a63`, Linux x86-64,
  Temurin 25.0.5.1 and Maven 3.9.11. The synthetic local-IIOD receiver
  comparison passed for both CF32 and CS16 with scanning off and on, checking
  the independently generated recorder bytes and scanner input acceptance.
- A dummy Xorg display over local TCP was run in the test process namespace;
  `mvn -o -pl inspector -am verify` exited 0 with all 39 Inspector JUnit tests,
  including both `DiscoveryLifecycleDesktopTest` tests, executed without skips.
  The separate HackRF hardware-dependent test remained skipped.
- On the same kind of virtual display, the optional `InspectorWindowDesktopTest`,
  `InspectorApplicationDesktopTest` and `DropSampleTestDesktopTest` main classes
  all exited 0. The window smoke was extended and rerun to exercise the channel
  retune dialog and the off-by-default Gaussian-noise option. These checks cover
  rendering, controls, settings, lifecycle, modal cancellation and sorting; they
  do not establish live hardware or sustained-load responsiveness.

## 2026-12-23: synthetic matrix and candidate lifecycle

- Starting revision `88d9e7af41e2a23eaab61f8523b479058f6fb129` on
  `analyser`; Linux x86-64, Temurin 25.0.5.1 and Maven 3.9.11.
- A full-capacity transition can report 256 LOST tracks and 256 new tracks
  together. The public snapshot now accepts 512 events while retained tracks
  remain limited to 256. A regression checks this transition and the bound.
- Association starts with distance-ordered compatible pairs and then uses an
  augmenting-path pass to maximize the number of retained tracks. It does not
  minimize total distance or establish identity. Synthetic two-tone and 500
  fixed-seed four-by-four graphs checked against exhaustive matching exercise
  the association, including a case where greedy matching loses a track.
- `mvn -o -pl analysis -am test` exited 0: 58 analysis JUnit tests, no failures
  or skips. The additional fixtures include noise-only, two tones including DC,
  drift, rectangular-pulse BPSK, and aliased-tone rejection for decimations 2,
  4 and 8 with both mixer signs. These are representative cases, not the full
  required Phase 1 matrix. A single unwarmed dense 256-by-256 association took
  337 ms in this environment; this is not a live performance qualification.
- The fixed-seed CW sweep used four 1024-sample observations, rectangular FFT,
  25 dB local-median threshold and two-window persistence. For complex-input
  SNR -9.03, -3.01, 3.01 and 9.03 dB respectively, final-window recalls were
  0/20, 20/20, 20/20 and 20/20, with zero other persistent tracks observed in
  each set. These are fixture-specific measurements, not sensitivity limits.
- The synthetic additions and lifecycle fixes do not close all the Phase 1
  implementation and gate gaps listed below. No real-capture or hardware
  qualification was performed in this run.
- Remaining work includes broader validation of the opt-in Gaussian-noise SNR
  estimate and related-sideband group evidence. Live manual channel offset
  changes are implemented; automated drift following is not. Merge/split warnings are
  association ambiguities, not conclusive transmitter events. The sampled-activity display does not establish true burst
  boundaries or continuous-time occupancy. These are implementation gaps,
  not merely unexecuted real-capture tests.
- After adding the distinct-nearest fast path, one run of the 256-by-256
  synthetic association measured 4.477 ms for distinct nearest regions and
  106.311 ms for fully ambiguous regions. These are individual unwarmed JVM
  observations, not a statistically controlled or live performance result.
- Inspector's table flags intersecting candidate regions without asserting a
  physical relationship, and shows sampled detection fraction and activity.
  The fraction is not continuous-time duty cycle; intermittent observations
  can result from missed detections as well as a genuinely bursty signal.
- A window with no valid local references and no detections no longer consumes
  a track's missed-update hold. It reports existing tracks stale and resets the
  consecutive-hit count; observation counts and timeouts do not advance. A
  synthetic zero-input window followed by recovery verifies this behaviour.
- Channel power is now computed only over valid output samples, excluding FIR
  startup transients. An explicit provider-discovery cancellation check avoids
  returning partial registrations after interruption. Headless regression
  tests cover these changes and the Inspector candidate table.
- The local detector now exposes separate peak-to-median and integrated
  excess-to-median ratios. Optional threshold-band SNR converts median to mean
  under a user-selected, locally flat Gaussian-noise assumption; it is off by
  default and not a calibrated or whole-signal SNR. Across 40 fixed-seed,
  rectangular-window CW trials, the measured mean was 47.069 dB against the
  47.093 dB theoretical bin SNR (1.5 dB tolerance). This is one easy model,
  not validation under coloured noise, interference or weak detections.
- A local reference greater than four times the unmasked global median is now
  conservatively marked suspect; the candidate remains visible, but its
  noise-relative ratios and SNR estimate are withheld. A fixed-seed broadband
  signal plus a strong embedded tone exercises that case. The heuristic also
  flags coloured noise and cannot detect an entirely occupied spectrum.
- Manual channel retuning preserves NCO phase while clearing the selected
  channel's FIR history and retained IQ, incrementing its generation and
  marking startup transients. The other channels and source tuning are
  unaffected. Synthetic tests cover positive offsets, a non-decimation-aligned
  transition, arbitrary 37-sample partitioning, Nyquist rejection and channel
  independence. `mvn -pl analysis -am test` exited 0 with 74 analysis JUnit
  tests, no failures or skips, on Temurin 25.0.5.1 / Maven 3.9.11, Linux x86-64.
- The clean full reactor `mvn clean verify` exited 0 on the combined code,
  including integration and deployment. The HackRF hardware test and two
  graphical Inspector tests were skipped. The environment had no display and
  denied Unix-domain sockets, preventing a local virtual X server. An earlier
  run in this work failed an existing fixed-180-ms core UI coalescing check;
  the clean run passed it without changing that test.
- A later `mvn -o -pl inspector -am verify` exited 0 after extending the
  synthetic local IIOD receiver test to run with the scanner off and on for
  both CF32 and CS16. In each case the actual receiver/decimator/recorder path
  produced the independently generated expected bytes; scanner-on confirmed
  analysis accepted data. This short non-overloaded network workload does not
  replace a realistic sustained slow-analysis recorder qualification.
- Possible merges and splits are explicitly flagged as association ambiguity.
  A bounded geometric symmetry helper reports separated adjacent triplets,
  with a result cap and truncation indication. Neither establishes a common
  transmitter or identifies a carrier. Synthetic merge, split and three-tone
  tests exercise these indications.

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
