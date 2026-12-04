# JSatDecode — FMComms2 Overflow Diagnostics and Selectable FFT Averaging

**Authoritative two-step implementation prompt for a coding agent**  
**Repository:** https://github.com/dariol83/jsatdecode  
**Reference inspected:** `master` at tree `6d466fce8498f6cc2794ea8e68931348c08b571d` (2026-12-04). Reinspect the working checkout before modifying it.  
**Language/build:** Java 25, Maven, existing modular architecture.  
**Goal:** Add opt-in RX FPGA FIFO overflow detection/reporting/clearing to the FMComms2 Ethernet source, then add a selectable SatDump-style FFT **dB-domain** exponential averaging algorithm, preserving existing behavior by default.

## Operating instructions — mandatory

Act as a maintainer, not a feature prototyper. Inspect the current repository and relevant tests first; preserve established module boundaries, public contracts, concurrency, naming, configuration, style, ownership, and lifecycle semantics. Work **strictly in the two ordered steps** below. Finish and verify Step 1 before changing Step 2. Prefer small, reviewable, cohesive modifications; reuse existing classes and tests; no new dependencies, JNI/JNA, libiio, generic frameworks, duplicate services, reflection, speculative abstractions, TODOs, dead code, or unrelated refactoring. Do not change decoders, IQ/recording formats, sample timing or throughput-critical DSP behavior. Do not claim hardware validation without hardware evidence.

At the beginning:

1. Record branch/head, worktree state, relevant existing interfaces/classes and baseline test results. Do not overwrite pre-existing local changes.
2. Inspect `source_fmcomms2`, `IiodClient`, `IioContext`, `Fmcomms2Properties/Settings/SampleSource`, the source monitoring API, `inspector/JSatInspector`'s management executor, and corresponding integration tests. Inspect `api/dsp/fft`, `inspector/InspectorAnalysis/Settings/Window/Preferences`, `core/ui/swing/SpectrumAnalysis/SpectrumSettings/MonitoringWindow`, and FFT tests.
3. For each step, implement, add focused deterministic tests, run the defined gate, review the diff, and only then proceed. Commit separately if the workflow permits; never commit failing work. If the branch diverges from the reference, adapt to the actual code and record substantive deviations.

## Step 1 — FMComms2 RX overflow register: read, report, clear

### Functional contract

Implement **optional** hardware monitoring for the FPGA ADC receive-path `UI_STATUS` register addressed through libiio as `0x80000088` on the **stream IIO device** (normally `cf-ad9361-lpc`, not the PHY). Its **bit 2, `0x00000004`, is `UI_OVF`**, a *write-one-to-clear* sticky FIFO overflow indication. **Bit 1, `0x00000002`, is a separate underflow indication: do not clear it.** Preserve all unrelated register bits. The register is not a number of missing samples; an observed assertion establishes at most a detected overflow condition, not the number/duration of lost IQ samples. Driver/FPGA operations may independently clear the flag before a poll. A clear flag is not proof of no loss.

Implement remote register operations with the existing **pure-Java legacy IIOD** transport and debug attribute `direct_reg_access`:

- **Read:** write the register address to `DEBUG direct_reg_access`, then read the same debug attribute; parse hexadecimal and decimal unsigned 32-bit values safely.
- **Clear:** write **address and value** (`0x80000088 0x00000004`) to that debug attribute, following the same representation semantics as libiio `iio_device_reg_write`. Do **not** write the entire value that was read and do **not** clear by writing zero.
- Reuse `IiodClient` framing, timeouts, validation and error semantics. `IioContext` currently parses regular attributes, not debug attributes: extend its discovery only as necessary to recognize the device's advertised `direct_reg_access` capability. Do not assume it is universally exposed or that register access is supported by all FMComms2 devices/firmware. Avoid dependence on literal XML device indices.
- The read-address/write-value sequence is **not atomic across independent external IIOD clients**. Keep the two read operations together on one connection/owner, avoid concurrent register reads/writes internally, and document the residual cross-client race. Do not manipulate registers if support cannot be established.

Add exactly these source configuration keys (naming can follow established conventions only if there is a compelling, documented reason):

