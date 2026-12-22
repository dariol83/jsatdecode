# Signal-analysis qualification diary

## 2026-12-22: predeclared synthetic additions

Before running the added fixtures, define these reference checks: rectangular
1024-point spectra at 1024 samples/s; ten fixed-seed, 64-bin band-limited
complex-noise signals with a 16-fold expected bin-power increase, each paired
with a second independent seed and two-window track persistence. The coarse
region must span 64 +/- 6.4 Hz and have centroid within 8 Hz of 159.5 Hz; one
persisted candidate is expected. The 8 Hz bound reflects finite-window random
power fluctuation, not a universal estimator guarantee. A six-window fixture
contains a bin-centred tone in windows 1–3 and noise in the others; expected
states are NEW, TRACKED, STALE and LOST at windows 2–5. Two adjacent
bin-centred tones are an intentionally ambiguous single contiguous threshold
region; no forced separation is expected. These fixtures do not replace the
full P1-G03 SNR/overlap matrix.

Result: `mvn -o -pl analysis -am -Dtest=PhaseOneReferenceTest
-Dsurefire.failIfNoSpecifiedTests=false verify` exited 0. Across 20 broadband
observations and 10 persisted tracks, the maximum width error was 0 Hz and the
maximum centroid error was 7.242428 Hz against the predeclared 8 Hz bound.
The timed burst and adjacent-tone checks also passed. These seeds and settings
are the evaluated sample, not a statistical guarantee for other captures.

## 2026-12-22: exploratory 1 Msps replay

Baseline `c988a3e` plus the uncommitted Phase 1 work. Windows 11 amd64,
OpenJDK 25.0.2. The user supplied both paths and their 1,000,000 complex
samples/s rate. The files were read only; tuning, hardware settings,
timestamps, channel frequencies, reference IQ and ground truth were not
independently verified. CS16 was interpreted by the existing file provider as
little-endian interleaved IQ divided by 32768.

| Capture | Bytes | SHA-256 |
|---|---:|---|
| `E:\SDR_recordings\Hinode_2256199998_1000000_32_20261108T163517.cs16` | 1,058,443,264 | `cfceff5dcd2e87e765e05578c995bd8c853209358c425a8ac775378415839e64` |
| `E:\SDR_recordings\GGAK_1Msps_2026-11-09_19-05-52_1000000SPS_1693000000Hz.cs16` | 415,862,508 | `effdd3399ee0f549b9110aa34ff572b03e864bfc4614f575ad5fc7522232529` |

Commands were run from the repository root with Java 25. First build with
`mvn -o -pl analysis -am verify`; use the platform's module-path separator.
For example, the Hinode 0–5 second segment was run as:

```powershell
java --module-path 'api\target\jsatdecode-api-0.2.0-SNAPSHOT.jar;source_file\target\jsatdecode-source-file-0.2.0-SNAPSHOT.jar;analysis\target\jsatdecode-analysis-0.2.0-SNAPSHOT.jar' --module eu.dariolucia.jsatdecode.analysis/eu.dariolucia.jsatdecode.analysis.ReplayScanner cs16 'E:\SDR_recordings\Hinode_2256199998_1000000_32_20261108T163517.cs16' 1000000 0 5000000
```

The latest runs used a 4096-point Hann FFT, 250000-sample hop, two-observation
persistence, a 16-block queue and 1 MiB backing-buffer limit. They exited 0.
CSV and stderr output for each run are retained alongside this diary. Windows
PowerShell 5 redirected output as UTF-16LE and wraps native stderr text in a
`NativeCommandError` diagnostic even though Java exited 0.

| Segment | Blocks accepted / processed | FFT windows | Track events | Analysis drops | Output |
|---|---:|---:|---:|---:|---|
| Hinode, samples 0–4,999,999 | 1221 / 1221 | 20 | 0 | 0 | `hinode-first5s-observed.csv` |
| Hinode, samples 50,000,000–54,999,999 | 1221 / 1221 | 20 | 0 | 0 | `hinode-50to55s-observed.csv` |
| Elektro-L, samples 0–4,999,999 | 1221 / 1221 | 20 | 19 | 0 | `ggak-first5s-observed.csv` |

The Elektro-L output contains a recurring coarse spectral region near the
input centre; this is not a verified channel identification. Hinode produced
no published track in these windows. No false-positive, miss, frequency-error,
occupied-bandwidth, extraction or continuity claim can be made without matching
against independent reference data. Track events count repeated status reports,
not distinct signals. CPU, allocation, latency, recorder comparison and live
hardware were not measured.

Earlier runs with the original eight-block queue reported 11 and 10 analysis
drops when run concurrently; isolated Hinode runs reported eight. Drop-reason
instrumentation attributed eight to a full queue. After replacing a complete
sort with equivalent median selection, one run reported five queue drops; after
increasing the bounded queue to 16, one run reported zero. These are individual,
unwarmed observations, not a statistically valid performance comparison.
The coarse-band path was added after the initial capture observations and tested
on a newly defined synthetic fixture; the capture is not an independent holdout.
Raw earlier CSV/log outputs remain in this folder.

