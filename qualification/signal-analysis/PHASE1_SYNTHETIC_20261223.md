# Phase 1 synthetic qualification record — 2026-12-23

**Later qualification correction:** the paced harness in this historical run
closed the scanner without first draining accepted queued input. The reported
drop counts cover rejected offers and may omit accepted blocks discarded on
close; they are lower bounds on unprocessed input. The later
`PHASE1_SYNTHETIC_EXTENDED_20261224.md` uses an explicit drain and checks
accepted versus processed blocks before closing.

## Scope and environment

Starting revision `6fcecc11cc2b0c26e2b9480ad9deb07e3d96765a` on `analyser`; changes in this commit. Linux x86-64, kernel 6.18.64, AMD EPYC 9V74, 9 logical processors available, Azul Zulu JDK 25.0.2 and Maven 3.9.11. This is a shared/containerised environment, not a defined ground-station reference computer. No real capture or SDR was used in this run. Full acceptance remains subject to the gate requirements in `Analyser_Implementation_Prompt.md` §5.4 and the scope decisions in §5.0.

## Findings and corrections

1. A local noise-reference problem in one spectral region prevented channel occupancy and candidate hold from advancing even for an unrelated clean channel. `ChannelBankTest.unreliableBroadbandReferenceDoesNotFreezeAnUnrelatedChannel` reproduced this on the starting revision. Detector observations now retain a bounded, defensively copied per-bin quality mask; a channel pauses for unreliable bins in its passband, unavailable global reference, or globally incomplete detection/tracking, while a separate clean channel can advance. A separate hold test verifies both expiry and pausing. Legacy observations without a bin mask remain conservative.
2. A single fractional-bin Hann-windowed CW carrier crossing a coarse group boundary produced both local and coarse tracks. `PhaseOneSyntheticMatrixTest.easyFractionalCarriersAcrossTheBandMeetFrequencyAndFalseTrackBounds` reproduced this before the correction. The coarse path now compares each group's median, rather than a mean with only one maximum removed, against the global median. This is a heuristic change: sensitivity to sparse or weak broadband energy requires further validation, including real captures. Existing synthetic broadband and broadband-with-embedded-tone fixtures also pass.
3. A short 2 Msps, four-channel workload showed substantial analysis ingress drops, although OFF/ON recording bytes matched. `ChannelExtractor` now uses symmetric FIR tap pairs and a duplicated bounded history ring. This preserves the filter definition while changing floating-point summation order. The independent direct complex-convolution fixture measured maximum complex error `1.56326274e-08`. The paced workload still reports substantial analysis drops: this is an unresolved throughput limitation, not a claim of real-time performance.

## Synthetic and desktop evidence

- Full reactor: `mvn -o -B clean verify` with an Xorg dummy display; exit 0. The hardware-dependent HackRF test was skipped. Inspector's two graphical lifecycle JUnit tests ran without skips. The build includes scanner provider discovery/cancellation, independent example provider on module path and classpath, source integration, recording, and deployment checks.
- After adding per-second counters to the opt-in paced test, `mvn -o -B -pl inspector -am verify` with an Xorg dummy display also exited 0; the hardware-dependent HackRF test remained skipped.
- Optional graphical main tests: `InspectorWindowDesktopTest`, `InspectorApplicationDesktopTest`, and `DropSampleTestDesktopTest` all exited 0 on the virtual display. The first now exercises the selected-candidate bandwidth and hold dialogs and verifies the candidate ID reaches the action. These are smoke checks, not a complete responsiveness qualification.
- Scanner synthetic fixtures: 50 Hann-windowed fractional CW cases at five offsets and ten fixed seeds: 50/50 detections, zero additional tracks, maximum centre error `0.010562` FFT bins. Existing noise-only, two-carrier including DC, edge, drift, burst, overlap/merge/split and BPSK cases passed. Ten further fixed-seed QPSK signals at positive/negative offsets were detected without asserting modulation identity. The 64-bin band-limited reference had 20 observations, maximum width error 0 bins and maximum centroid error 7.242428 bins under that fixture's predeclared 8-bin tolerance.
- Channel extraction: positive/negative mixer signs, arbitrary partitioning, transients, NCO continuity and retune, decimation 2/4/8 and alias rejection passed. A 2 Msps/32, 25 kHz channel with 1025 taps was checked at 2049 passband and 4097 stopband frequencies: passband `-0.00104..0.00136 dB`, worst stopband `-75.24073 dB`. Finite frequency-grid sweeps are not a proof over all frequencies or parameter combinations.
- Recording: the existing synthetic tests compare both CF32 and CS16 OFF/ON outputs, explicitly exercise bounded analysis saturation and check source-pool leases. The synthetic local-IIOD receiver regression also checks exact decimated bytes. These do not replace a sustained live SDR recording test.
- Repeatability: fixtures and seeds are in `analysis/src/test/.../PhaseOneSyntheticMatrixTest.java`, `PhaseOneReferenceTest.java`, `ChannelBankTest.java` and `ChannelExtractorTest.java`. The opt-in paced test is `inspector/src/test/.../PhaseOnePacedLoad.java`; it uses generated IQ and independent recorder files, with no external recordings.

Fixture source SHA-256 values for this run:

| Source | SHA-256 |
|---|---|
| `PhaseOneSyntheticMatrixTest.java` | `4b7ac9450cfab5b34c199be4e68154384aa3e8e299e5a7639dcd2c2c426bd2f3` |
| `ChannelExtractorTest.java` | `465f62789cd8b188a96161e88b74fdeaaf3318393761f35feeb47951f229a112` |
| `PhaseOnePacedLoad.java` | `2bc980bebd20427405c3aa3afe90a251ae246d415a8c2843c8c36c0f8e0889c9` |