| Key | Type / default | Semantics |
| --- | --- | --- |
| `diagnostics.rx_overflow.enabled` | boolean / `false` | Default-off opt-in: existing startup, network and samples remain unchanged. |
| `diagnostics.rx_overflow.poll_ms` | integer / `250` | Validate a bounded interval, e.g. 50–5000 ms; used only when enabled. |
| `diagnostics.rx_overflow.clear` | boolean / `true` | After observing bit 2 set, clear **only bit 2**. When false, report without writing and avoid repeatedly counting the same latched assertion. |

Expose cached, typed monitoring descriptors/values (all present with coherent disabled/unavailable defaults; no nulls):

| Key | Meaning |
| --- | --- |
| `source.rx_fifo_overflow.state` | `DISABLED`, `ACTIVE`, `UNAVAILABLE`, or `ERROR`; distinguish unsupported hardware/firmware from a confirmed-clear flag. |
| `source.rx_fifo_overflow.observations` | Monotonic number of **distinct positively observed assertions** within this source session; **not lost samples**. When auto-clear is disabled, rearm only after an observed zero. |
| `source.rx_fifo_overflow.clears` | Successful attempts to write the exact W1C bit; never count a failed write as success. |
| `source.rx_fifo_overflow.last_status` | Last successfully read unsigned 32-bit status value, represented as `long`; initial zero is not a claim that the register is clear. |
| `source.rx_fifo_overflow.last_seen_time_ns` | UTC time of last positively observed bit, or zero. |
| `source.rx_fifo_overflow.errors` | Number of diagnostic transport/read/clear failures. |
| `source.rx_fifo_overflow.last_error` | Bounded final diagnostic error text or empty string. |

Keep the existing `source.reported_overruns` counter (IIOD EOVERFLOW) **independent**. Do not merge it with the hardware observation count. Monitoring snapshots must remain fast, nonblocking, and network-free; cache values with safe publication. Avoid console log spam: log transitions/new assertions and material diagnostic failures, not every poll. Preserve observability after disconnect long enough for a final snapshot.

### Threading and lifecycle decision

**First verify thread reuse; do not assume there is a source-owned settings thread.** At the inspected commit, `Fmcomms2SampleSource.updateConfiguration()` executes synchronously on the *caller's* management thread with a temporary separate IIOD control connection. `JSatInspector.Session` owns a scheduled management executor, but that executor is **Inspector-specific**, and FMComms2 must also operate in standalone/headless decoders. The acquisition worker owns blocking `READBUF` and must never perform diagnostic network I/O; neither the EDT nor `monitoringSnapshot()` may poll hardware.

**Implementation decision:** unless the current checkout contains a suitable source-owned control scheduler used across all FMComms2 clients, introduce **one lazy, source-owned daemon diagnostics worker** only when this feature is enabled. Use its own persistent IIOD management connection, separate from the streaming socket and the temporary runtime-configuration connection. Do not refactor or reschedule the existing synchronous runtime-configuration API merely to share a thread. Do not introduce any worker when disabled.

- Start after basic hardware configuration; establish capability and baseline without counting stale pre-session status. If the baseline status is set and auto-clear is enabled, clear that bit before counting subsequent observations; document the first-observation coverage boundary.
- Observe `UI_OVF`, publish the observation, then optionally clear only that flag. A failed clear must not create artificial repeated events; preserve the observed diagnostic and report failure. If a positive read follows a successful clear, it may represent a new assertion; do not infer an exact event count from polling.
- Use bounded socket timeouts and a fixed-delay poll; do not busy-loop. On unsupported debug access, set `UNAVAILABLE`, stop futile polling, and **continue receiving**. On a transient error, report `ERROR` without silently declaring success; use bounded recovery/backoff or disable polling, but never let it fail normal acquisition solely due to optional diagnostics.
- `requestStop()`, `stop()` and `close()` must cancel blocked diagnostic I/O, close its connection and terminate/join its thread deterministically without deadlocks, leaked sockets/threads, or waiting on the acquisition callback. Preserve the existing source failure and recording-finalization policies. Treat diagnostic failure separately from acquisition failure.
- Do not disturb ongoing frequency/bandwidth/gain updates. The feature must work independently of JSatInspector, and must not require UI interaction or source-specific changes in decoder modules.

### Step 1 quality gate — no hardware required

Extend existing mocked-IIOD integration fixtures (prefer `integration_tests/.../Fmcomms2SourceTest` and `Fmcomms2RuntimeConfigurationTest` or focused adjacent tests). Prove:

1. Default-off opens no diagnostic connection, sends no debug command, allocates no diagnostics worker, and preserves original monitoring/test behavior.
2. Correct `DEBUG direct_reg_access` address-read/value-write wire framing and response parsing, including 32-bit hexadecimal values, nonzero unrelated bits, malformed values, short bodies and IIOD errors.
3. Synthetic sequence `0 → 0x04 → successful clear → 0`: exactly one positive observation and one successful W1C write; assert the write value is **`0x04` only**. Exercise `0x02`, `0x06` and unrelated bits; `0x02` alone never reports overflow or gets cleared.
4. Reporting-only mode never writes hardware and does not count the same sticky assertion repeatedly. Disabled, unsupported, transient read failure, failed clear, restart and final monitoring schema behave as specified.
5. A blocked streaming `READBUF` does not block diagnostics or concurrent runtime retuning. Repeated start/stop/cancel scenarios leave no diagnostics thread/socket and do not deadlock. IQ bytes, indices and timestamps remain unchanged.
6. No real PlutoPlus is required for CI. If hardware is available, **add** a separate, explicitly labeled opt-in smoke test for read support, baseline/clear behavior and an overflow event; never synthesize a hardware PASS.

**Gate 1:** targeted FMComms2 tests, source/inspector compatibility tests, and `mvn -pl integration_tests,inspector -am verify` (adapt module identifiers to actual reactor). All green, no default behavior regression. Review the diff before Step 2.

## Step 2 — selectable FFT averaging domain (existing vs SatDump-like)

### Processing contract

SatDump's classic `FFTPanBlock` converts FFT bins to **logarithmic dB power before** applying exponential averaging (`avg_num`, `alpha = 1/avg_num`). Existing JSatDecode/JSatInspector does the converse. Add a **separate averaging-domain enum**, e.g. `SpectrumAveragingDomain`, rather than overloading the existing *strength* selector (`None/Low/Medium/High/Highest`). Use exactly two choices:

| Enum | Per-observation processing | Default |
| --- | --- | --- |
| `LINEAR_POWER` | `FFT → |X|² → fftshift → EMA(linear power) → 10log10 → display` | **Yes; byte/numerically identical to present behavior within existing tolerances.** |
| `DB_POWER` | `FFT → |X|² → fftshift → 10log10 → EMA(dB power) → display` | No; SatDump-like smoothing order. |

Keep **the existing EMA coefficients and level mappings** unchanged in both modes. Keep the existing window, FFT size, window gain, numerical dB floor, dB axis, peak-per-column reduction, display cadence and frequency mapping unchanged. In particular, do **not** silently switch to SatDump's Nuttall window or normalized spectrum: `DB_POWER` matches the *ordering of smoothing*, not SatDump's complete FFT output or absolute dB calibration. Add no RF/DSP changes to decoders.

Implement the shared post-FFT domain switch in the lowest appropriate **reused** DSP utility (the existing `Spectrum` and `ExponentialAverager` are candidates) so both Inspector and regular monitoring use one definition; **no additional per-frame allocation**. Keep power spectra as input to the selected transform, use existing scratch buffers, convert exactly once, and do not average stale snapshots. Preserve existing nonfinite-value and floor semantics. On any domain change, reset EMA history *once*, without reconnecting the source, losing IQ, or resetting unrelated UI/source state.

### Configuration and UI behavior

- **Inspector:** add a distinct **"FFT averaging domain"** combo (`Linear power`, `dB power (SatDump-like)`) beside the existing averaging-strength combo. Add this to `InspectorSettings`, `InspectorPreferences` and `InspectorAnalysis`; persist using `fft_averaging_domain=LINEAR_POWER|DB_POWER`, defaulting to `LINEAR_POWER` when absent. Changes are live, with the existing debounced FFT-settings path and without touching the source. Maintain compatibility constructors as appropriate for tests/callers.
- **Regular JSatDecode monitoring:** support `ui.spectrum.averaging_domain=LINEAR_POWER|DB_POWER` via `SpectrumSettings`, default `LINEAR_POWER`; update `SpectrumAnalysis` and the RF spectrum controls in `MonitoringWindow` to expose a live domain selector, using the existing observer/controller mechanism. The configured default applies to RF and baseband; the RF UI selector changes RF only, consistent with the existing RF-only smoothing selector. Avoid cross-thread Swing access. If the current code offers a cleaner existing setting route, use that instead and document the equivalent behavior.
- Strictly validate unknown enum values and preserve all previous configuration/serialized preferences. No unexpected UI startup, monitoring, recording or runtime regression. Update `inspector/docs/jsatinspector.md`, `core/docs/spectrum-ui.md` and relevant property references concisely.