P1-G08: **BLOCKED / NOT QUALIFIED**. Verified tuning and expected channel
frequencies, independent spectrum or extracted IQ, and the required live SDR
workload are still needed.

## 2026-12-22: exploratory four-channel workload

The first five seconds of the same Elektro-L recording were replayed at 1 Msps
with the scanner and four 20 kHz channels at -300, -100, +100 and +300 kHz.
Each used decimation 16, 443 taps and 125000 retained complex samples. One run
with the original per-sample trigonometric mixer dropped 56 analysis blocks
(55 queue, one lock) and reported 26 channel continuity generations. One
subsequent run after switching to a normalized recurrent oscillator dropped one
analysis block (lock contention) and reported one continuity generation. The
corresponding observations and diagnostics are `ggak-four-channels.csv`,
`ggak-four-channels.log`, `ggak-four-channels-oscillator.csv` and
`ggak-four-channels-oscillator.log`.

The latter run used the same module path and replay command shown above, with
the following arguments after the class name:

```text
cs16 <GGAK path from the capture table> 1000000 0 5000000 -300000 20000 16 443 125000 -100000 20000 16 443 125000 100000 20000 16 443 125000 300000 20000 16 443 125000
```

These are individual unwarmed development runs, not a controlled benchmark.
The recorder, live hardware, CPU, heap, allocation and latency were not
measured. The offsets are exploratory selections and are not verified channels.
The drop counts concern analysis input; they do not establish acquisition or
recorder loss, or establish that either was unaffected. P1-G08 remains blocked.

A later single run after changing ingress to copy into an analysis-owned ring
accepted and processed 1221 blocks, reported 20 FFT windows and 19 repeated
track events, with zero observed analysis drops and generation zero for all
four channels. Its output is `ggak-four-channels-owned.csv` and
`ggak-four-channels-owned.log`. This unwarmed run is not a controlled
performance comparison and did not measure the recorder or live hardware.

## 2026-12-22: independent channel-IQ calculation

`CaptureChannelExport.java` uses the ordinary CS16 source and scanner services
to export one selected channel without the UI. `compare_channel_iq.py` reads
the corresponding capture segment separately and calculates the mixer and
Blackman FIR with NumPy 2.2.3 and SciPy 1.15.2 (`firwin` and `lfilter`). The
comparison includes startup transients. The limits chosen before these runs
were maximum complex absolute error <= 2e-7 and normalized RMS error <= 1e-5.
The requested offsets are arbitrary test selections, not verified channels.

| Capture / input sample range | Offset | Input / output samples | Maximum complex absolute error | Normalized RMS error | Analysis drops | Result |
|---|---:|---:|---:|---:|---:|---|
| GGAK, 0–262143 | -100 kHz | 262144 / 16384 | 6.9998e-12 | 2.5328e-8 | 0 | pass |
| Hinode, 50000000–50262143 | +100 kHz | 262144 / 16384 | 1.2138e-10 | 2.5428e-8 | 0 | pass |

Both use the user-reported 1 Msps input, 20 kHz full passband, factor 16,
443 taps, 19062.5 Hz nominal cutoff and 221 input-sample FIR group delay.
Each export reports 28 startup-transient output samples and continuity
generation zero. Segment and export hashes, exact parameters, measured errors
and acceptance limits are in `ggak-channel-iq-comparison.json` and
`hinode-channel-iq-comparison.json`. The temporary CF32 outputs are not kept.

From the repository root, build with `mvn -o -pl analysis -am verify`, then
on Windows compile the qualification entry with:

```powershell
javac -cp 'api/target/jsatdecode-api-0.2.0-SNAPSHOT.jar;source_file/target/jsatdecode-source-file-0.2.0-SNAPSHOT.jar;analysis/target/jsatdecode-analysis-0.2.0-SNAPSHOT.jar' -d target/qualification qualification/signal-analysis/CaptureChannelExport.java
```

Create `target/qualification` first. Use the same classpath plus
`target/qualification`, run `CaptureChannelExport` with the capture path,
temporary output path, start, count, offset, bandwidth, factor and tap count,
then run `compare_channel_iq.py` with the capture path, output path, result JSON
path and the same numerical arguments. For example, the GGAK numerical arguments
are `0 262144 -100000 20000 16 443` and the Hinode arguments are
`50000000 262144 100000 20000 16 443`.

This compares independent calculations of the same specified filter and mixer;
it is not a comparison with an independently identified transmission or a
qualification of the entire filter response. It does not measure live SDR,
recorder behaviour or capture continuity. P1-G08 remains blocked.

After the ingress ownership change, both segment exports were repeated with
the same arguments and reported zero analysis drops. Their SHA-256 hashes were
identical to the respective exports recorded in the comparison JSON files, so
the earlier SciPy comparison applies to the repeated output bytes as well.
