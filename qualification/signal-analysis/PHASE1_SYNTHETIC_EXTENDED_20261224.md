# Phase 1 additional non-hardware qualification — 23–24 December 2026

## Scope and reproducibility

Starting revision `be3ec07b52ddab1afe26dd8cd4cfb9c6957314ee` on `analyser`; this record describes the following commit's changes. Linux x86-64, AMD EPYC 9V74, 9 logical CPUs available, Zulu JDK 25.0.2 and Maven 3.9.11. This is a shared environment, not a controlled reference machine. No real capture, SDR or Windows host was used. The authoritative Phase 1 acceptance criteria and scope decisions remain §§5.0–5.4 of `Analyser_Implementation_Prompt.md`.

## Deterministic signal and channel tests

- A predeclared fractional-CW matrix uses a Hann FFT, four 1024-sample observations, three signed/near-edge frequencies, ten fixed seeds and four complex-input SNRs. Final persistent detection/false-track counts were: −9.03 dB: 0/30, 0; −3.01 dB: 29/30, 0; 3.01 dB: 30/30, 0; and 9.03 dB: 30/30, 0. Only the strongest case has a mandatory 30/30 and zero-false-track criterion. The lower-SNR observations are measurements, not guaranteed operating limits.
- Thirty independently generated high-SNR band-limited spectra exercise 32-, 64- and 96-bin group-aligned bandwidths at both frequency signs. On the revised detector, maximum threshold-width error was 1 bin; maximum power-weighted centroid error was 0.1588 of the reference width, below the fixture's predeclared 0.2-width bound. This is not a continuous-bandwidth estimator guarantee.
- An unaligned 64-bin band was initially reported as 48 bins; a 32-bin band at another group alignment was missed. The coarse detector now uses overlapping 16-bin groups with an eight-bin hop and bounded edge refinement. The group-core/refined-extent union supplies the centroid; reported width, peak and excess power use the refined extent. The 288-case matrix covers 32/64/96-bin widths, all 16 alignments, both frequency signs and three seeds: maximum width error was 3 bins, within the predeclared `max(2 bins, 10%)` criterion. Noise-only and narrow-carrier negative controls also passed. This remains a heuristic and needs real-signal validation.
- A separate unaligned 64-bin broadband sweep measured recall at in-band power/noise ratios of 3.52, 6.02, 9.54, 12.04 and 18.06 dB: respectively 0/20, 10/20, 20/20, 20/20 and 20/20; no false coarse regions were counted in these 100 individual-window cases. These are fixture-specific measurements, not sensitivity limits. Independent noise-only controls also passed at FFT sizes up to 131,072.
- Twenty-four tone-pair cases cover 48 kHz, 500 kHz and 2 MHz input rates, decimations 4/8/16/32 and both input Nyquist edges. Maximum in-band power error was `3.81469727e-06`; maximum power of an out-of-band tone that would alias into the passband was `1.92972726e-14`. Existing tests cover decimation 2, arbitrary partitions, delay, phase continuity and direct-convolution comparison. This finite set does not establish a bound for every supported parameter combination.
- The Inspector channel planner opened and closed 32 valid configurations across four rates, four bandwidth fractions and both Nyquist edges, rejecting corresponding transition-band violations. Existing tests also cover reported valid, unknown, incomplete and invalid usable-band metadata.
- A forced analysis-budget rejection is followed by a noncontiguous accepted block: the ingress reports the drop, advances generation and gives the reacquired track a new ID. A separate two-session fixture checks independent frequencies and channels, scanner disable/re-enable, new epochs, and closing one session while the other continues. Sixteen repeated start, channel-retune, scanner-enable and stop cycles checked that scanner workers return to the baseline count.

## Receiver, recorder and pool isolation

A local synthetic IIOD server supplies 512 nominally paced reads of 16,384 complex 4 Msps samples. The actual FMComms2 source, `InspectorReceiver`, factor-2 software decimator, source pool, recorder and production scanner provider are used. OFF and ON recordings are compared exactly for CF32 and CS16; each contains 4,194,304 effective 2 Msps complex samples. The intentionally expensive 131,072-point scanner setting causes bounded analysis drops, which are counted. After close, source pool counters show zero outstanding leases, zero exhaustion and zero invalid releases.

This test is a TCP loopback simulation with flow control, not a physical SDR: if the receiver is slow the synthetic sender can fall behind its nominal clock. A complete byte match therefore proves no loss within this simulated delivery, not absence of hardware overrun. See the run values below for the measured source-pacing lag.