### Step 2 deterministic quality gate

Extend `api/.../SpectrumTest`, `inspector/.../InspectorAnalysisTest`, `core/.../SpectrumUiTest`, UI/config/persistence tests and any affected constructor callers. Verify:

1. For a seeded baseline power `P=1`, a one-frame impulse `P=100`, and `alpha=0.25`: `LINEAR_POWER` yields `10log10(0.75·1 + 0.25·100) ≈ 14.108 dB`; `DB_POWER` yields `0.75·0 + 0.25·20 = 5.000 dB`. Check subsequent recovery (linear-power vs dB-domain EMA) and exact deterministic expected formulas.
2. With no averaging or `alpha=1`, both modes produce the same per-frame dB values. With the default mode, existing spectrum assertions and numerical behavior remain unchanged.
3. Cover constant tone, noise, brief burst, mixed spectrum, input NaN/infinity handling, floor clipping, FFT window/size changes, source-rate/center changes, partial/repeated/empty snapshots, frequency shift, screen-width reduction and waterfall generation.
4. Verify that live mode changes clear only smoothing history; the next complete observation seeds new history correctly, retains full dB frames, leaves recording and source acquisition untouched, and incurs no growth of work queues or per-frame allocations.
5. Verify Inspector preference round-trip and missing/invalid-key behavior, generic monitoring configuration, UI selection dispatch on the EDT, and persistence of legacy settings. Tests must not depend on real RF equipment or a real display unless already guarded by the repository's desktop-test convention.

**Gate 2:** targeted DSP/Inspector/core UI tests; `mvn -pl api,core,inspector -am verify` (adapt to actual reactor); finally full `mvn verify` and pre-existing headless/desktop smoke tests supported by the environment. Compare default-mode numerical output before/after using identical deterministic IQ vectors.

## Final acceptance and delivery

Do not mark complete unless both steps and their quality gates pass, except for clearly disclosed external prerequisites. Final response must include:

1. **Step 1:** precise changes, register protocol/bit/W1C semantics, confirmation of thread-reuse investigation, worker ownership, configuration keys, monitoring metrics and limitations (polling may miss hardware-cleared flags; not a lost-sample counter).
2. **Step 2:** enum/config/UI behavior, exact linear-vs-dB order, retained default behavior, numerical parity results, and what remains different from SatDump (e.g. window and FFT scaling).
3. Concise changed-file list, commit identifiers if available, exact commands executed, PASS/FAIL/SKIPPED results and reasons, plus deterministic fixture coverage. State whether real PlutoPlus register access was verified or **NOT TESTED ON HARDWARE**.
4. Any residual risk or objectively necessary follow-up, with no unsupported claims. **No generated code dumps, boilerplate reports or irrelevant feature proposals.**

### Technical reference links

- JSatDecode source: https://github.com/dariol83/jsatdecode/tree/master/source_fmcomms2
- JSatDecode Inspector: https://github.com/dariol83/jsatdecode/tree/master/inspector
- JSatDecode FFT utilities: https://github.com/dariol83/jsatdecode/tree/master/api/src/main/java/eu/dariolucia/jsatdecode/dsp/fft
- SatDump classic FFT processing: https://github.com/SatDump/SatDump/blob/master/src-core/dsp/fft/fft_pan.cpp
- SatDump Pluto register handling: https://github.com/SatDump/SatDump/blob/master/plugins/sdr_sources/plutosdr_sdr_support/plutosdr_sdr.h
- ADI AXI ADC `UI_STATUS`, `UI_OVF` and `UI_UNF` (RW1C): https://analogdevicesinc.github.io/hdl/user_guide/ip_cores/axi_adc/index.html
- libiio register fallback semantics and cross-client caveat: https://github.com/analogdevicesinc/libiio/blob/main/device.c
- libiio `iio_reg`: https://developer.analog.com/docs/libiio/main/tools/iio_reg/
