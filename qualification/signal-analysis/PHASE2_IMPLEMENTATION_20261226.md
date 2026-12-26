# Phase 2 implementation and verification — 26 December 2026

## Baseline and user decisions

Started from the updated `analyser` branch `f538cdc` after fast-forwarding the
local clean checkout. Unfinished prior local qualification changes were saved in
an unrelated Git stash before the update and were not applied to this branch.
The user explicitly directed Phase 2 development while Phase 1 remains open and
asked for a single UI channel after scanner activation. The `mvn clean verify`
baseline on Java 25.0.2 / Maven 3.9.11, Linux x86-64 and a virtual X display
passed; the hardware-dependent HackRF test was skipped. Previously documented
Phase 1 real-capture and hardware qualification remain open, not passed.

## Bandwidth and workflow

The open-channel table could retain the old model value if OK was pressed while
a cell editor was still active. The dialog now commits the active cell first.
Channel reconfiguration already rebuilds the extractor; a two-tone regression
checks that 4 kHz and 20 kHz full passbands actually reject/pass an 8 kHz tone
respectively. The channel plot now zooms to the requested full passband without
changing the FFT bins or their real resolution; previously it displayed the
full channel output sample-rate span, which can remain unchanged across nearby
passband requests. UI actions now require the scanner to have been started and
accept one open-channel request at a time.

## Scope implemented

The initial service-loaded feature SPI, bounded coalescing execution, channel
generation checks, generic evidence display/export and seven independent feature
providers are described in `analysis/docs/phase2_rf_features.md`. The retained
results are observations or explicitly tentative alternatives, not validated
modulation, symbol rate or decoded data. The independent provider example was
compiled against the public API and exercised through the standard channel
engine on both the Java module path and classpath.

## Verification

- `mvn clean verify` on the updated code passed before the final missing-provider
  safeguard. A subsequent clean run of the final code failed the previously
  observed unrelated constellation UI timing assertion. A repeat `mvn verify`
  on the final code passed on Linux / Java 25 with a virtual X display: analysis
  ran 129 JUnit tests and Inspector ran 43, without skips; the hardware-dependent
  HackRF test was skipped. The deployment checks passed. The intermittent failure
  is retained as a qualification limitation, not silently counted as a pass.
- The targeted analysis tests covered nine Phase 2 feature fixtures, four
  provider failure/coalescing/fusion tests, two modulation-fusion tests and the
  channel-bank tests. A desktop smoke main
  exercised editing a still-active bandwidth cell and exited 0. A two-tone
  extraction test independently checks the changed passband's actual output.
- The API-only external example was compiled separately and delivered evidence
  through the production channel engine on both the Java module path and the
  classpath. The example uses synthetic IQ, not a radio or recording.
- An intermediate Inspector run failed one old button-enabled expectation after
  the explicit scanner-first workflow was enforced. The test was updated to
  check that the controls recover and opening remains disabled until scanning
  restarts; the subsequent full reactor passed.

- An exploratory 2 Msps, one 25 kHz channel, 1,025-tap, 750-block paced
  synthetic run suspended the scanner and monitored the channel with the first
  six feature providers. The OFF/ON recording files matched at 98,304,000 bytes,
  with no reported analysis rejections in the measured interval; all six
  providers returned a result. ON process CPU was 10.77 s and maximum sampled
  heap 53.6 MB. A separate one-channel run without feature monitoring showed
  3.35 s ON process CPU and 21.1 MB sampled heap, also with zero measured-interval
  rejections (one rejected warm-up offer). These are single shared-host trials,
  with temporary harness overlays and no UI or physical SDR; they do not prove
  an overhead percentage or hardware throughput. The subsequently added fusion
  provider was not included in this trial. Producer maximum lateness was 39.3 ms
  with features and 100.8 ms without. Full Phase 2 load qualification remains open.

## Remaining Phase 2 work and gate status

This change does **not** implement or qualify the entire Phase 2 specification.
The following remain outstanding:

- A complete configurable analyser contract and scheduler, including user-set
  search bounds, deadlines/configuration metadata and typed artefacts. The current
  bounded single-pass fusion is an initial evidence-combination mechanism. The present workers isolate
  timed-out analysers but cannot forcibly terminate noncooperative Java code.
- Qualified multi-window frequency drift and feature-repeatability estimates
  beyond the initial two-window relative comparisons, burst-duration/inter-burst histograms, confidence-aware signal/noise and
  interference/overload discrimination, and plots of measured derived features.
- Qualified residual/suppressed-carrier and sideband power/shape estimates;
  model-qualified PM modulation-index estimation and uncertainty.
- A broader configurable rate estimator and statistically validated cyclic
  analysis, with explicit harmonic/subharmonic relationships and the required
  raised-cosine and other reference cases across block partitions and SNR.
- Qualified discrimination/ranking across the requested BPSK/QPSK/OQPSK/8PSK, ASK/OOK/QAM, 2/4-FSK,
  CPFSK/MSK/GMSK and AM/FM/PM families, plus unknown/multicarrier and negative
  cases. Current coarse labels are exploratory and do not implement that full
  classifier or its required preregistered confusion matrix. The present fusion
  provider is an initial uncalibrated heuristic, not that qualified classifier.
- Measured CPU, allocation, latency and UI impact for Phase 2 on a defined
  reference machine and live hardware; complete session export/provenance and
  third-party provider failure/compatibility matrix.
- User captures with independently established parameters and live SDR tests
  were not provided for this Phase 2 work; Windows validation also remains.

| Gate | Status | Reason |
|---|---|---|
| P2-G01 | PARTIAL | Baseline and current regression results are listed above; an independent provider works in both launch modes. Complete cross-platform and Phase 1 gates are not established. |
| P2-G02 | PARTIAL | Initial deterministic CW, activity and symmetric-peak cases exist; the full RF fixture, modulation-index and mismatch matrix is missing. |
| P2-G03 | NOT QUALIFIED | Initial amplitude and phase-change periodic fixtures exist; the specified predeclared symbol-rate matrix, ambiguity and negative/partition cases are incomplete. |
| P2-G04 | NOT QUALIFIED | No preregistered full class/SNR matrix or qualified family classifier exists. |
| P2-G05 | BLOCKED / NOT EXECUTED | Independently characterised real captures were not provided for this Phase 2 work. |
| P2-G06 | PARTIAL | Generation invalidation, coalescing and slow/failing provider tests exist. Complete multi-session, performance and live-source isolation remain unqualified. |

Do not interpret the existing evidence as a completed Phase 2 implementation or
as permission to start Phase 3.

Fixture SHA-256 values for this assessment:

| Fixture | SHA-256 |
|---|---|
| `PhaseTwoFeatureTest.java` | `78909bde14e69a083353e2fcb6f8f396f20d3cd77a82515d3f960b0e932b6faa` |
| `ModulationFusionTest.java` | `b053d47b88d61e6f5826e4e6882dc00c6b679cb01e7337b68d9edc379699b114` |
| `FeatureAnalysisTest.java` | `995dbaff2db8ff3ff34ba3cb6adcb75f8fb5f57099017ae7f1e196e63941c7c6` |
| `ChannelBankTest.java` | `b5edecadf1ea9f9ab88445ad3699db62fc3fd0703eaf092e99531b2a0df022c4` |
| `FeatureExportTest.java` | `1ca01bcb8f844371957e8c8e13a0ead04fb6c9bc3790224cc2fe22e5f39e9271` |
| `InspectorWindowDesktopTest.java` | `3b325412489bc2e69c70fd8d6d3b2854454ed91eacba5e3048b21b60a028e52a` |
| `DiscoveryLifecycleDesktopTest.java` | `e21187e48d499468c57b5de92a8a01a340fab9a6b28d60aa4177e0b4d275a07a` |