## Paced OFF/ON experiment

`PhaseOnePacedLoad` feeds the same leased synthetic blocks to the Inspector recorder and, when enabled, the actual scanner session at 2 Msps. Default settings use a 4096-point scanner FFT and four manual 25 kHz channels, decimation 32, 1025 taps and 8192 history samples each. Blocks contain 16,384 complex samples and are paced to the input sample clock. The two CF32 files are compared byte-for-byte; queue/drop and sampled JVM heap statistics are reported. This directly exercises recorder and scanner but bypasses `InspectorReceiver` and a physical source; no acquisition or network loss can be inferred. JVM CPU and heap samples are process-level measurements, not controlled performance benchmarks or exact allocation rates.

The generated 200 kHz tone is repeated from the start of the same block, so its phase is discontinuous at block boundaries. This fixture is a repeatable processing load and byte-comparison input, not a phase-continuous tone or a scanner sensitivity reference.

A short 250-block run after optimization produced identical 32,768,000-byte recordings, but 112 analysis blocks were dropped (1 busy, 111 budget) and the analysis ring reached its 1,048,576-byte limit. One earlier pre-optimization short run dropped 130; another optimized run dropped 82. The spread and startup/JIT effects make these indicative only. See the longer runs below for the same workload.

Each longer run comprised 1,250 blocks, representing 10.240 s of input, and produced identical OFF/ON files of 163,840,000 bytes. The old-filter comparison was executed by compiling the starting revision's `ChannelExtractor` into a separate classpath directory, with all other tested code unchanged. These were individual runs, not statistically controlled trials; the machine is shared and the reported CPU includes JVM threads and JIT.

| Extractor / channels / taps | Analysis blocks dropped | ON process CPU | Maximum sampled ON heap | Drop distribution by input second |
|---|---:|---:|---:|---|
| Original / 4 / 1025 | 350 of 1250 | 20.04 s | 53,622,104 B | Not measured |
| Symmetric / 4 / 1025, run 1 | 127 of 1250 | 16.66 s | 53,542,352 B | Not measured |
| Symmetric / 1 / 1025 | 38 of 1250 | 8.55 s | 38,942,040 B | `[38, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]` |
| Symmetric / 4 / 1025, run 2 | 24 of 1250 | 12.46 s | 53,622,104 B | `[24, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]` |
| Symmetric / 4 / 769, exploratory | 168 of 1250 | 16.63 s | 53,622,104 B | `[16, 7, 80, 8, 0, 0, 0, 0, 14, 29, 14]` |

All losses in the instrumented runs were budget drops; the buffer reached 1 MiB. The first-second concentration in two runs is consistent with startup effects, but the 769-tap run also had later losses; no single cause is established. The 769-tap experiment does not change the default planner. For its particular 2 Msps configuration, a separate 4,097-point passband and 16,385-point stopband sweep measured `-0.00152..0.00107 dB` and `-75.32080 dB` respectively; it does not qualify other filter configurations. Do not interpret one trial as proof that fewer taps improve or degrade throughput.

To reproduce the paced experiment after building, put the reactor `target/classes`, `target/test-classes` and test dependencies on the Java classpath and run `eu.dariolucia.jsatdecode.inspector.PhaseOnePacedLoad`. Use `-Dphase1.blocks=1250`, `-Dphase1.channels=1` or `4`, and `-Dphase1.taps=1025` or `769` to select the above workloads. The short default is 250 blocks, four channels and 1025 taps. It compares bytes and exits with an error on recorder failure, a mismatch or leaked source leases; it reports analysis drops rather than treating them as successful observations.

## Gate disposition

All statements below describe evidence available in this record, not full acceptance by implication:

| Gate | Disposition | Remaining evidence |
|---|---|---|
| P1-G01 | Partial | Final reactor and Linux desktop/launch checks pass; complete the preservation and supported-platform launch matrix, including Windows if required. |
| P1-G02 | PASS for the agreed Phase 1 factory-service scope | Duplicate and incompatible IDs, broken and empty discovery, interruption, provider deployment and independent module-path/classpath consumers passed. Provider shutdown and multi-session behaviour remain part of P1-G05. A headless product mode is not required. |
| P1-G03 | Partial | Extend predeclared sensitivity/false-alarm, bandwidth, signal-mixture and interference matrices, especially the revised coarse estimator; validate with independently referenced captures. |
| P1-G04 | Partial | Extend filter/alias and parameter-bound coverage beyond the reference configurations and finite frequency grids. Validate real input usable-band metadata where a source supplies it. |
| P1-G05 | Partial | Complete long-running overload, rapid lifecycle and multi-session/epoch combinations and lease accounting under those combinations. |
| P1-G06 | Partial | Run sustained OFF/ON through the complete receiver/source path, including intentionally slow analysis and independently checked recording; also test real hardware. |
| P1-G07 | Partial | Complete desktop interactions and measure EDT responsiveness, allocation rate and update latency under representative sustained load; retain platform-specific results. |
| P1-G08 | Blocked | Independently characterised wideband captures with known channels, artefacts and timing, plus a live paced SDR workload and source/recorder resource baseline. Compare frequency, sampled occupancy and channel IQ; count misses and false positives. |

Paced data demonstrates substantial analysis-window loss in this environment for the tested four-channel configuration; it does not demonstrate loss-free scanning. The qualification plan permits explicit analysis-only drops but requires them to be reported. The four-channel throughput limitation should be addressed or accepted with measured limits before claiming this workload is fully qualified. Continuous-time duty cycle and headless analysis are outside the agreed Phase 1 scope.