An earlier pre-detector-change run recorded CF32 OFF/ON producer maximum lateness of 432.352/207.831 ms and CS16 OFF/ON lateness of 207.938/83.135 ms; the ON runs reported 1,888 rejected analysis blocks apiece. In the pre-edge-refinement full run, maximum lateness was 1,087.191/3,952.463 ms for CF32 and 1,587.462/1,900.875 ms for CS16, OFF/ON respectively; the ON runs again reported 1,888 rejected blocks apiece. Both formats produced identical OFF/ON recording bytes and the source pool drained without exhaustion. These are individual, variable runs; the substantial simulated producer lateness prevents claiming that a physical source would keep up.

With the final detector, the corresponding CF32 OFF/ON maximum lateness was
92.988/858.482 ms and CS16 was 329.293/167.414 ms. Each ON run again reported
1,888 rejected analysis blocks; recording bytes matched OFF/ON, and the source
pool had no outstanding leases, exhaustion or invalid releases. These mixed
lateness results cannot be interpreted as a controlled hardware throughput test.

## Visible Inspector and paced workload

`PhaseOnePacedLoad` now generates a phase-continuous tone, includes optional explicit scanner warm-up, reports per-second analysis drops and sampled heap, and makes a best-effort Java-thread allocation measurement. With `-Dphase1.ui=true` it opens a visible Inspector on a virtual X display, feeds the actual Inspector spectrum worker at 2 Msps using 131,072-point FFT and 4 Hz display cadence, and updates spectrum, waterfall, candidates and channels on the EDT. It measures queue-to-EDT delay and EDT update-service time. The scanner uses four 25 kHz channels, decimation 32 and 1025-tap filters. This benchmark still feeds recorder/scanner/spectrum directly rather than through `InspectorReceiver`; it does not emulate real source overflow. Allocation is a sum for Java threads present at both snapshots; it omits native allocation and threads absent from either snapshot. Maximum heap is sampled, not an exact peak. UI timing is from one virtual desktop and includes unclassified OS/JVM pauses.

The final harness stops the producer, records the outstanding analysis bytes,
drains accepted scanner input with a bounded timeout, and asserts accepted and
processed block counts agree before closing. Earlier exploratory runs did not
drain; their rejected-offer counts can omit accepted blocks discarded on close
and should not be read as total unprocessed-input counts.

With the final detector, four additional trials used the same warm-up and paced workload. Each OFF/ON recording pair matched exactly at 163,840,000 bytes, and all accepted scanner blocks were processed before close. Times and memory are process-wide; MB is decimal.

| Averaging / trial | ON analysis rejects | OFF / ON CPU, s | OFF / ON max sampled heap, MB | OFF / ON observed allocation, MB | OFF / ON max EDT queue delay, ms | OFF / ON max EDT service, ms |
|---|---:|---:|---:|---:|---:|---:|
| Linear 1 | 370 / 1250 | 8.3 / 36.4 | 87.4 / 117.3 | 100.3 / 206.4 | 14.9 / 259.3 | 17.3 / 280.4 |
| Linear 2 | 404 / 1250 | 10.1 / 40.6 | 94.1 / 112.4 | 163.0 / 204.2 | 338.8 / 151.5 | 10.7 / 440.3 |
| dB 1 | 451 / 1250 | 11.6 / 41.3 | 97.1 / 132.0 | 159.1 / 209.8 | 147.1 / 93.0 | 41.9 / 587.3 |
| dB 2 | 586 / 1250 | 7.7 / 34.3 | 87.0 / 115.1 | 170.2 / 169.9 | 63.7 / 159.7 | 36.7 / 176.2 |

The bounded 1 MiB ingress filled in all ON runs. At producer stop, 131,072, 1,048,576, 393,216 and 393,216 bytes respectively remained accepted for processing; all were drained. The additional waits measured after recorder shutdown were 1.8, 68.9, 15.4 and 37.9 ms. Maximum producer lateness ranged from 64.7 to 189.8 ms ON and 50.9 to 322.0 ms OFF. The ON EDT service maxima exceeded 200 ms in three runs, and the OFF queue delay did so in one. These are wall-clock figures on a shared machine and do not identify the cause. The sustained rejections and simulated pacing limitations leave the load qualification open.

