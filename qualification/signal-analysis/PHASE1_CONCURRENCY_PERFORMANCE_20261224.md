# Phase 1 concurrency and performance follow-up — 24 December 2026

## Scope

Starting revision `c0d531a1b9576f544f32f641b56e1a0c6b4e87a7` on `analyser`. This follow-up extends, rather than replaces, `PHASE1_SYNTHETIC_EXTENDED_20261224.md`. Tests use synthetic IQ and a local simulated IIOD server. The host is shared Linux x86-64 with nine available logical CPUs; Java is Zulu 25.0.2. Timing measurements are observations, not guaranteed limits. There was no physical radio, real capture, or Windows execution.

## Session and source lifecycle

- Three independent scanner sessions receive synthetic tones while each undergoes 1,000 alternating retunes, 1,000 extra-channel open/close operations, scan enable/disable changes and spectrum selection. Each feeder offers at least 1,000 blocks; offers, acceptances and drops are accounted for. The accepted input is drained, worker failure checked, remaining channel configuration and generation verified, and scanner threads checked for leaks.
- One hundred additional iterations race scanner close with repeated channel retunes. Expected stopped-session errors are distinguished from unexpected failures; workers must terminate. This is finite stress, not an exhaustive proof of all thread schedules.
- The synthetic IIOD server supports separate data and control connections, matching the source driver's runtime-update arrangement. A virtual-desktop test repeatedly starts the real scanner, receives data, opens a channel, retunes the simulated source through the Inspector action, checks at the frequency-write boundary that the old scanner has closed, and restarts analysis. The source server returns a fixed valid frequency readback, so the test verifies control ordering and lifecycle, not RF tuning or device readback accuracy.
- A two-channel negative-input test asserts that a non-finite final sample is rejected before either channel advances; a subsequent valid contiguous block succeeds. Existing numerical tests compare extraction to direct convolution and validate alias rejection, delay and independent channel histories.

## Performance investigation

A Java Flight Recorder `profile` capture of the previous implementation ran the paced 2 Msps, four-channel, 1,025-tap workload without the UI, after 32 warm-up blocks. Among 357 sampled `signal-scanner` execution stacks, 234 had `ChannelExtractor.process` at the top, versus 38 in `SpectralDetector.detect` and 26 in its median routine. Sampling does not establish exact CPU percentages, and the capture includes warm-up. The 750-block test reported 171 analysis rejects; OFF/ON recording files were byte-identical. The synthetic producer could run late, and JFR itself adds overhead.

An experimental four-way FIR partial-sum unroll was not retained: two isolated four-extractor trials measured 1.910 and 2.139 ms/block before it versus 2.353 and 2.426 ms/block with it. These are exploratory microbenchmarks on a shared host, not a controlled hardware comparison.

A second prototype avoided repeating the finite-sample validation already performed by `ChannelBank` for each extractor. Two isolated four-channel bank trials measured 2.375 and 2.014 ms/block before it versus 2.120 and 2.302 ms/block with it. The ranges overlap and do not establish an improvement on this host. The prototype was discarded and the production processing path remains unchanged. These microbenchmarks used 16,384 complex samples/block and 1,025 taps, preceded by 100 warm-up blocks; their input view and measurement harness were temporary exploratory code. The channel-extraction hotspot therefore remains an open optimization target, not a resolved performance issue.

## Qualification disposition and remaining work

P1-G05 now has substantially stronger multi-session, channel-control, close-race and simulated source-update evidence. These finite tests cannot exhaust all schedules; hardware source-setting behaviour remains to be verified. P1-G06 and P1-G07 remain open: the previously documented sustained analysis rejections and occasional UI timing excursions do not establish throughput on a specified reference host or a physical SDR. The simulated TCP sender can be delayed by backpressure. P1-G01 still requires Windows checks; P1-G08 still requires independently characterised captures and live-device tests. Earlier synthetic sensitivity and numerical results remain limited to their documented fixtures. No overall Phase 1 qualification or loss-free real-time claim follows from these tests.

## Verification

- `mvn verify` with Java 25 and a Linux virtual X display was run on the final source. The full reactor succeeded: 98 analysis and 43 Inspector JUnit tests passed without skips; the hardware-dependent HackRF test was skipped. The deployment checks passed.
- `mvn -pl inspector -am -Dexec.skip=true -Dtest=DiscoveryLifecycleDesktopTest#repeatedSourceRetunesStopAnalysisBeforeUpdatingAndPermitRestart -Dsurefire.failIfNoSpecifiedTests=false verify` passed separately with the virtual display. The source-update test passed all eight iterations.
- An earlier attempt could not connect to its virtual X server. Another full attempt failed the existing `ConstellationUiTest` assertion `symbol observation continues while EDT blocked`; subsequent runs passed the check. This isolated timing failure was not diagnosed and is not attributed to the Phase 1 changes.
- In the final reactor's simulated receiver load, OFF/ON producer maximum lateness was 310.464/1,262.702 ms for CF32 and 100.774/314.194 ms for CS16; ON analysis rejected 1,888 and 1,856 blocks respectively. OFF/ON recording pairs were byte-identical. These are uncontrolled observations with intentionally overloaded analysis, not a radio throughput result.
- The profiling run can be reproduced with `PhaseOnePacedLoad` using `-XX:StartFlightRecording=filename=phase1.jfr,settings=profile -Dphase1.blocks=750 -Dphase1.warmBlocks=32` and the Inspector test, module classes and test dependencies on the classpath. The allocation and pacing limitations in the preceding qualification record still apply.

Fixture SHA-256: `ScannerConcurrencyStressTest.java` `6653ad153c8d034e0c0152b38e8c72ce3739a8e32dab373eff3687f74d079a3b`; `ChannelBankTest.java` `1313ea24438eb6c967ecf2c7de162a75a7909667ae0e54be8e6e3c3498922e60`; `DiscoveryLifecycleDesktopTest.java` `c3c067620ecb18c2ba0e9d783ecde6364bf1b22f993f7ce2b43764cf27cd5493`; `InspectorReceiverTest.java` `6078315ec2b8f01953dd7ac145f5ba4099e3cb3a20f3c254b348c18b40392621`.