Before the edge-refinement change, two trials per averaging domain each used 32 untimed
warm-up blocks and 1,250 paced blocks (10.240 s). Every OFF/ON recording pair
matched byte-for-byte at 163,840,000 bytes; every accepted scanner block was
processed before close. Times and memory below are process-wide; MB is decimal.

| Averaging / trial | ON analysis rejects | OFF / ON CPU, s | OFF / ON max sampled heap, MB | OFF / ON observed allocation, MB | OFF / ON max EDT queue delay, ms | OFF / ON max EDT service, ms |
|---|---:|---:|---:|---:|---:|---:|
| Linear 1 | 276 / 1250 | 10.37 / 39.82 | 94.3 / 108.2 | 160.8 / 209.2 | 29.7 / 49.4 | 63.3 / 177.9 |
| Linear 2 | 508 / 1250 | 11.35 / 42.09 | 96.8 / 138.6 | 150.8 / 201.9 | 165.4 / 648.1 | 61.3 / 210.7 |
| dB 1 | 572 / 1250 | 10.90 / 38.44 | 89.7 / 114.2 | 158.2 / 217.2 | 241.9 / 76.7 | 44.6 / 121.9 |
| dB 2 | 379 / 1250 | 14.01 / 34.19 | 103.8 / 125.1 | 151.3 / 162.3 | 63.4 / 221.1 | 24.4 / 361.8 |

In each ON run the bounded 1 MiB ingress filled. Accepted bytes remaining at
producer stop were 131,072, 786,432, 131,072 and 262,144 respectively; all
were processed before close. After recorder shutdown, the additional drain
waits were 1.4, 20.1, 2.3 and 14.5 ms; some draining can happen before timing
starts. The largest ON discovery-update phase took 338.2 ms and the largest
ON spectrum-update phase 17.8 ms; these wall-clock values may include OS/JVM
preemption and are not CPU profiles. The 200 ms optional UI target was exceeded
in some ON measurements and once in an OFF queue-delay measurement. These
figures and substantial post-warm-up analysis rejection leave the load and UI
performance gates open; no hard real-time claim or root cause is established.

Four runs before the final coarse-detector change used 32 untimed warm-up blocks, then 1,250 paced blocks
(10.240 s) for each OFF and ON case. Each pair produced identical 163,840,000
byte CF32 files. All accepted scanner blocks were processed before close.

| Averaging / trial | ON analysis rejects | OFF / ON process CPU, s | OFF / ON max sampled heap, MB | OFF / ON observed Java allocation, MB | OFF / ON max EDT queue delay, ms | OFF / ON max EDT service, ms |
|---|---:|---:|---:|---:|---:|---:|
| Linear 1 | 217 / 1250 | 8.92 / 33.35 | 93.4 / 92.3 | 142.1 / 136.5 | 499.0 / 94.0 | 9.7 / 164.8 |
| Linear 2 | 563 / 1250 | 7.44 / 33.82 | 94.4 / 121.0 | 163.6 / 189.7 | 98.0 / 176.1 | 36.1 / 801.8 |
| dB 1 | 182 / 1250 | 10.28 / 29.54 | 94.9 / 109.3 | 161.7 / 203.6 | 43.8 / 81.7 | 18.9 / 197.5 |
| dB 2 | 237 / 1250 | 9.46 / 34.14 | 91.4 / 112.2 | 169.3 / 211.7 | 451.2 / 59.8 | 38.3 / 156.4 |

The ON ingress reached its 1,048,576-byte capacity in each run. At the end of
input it retained 1,048,576, 786,432, 655,360 and 131,072 bytes respectively;
all accepted blocks were subsequently processed. The additional wait measured
after recorder shutdown was at most 46.3 ms; some draining can occur during
recorder shutdown before that timer starts. Producer maximum lateness ranged
from 54.6 to 130.8 ms ON and 49.1 to 121.7 ms OFF. The final 801.8 ms EDT
service maximum exceeds the optional 200 ms target; some OFF queue-delay
maxima also exceed it. These wall-clock measurements include unclassified
host/JVM scheduling pauses and do not identify their cause. The producer itself
can run late and therefore cannot model a physical source independently
continuing to deliver data. Recorded samples were still exact in this harness.

Two exploratory alternatives were compiled into temporary classpath overlays,
not committed to production: an 8 MiB/64-block ingress instead of 1 MiB/16,
and common-pool parallel channel extraction. The larger queue still reached its
limit and rejected 268 and 51 blocks in two non-warm UI trials; it could also
hold a longer stale backlog. Two warm common-pool trials rejected 269 and 457
blocks. These results overlap the variability of the original implementation;
the common pool also has lifecycle and isolation implications. Neither change
was supported by sufficient evidence, so the existing bounded production path
was retained. All figures here count rejected offers; those exploratory runs
did not drain accepted input and are lower bounds on unprocessed input.


## Verification commands and gate disposition

- `mvn -s /tmp/jsat-settings.xml -B clean verify` on a virtual X display exited 0 for the complete reactor with the final code. Analysis ran 95 JUnit tests; Inspector ran 42 with no skips, including two graphical lifecycle tests. The hardware-dependent HackRF test was skipped. The three opt-in desktop smoke mains also exited 0.
- The user-interface test and source test use no physical radio. Repeat them with the relevant reactor `target/classes`, `target/test-classes`, and test dependencies on the classpath. Launch `eu.dariolucia.jsatdecode.inspector.InspectorReceiverTest` for the loopback test. For the paced test, launch `eu.dariolucia.jsatdecode.inspector.PhaseOnePacedLoad` on a display with `-Dphase1.blocks=1250 -Dphase1.warmBlocks=32 -Dphase1.ui=true` and select `-Dphase1.averaging=LINEAR_POWER` or `DB_POWER`.

Fixture source SHA-256 values:

| Source | SHA-256 |
|---|---|
| `PhaseOneReferenceTest.java` | `e34c5ec4264c379db1fbd81d2ef619317f110c9ae99b64d58a3824ad7b78f3fb` |
| `PhaseOneSyntheticMatrixTest.java` | `40767f56069122782eb44deeaec7b6491c8ccc197af6a2fc87d748f6f7ed293b` |
| `ChannelExtractorTest.java` | `083762e529d034689c80e138881c4e34e3bd3259d40270a75929065eae3f1488` |
| `InspectorReceiverTest.java` | `86f8699a3c20d01276299992783435e64b36689ffc2d93a5e9e7cbc3e94862f3` |
| `PhaseOnePacedLoad.java` | `a21c478439e4f3584e83ccf899b6b4037bbe622640ef666f8791a0b096a0492d` |

| Gate | Status | Basis and remaining work |
|---|---|---|
| P1-G01 | PARTIAL | The full reactor and Linux graphical smoke/launch checks pass. Windows execution and complete cross-platform preference/launch preservation remain unverified. |
| P1-G02 | PASS for agreed Phase 1 scope | The independent ID-bound service example, module/classpath deployment, duplicate/incompatible providers, exception and cancellation tests passed. |
| P1-G03 | PASS for the stated synthetic fixture matrix | Recorded easy-case controls, negative controls, unaligned-bandwidth, interference/mask and measured lower-power sweeps pass their declared criteria. Results do not imply arbitrary-SNR reliability; held-out real data is covered by P1-G08. |
| P1-G04 | PASS for the stated synthetic numerical matrix | Frequency/sign, delay, partition, filter/alias, parameter and sampled response checks passed for the documented configurations. Receiver-specific usable-band characteristics require real metadata and P1-G08. |
| P1-G05 | PARTIAL | Independent sessions, 16 lifecycle cycles, overload/gap, EOF/error and source-pool checks were exercised. Exhaustive rapid source-setting/retune races and longer multi-session stress remain unqualified. |
| P1-G06 | NOT QUALIFIED | Simulated receiver recordings matched OFF/ON under forced analysis overload and source pool counters drained, but nominally paced TCP delivery fell substantially behind, so real acquisition throughput is not established. |
| P1-G07 | NOT QUALIFIED | Virtual desktop smokes and both averaging modes at maximum display FFT ran; measured EDT delays exceeded the optional target in some runs, with unclassified OS/JVM pauses. Sustained responsiveness on a defined reference computer remains unresolved. |
| P1-G08 | BLOCKED | Independently characterised real captures and a live SDR workload are still required to compare frequencies, sampled occupancy, extracted IQ, false positives/misses and resource/drop baselines. |

The reported analysis rejection and occasional long EDT timings are open performance findings. A longer queue and experimental common-pool parallelization did not demonstrate a reliable enough improvement and were not committed. The static phase implementation and successful synthetic cases should not be confused with overall Phase 1 qualification or permission to claim loss-free scanning.
