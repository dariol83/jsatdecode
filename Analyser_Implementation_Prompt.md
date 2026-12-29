# JSatInspector — Signal Discovery & Analysis Framework

> **Project decision, 2026-12-29:** Analyser development has been discontinued.
> The `analyser` branch is retained for reference, and no further work is
> planned unless explicitly requested. The implementation instructions and
> phase gates below are historical and do not authorize continued work. See
> the [analysis README](analysis/README.md) and
> [qualification test record](QUALIFICATION_TESTS.md).

## Incremental implementation prompt for an agentic coding environment

**Target:** `dariol83/jsatdecode` — JSatInspector and reusable analysis modules  
**Scope:** Phases 1–5, from live signal detection to evidence-supported protocol and channel-coding identification  
**Platform:** Java 25+, Maven, JPMS and classpath compatibility (retain the existing Windows/Linux launch and deployment model)  
**Design type:** optional, source-independent, extensible, resource-bounded signal investigation framework  
**Status:** historical implementation specification; the proposed algorithms and gates are not claims of completed or qualified work

---

## 0. Instructions to the implementation agent

Implement the Signal Discovery & Analysis Framework (SDAF) for JSatInspector. Work incrementally, one phase at a time, following the phase boundaries and acceptance gates in this document. Do not implement Phases 1–5 as one large change. The objective is a clean, reusable, explainable engineering tool, not a universal blind decoder and not a collection of ad-hoc mission-specific heuristics.

The user shall be able to tune JSatInspector, start a scanner, observe dynamically detected signals in the currently acquired spectrum, select one or several candidates (or manually define a region), and initiate independent investigations. Investigations shall progressively provide measured RF parameters, ranked modulation and coding hypotheses, recovered symbols and bits, recurring patterns, candidate frame structures, and validated decoding results where available. Information shall update while reception continues. The same analysis engine shall operate on recorded IQ through existing file-source providers. A user shall be able to understand the evidence leading to a conclusion, inspect alternatives and export reproducible results.

### 0.1 Mandatory working rules

1. Read the actual repository, all applicable `AGENTS.md` instructions, module descriptors, POMs, deployment packaging, integration tests, API/source documentation, and existing Inspector code before changing anything. Treat the current checked-out revision as authoritative; reconcile illustrative names in this prompt with the real code. Do not create a second implementation of an existing reusable component.
2. Record the starting branch, commit SHA, clean/dirty status, JDK/Maven versions, operating system, and baseline test results. Preserve unrelated work. If the starting branch is not specified, use the authorized checkout/default branch as the baseline and create a dedicated local implementation branch; do not silently change the target branch. Record the baseline SHA in the implementation reports.
3. Run the existing baseline tests before modifying the code, including `mvn clean verify` at reactor root and the Inspector test suite (`mvn -pl inspector -am verify`). Run existing relevant opt-in desktop and recorded-signal checks if fixtures and environment are available. Record test failures, environmental limitations, and measured baseline performance. Do not treat pre-existing failures as newly passing tests or conceal them by changing expectations. An unresolved baseline failure affecting the change is a blocker until explained and agreed.
4. Review the existing leased-sample contract and source/recording lifecycle in detail. Establish the exact insertion point before writing a new analysis acquisition path. Preserve the existing single-source acquisition chain; do not open a second connection to the same SDR or instantiate a mission-decoder runtime simply to inspect a signal.
5. Prefer deterministic, dependency-light Java implementations. Reuse shared FFT, FIR, resampling, DSP and decoder facilities where contracts and numerical behaviour are appropriate. Use jradio or the user's CCSDS Java libraries where justified, subject to API, module-path, licensing and dependency review. Do not add a native library, Python service, GNU Radio subprocess, GPU runtime or ML dependency as a requirement for Phases 1–5. Do not duplicate codec implementations merely to avoid a legitimate dependency.
6. No unrelated refactoring, unnecessary abstractions, speculative generalisation, duplicated settings, placeholder algorithms passed off as implemented features, catch-all exception suppression, unbounded collections, gratuitous copying, or undocumented hardcoded signal-specific assumptions. Every algorithm shall have a documented domain of applicability, parameters, units and limitations. Reuse the project's coding conventions, immutable data contracts and test style.
7. Introduce the minimum necessary public APIs. Keep stable contracts separate from implementation details. Every new API shall have Javadoc covering ownership, units, threading, bounds, resets, failure semantics and versioning where relevant. Compile and test on Java 25, preserving JPMS and classpath launches. No new reflective-access overrides or split packages.
8. The analysis feature shall be OFF by default and not start scanning or analysis automatically on connect. When disabled, baseline acquisition, spectrum, waterfall, settings, recording, diagnostics, source providers, decoder applications and deployment behaviour shall be unchanged. Existing saved preferences and CLI invocations shall remain valid. No analysis dependency shall be mandatory for existing JSatDecode CLI/mission-decoder operation. Inspector shall continue to launch and operate with no analysis providers installed.
9. Implement each phase with implementation code, unit/integration/regression tests, numerical fixtures and documentation. Run its quality gate before continuing to the next phase. Make each phase reviewable as a small coherent change set; if commits are requested, commit each passing phase separately. Do not push, merge, open PRs, publish artifacts or modify other repositories unless explicitly authorized by the user. Do not proceed past a failed gate by weakening it, changing existing behaviour, or silently dropping tests.
10. No unsupported statements such as "signal identified", "frame decoded", "zero drops", "CRC valid" or percentage confidence. A conclusion must be tied to measured evidence and the exact transformation/configuration used. Distinguish asserted observations, hypotheses and validated results. Unknown/inconclusive is a normal and useful outcome.
11. The named module boundaries and interfaces below express intended separation of concerns. Resolve actual names, packaging, APIs and minimum dependencies during Phase 1, documenting deviations. Do not gratuitously break the established API or reorganize the existing modules to fit a diagram.

### 0.2 Execution and acceptance discipline

At each gate provide: revision, scope delivered, exact commands and their exit codes, test counts, fixture IDs/checksums, numerical results including negative controls, performance comparisons, known limitations, deviations, and an explicit `PASS`, `FAIL`, or `BLOCKED / NOT EXECUTED` for every required gate item. A skipped fixture or unavailable SDR is not a pass. If a change causes a regression, repair the change and re-run all relevant gates; do not hide the failure by altering prior expectations.

Use deterministic synthetic fixtures as mandatory CI gates. Captures/validated decoder outputs supplied by the user are mandatory for the corresponding real-signal qualification gate. If a necessary capture, external reference output, hardware or desktop is unavailable, state precisely what is missing and request it; do not invent results. Development may continue within the current phase using synthetic fixtures, but do not declare that phase fully qualified or proceed to the next phase until its required checks pass or the user explicitly approves a documented deferral. In particular no final live-performance claim is possible without hardware qualification.

---

## 1. Objectives, scope and non-goals

### 1.1 Functional objectives

- Discover signals within the **currently acquired usable bandwidth** (a single tuned frequency/sample-rate configuration); multi-frequency sweeping and satellite scheduling are out of scope.
- Detect spectral and temporal candidates; track their centre, bandwidth, power, availability and drift. Preserve stable identities across successive observations where supported by evidence.
- Let the user select multiple candidates or manually select/edit a region, start/stop/reset analysis per candidate and inspect results while the receiver and recorder continue independently.
- Extract selected signals into phase-continuous, anti-aliased baseband channels with a known effective sample rate and time/frequency mapping.
- Determine RF characteristics, detect residual carriers and subcarriers, estimate candidate symbol rates, and classify likely modulation families without requiring a mission configuration.
- Attempt demodulation with bounded alternative hypotheses, exposing carrier/timing lock, constellation, recovered soft symbols and candidate bits, and distinguish lock from successful data recovery.
- Investigate bitstreams for known and unknown recurring markers, periodicity, frame length/alignment, structural fields and candidate line codes; explicitly distinguish recurring patterns from frame synchronisation.
- Try standard coding, randomisation and protocol profiles (especially CCSDS telemetry) using evidence from the prior stages and independent frame/FEC/CRC/header checks. Do not claim arbitrary blind code reconstruction.
- Export candidate findings, reusable configuration/hypotheses, plots/data as appropriate, selected channel IQ, soft/hard bits, candidate frames and validated frames with unambiguous metadata and provenance. All raw data exports are explicit user actions or explicitly configured bounded recordings.
- Operate on live samples and file-source samples through the same analysis code, with repeatable offline verification and tuning. Keep the engine available to future headless tools without Swing or concrete hardware dependencies.

### 1.2 Non-goals of Phases 1–5

- Arbitrary blind discovery of unknown generator polynomials, LDPC parity-check matrices, turbo codes, interleavers, scramblers, encryption keys or protocol semantics. Provide extension hooks for future research, but do not implement those research features now.
- Universal reliable classification at arbitrary SNR, short burst lengths or bandwidths; overlapping/co-channel signals and deep fades may remain unresolved.
- Transmitter identification from tuning frequency, information content or a statistical modulation match alone. Mission-specific decoders may provide optional validation, not hardcoded classifier answers.
- General-purpose source separation, massive parallel full-band demodulation, unconditional continuous raw IQ archiving, internet-based databases or cloud processing.
- AI/ML training, inference runtimes, labelled training models or model downloads, GPU/native acceleration, multi-SDR coherent processing or SDR transmit functionality.
- Replacing established JSatInspector features, source implementations, JSatDecode decoder contracts or validated mission decoders.

---

## 2. Baseline and integration constraints

### 2.1 Repository facts to verify at the starting revision

The currently documented architecture separates `api`, `core`, `inspector`, sources (`source_file`, `source_fmcomms2`, `source_rtlsdr`), distribution providers, `decoder_base`, mission decoder modules, `integration_tests` and `deployment`. Inspector is a standalone Swing application using API and core's shared source registry and spectrum/UI facilities, without creating a decoder runtime/distributor. It supports the existing factory service discovery and IQ recording in CF32/CS16. Additional source providers may have been introduced since this specification was written; the interface must remain source-independent.

Relevant starting points (verify names and paths at the baseline):

- `README.md`, reactor `pom.xml`, module-level POMs and `module-info.java` files
- `inspector/README.md`, `inspector/docs/jsatinspector.md`, Inspector receiver, acquisition/recording, window and analysis classes/tests
- `api/README.md`, `core/docs/java-modules.md`, `core/docs/configuration-reference.md`, `core/docs/architecture.md`, `core/docs/runtime.md`
- `SampleSourceFactory`, `SampleSource`, `ManagedSampleSource`, `LeasedSampleSource`, `LeasedSampleBlock`, `ComplexSampleBlock`, `IqBufferPool`, `IqBufferLease`, `RuntimeConfigurableSampleSource`
- `ComplexFft`, spectrum/window/averager/frame abstractions, reusable ring buffers, shared Swing spectrum widgets and existing numerical FFT tests
- existing software decimation and the documented effective-rate and frequency-axis conventions
- `decoder_base`, documented decoder plug-ins and tests, validated mission decoders (e.g. Hinode/Elektro-L) and their codec/DSP dependencies
- `deployment/README.md`, packaging/launch checks and independent modular-consumer integration tests

The existing Inspector documentation states that the FFT worker owns its plans/scratch, acquisition does not perform FFT/Swing work, UI spectrum frames can be reduced/coalesced, recordings are independently queued, and source/runtime information has known limitations for detecting hidden sample losses. Verify that these conditions hold on the target revision. Keep their semantics intact.

### 2.2 Integration point and data plane

Attach SDAF logically to the same **effective complex IQ stream after existing Inspector software decimation** and before display-specific FFT averaging/reduction. The scanner must not infer detection from a reduced UI raster or displayed dB values. Reuse full-resolution numerical spectrum products when compatible with the scanner's independent analysis requirements; otherwise create a bounded, independently scheduled scanner FFT worker using existing primitives. Do not alter the user's spectrum settings to suit the scanner or couple scan cadence to waterfall draw cadence. Source tuning and effective sample rate shall be taken from actual source/session metadata where available; mark requested/unverified or unknown metadata rather than mislabelling absolute frequency.

The scanner and channel analysis are consumers, independent of spectrum display and IQ recording. Only start their data path when enabled. No hardware configuration writes, retuning, AGC/FFT changes or pause of acquisition as a side effect of selecting a signal.

```mermaid
flowchart TD
  SRC[Existing source provider] --> DEC[Existing Inspector software decimation]
  DEC --> UI[Existing spectrum and waterfall]
  DEC --> REC[Existing IQ recorder]
  DEC --> TAP[Optional analysis ingress - bounded and nonblocking]
  TAP --> SCAN[Wideband scanner]
  TAP --> CH[Shared channel extraction worker]
  SCAN --> TRK[Candidate tracking and selection]
  TRK --> CH
  CH --> A[Channel session A]
  CH --> B[Channel session B]
  A --> ENG[Analysis scheduler and evidence engine]
  B --> ENG
  ENG --> R[Immutable throttled result snapshots]
  R --> WIN[Inspector analysis panel]
  R --> EXP[Explicit export / headless result consumer]
```

### 2.3 IQ ownership, ordering and concurrency

- Preserve the existing borrowed read-only sample semantics. For asynchronous handoff, retain an independent claim before publication, and close it exactly once on processing, rejection, cancellation, failure, stale epoch or shutdown. Legacy blocks must obey their documented defensive-copy/retention contract. Do not expose backing storage or capture scoped array/view access beyond a callback. Never mutate source-owned data.
- Use fixed, bounded ingress capacity by **bytes and block count**; nonblocking submission only. Limit retained source lease bytes well below source pool headroom. Do not compete with the recorder for unbounded source blocks. Prefer immediate bounded channel extraction and analysis-owned compact rolling histories rather than holding full-rate input leases for deep analysis. Analyze per-channel IQ from its own pool/storage; copy deliberately only at a necessary ownership/transformation boundary.
- Give acquisition and recording priority over analysis. Do not run channel filtering, FFTs, deep analysis, I/O, blocking logs or listener callbacks on the acquisition thread. On ingress saturation, stop accepting the affected observation or drop only analysis data with explicit accounting and a discontinuity marker; never block the producer to save an analysis result. Restart coherent observations after a gap. For compatible existing synchronous numerical observations, preserve the current fast path and do not lengthen the producer call with new DSP.
- Supply sequence/index and time/frequency metadata across products. Use streaming FIR/oscillator state and fractional rate/phase bookkeeping across input blocks. Decimation must filter before reducing samples. Resampler or filter group delays shall be represented in sample-origin mappings and frame timestamps. Offsets refer to effective sample indices; distinguish signal UTC/sample time, observation time and UI wall clock. Do not assume source timestamps are hardware timestamps.
- Define a monotonically increasing acquisition epoch on connect/disconnect and every effective RF/sample-rate/centre-frequency change that invalidates observations; handle failed/partial retunes using existing source contracts, not assumed readback. A changed input channel or discontinuity invalidates only relevant derived results. Track an analysis continuity generation within each valid RF epoch. A gain/AGC setting change at least invalidates affected amplitude/noise/statistical evidence; define reset rules explicitly. Never combine data across retuning or known gaps, even if frequencies subsequently return to the same values. Mark continuity as unknown when it is not directly observable.
- UI calls shall be published as immutable, coalesced snapshots using appropriate Swing EDT handoff; UI operations do not block DSP workers. Establish explicit thread ownership for stateful DSP, session state, workers and exports. Ensure a cancelled or old-epoch session cannot publish newer-state-looking results. Deep computations check cancellation and deadlines at bounded intervals.
- Worker shutdown shall be deterministic, including stop while source is live, disconnect, file EOF, source failure, plugin exception, retune, restart, window disposal, executor rejection, and rapid repeated start/stop. Stop analysis independently of recording. No resource/lease leaks, file handles or worker tasks after shutdown. Do not deadlock waiting for an EDT callback. Never change current recorder loss-reporting semantics.

### 2.4 Resource and performance policy

Use named, validated analysis settings with finite, documented bounds. Define defaults only after baseline profiling; initial engineering defaults are four active channel sessions, 64 retained candidates, top 3–4 active demodulation hypotheses per channel, and a rolling per-channel history of up to 10 seconds, subject to a global analysis-owned IQ/history budget (initial proposal: 64 MiB payload; separately budget ingress retained-source bytes, soft bits, reports and scratch). A duration is a maximum, not a reservation. Additional configured concurrency is accepted only when resources fit budget. If an observation cannot fit, report it and shorten/reject it rather than allocate unbounded memory. Bound every queue, result/history cache, sample/artifact store, automatic hypothesis count, pairwise pattern search, plugin instance count, FFT size, report refresh cadence and export workload.

Separate fast periodic monitoring from deep asynchronous analyses. Schedule ready plug-ins based on data availability, relevance and cost, with fairness across selected channels. Run at most a bounded number of expensive analyses concurrently. Use bounded attempts, configurable rate limits and deadlines; reuse shared derived products rather than repeating an FFT/resampler for each hypothesis. Do not re-run a costly unsuccessful trial on unchanged data; use backoff and evidence/window triggers. Record cancelled, skipped, expired, throttled and failed jobs; none implies negative signal evidence.

For perspective, CF32 payload at 2 Msps is 16 MB/s (~160 MB/10 s), versus 0.8 MB/s (8 MB/10 s) at 100 ksps for one extracted channel. A full-band pretrigger buffer is not free: bound it separately and optionally enable it. Per-channel history should begin at selection or a bounded explicitly reported pretrigger origin. Hidden source loss cannot be inferred merely from analysis queue health.

Baseline objective (proposed acceptance target, not a measured capability): compare identical builds and input/source settings with analysis OFF/ON using repeatable workloads. With OFF, no analysis workers, queue, retained claims, FFTs or rolling histories shall be active; no material acquisition/recording throughput, memory, or CPU regression beyond measured run-to-run variance (investigate changes >5% in comparable median throughput/CPU; document noise and absolute costs). With ON at 2 Msps, test scanner plus up to four narrowband channels on a recorded/real-time-paced and hardware workload; require no **additional observed** acquisition/recording drops, no analysis-caused failure, bounded memory/queue occupancy, responsive UI, and honest throttling. Expensive algorithms need not run at full-band sample rate or complete every requested window. Establish the reference computer, settings, channel bandwidths, aggregate CPU/memory, source sample indexing and recorder reference before judging performance. Record latency and allocation rate; do not present targets as hardware-independent guarantees. Optional targets for the supported reference profile: 250–1000 ms live scanner refresh, UI analysis refresh at most 5 Hz, no analysis-induced EDT stalls >200 ms in normal operation (measure; exclude unrelated system pauses). Tune based on evidence, documenting deviations and maintaining bounds.

---

## 3. Target module architecture and extension contracts

### 3.1 Proposed module breakdown

| New Maven module | Responsibility | Allowed dependency direction |
|---|---|---|
| `analysis_api` | Stable, UI-independent analysis SPI, descriptors, lifecycle, immutable evidence/artifacts and context contracts | Existing `api` and Java SE only; avoid third-party dependencies |
| `analysis_core` | Bounded ingress, session/channel lifecycle, scanner coordination/tracking, extraction, scheduler, hypothesis/artifact graph, provider discovery, result aggregation/export | `analysis_api`, existing `api`, reusable DSP where justified; no Inspector or concrete source/provider dependencies |
| `analysis_rf` | Numerical spectrum/energy detection, RF/time/spectral parameters, rate/modulation feature extraction | `analysis_api`, permitted shared DSP/API; no `analysis_core` implementation dependency |
| `analysis_demod` | Generic demodulation, synchronizers, symbol mapping and soft-output/line transformations | Same; reuse `decoder_base` and jradio as appropriate |
| `analysis_bitstream` | Bit/soft-bit analysis, line-code trials, known/unknown marker search, frame periodicity, structural statistics | Same; no mission-specific dependencies |
| `analysis_ccsds` | Standard satellite coding hypotheses, decoding/verification, CCSDS and other initial protocol recognizers | Same; appropriate codec dependencies isolated to this provider |
| `inspector` (existing) | Analysis controls, overlays, detailed views, optional integration with engine | API/core through public stable interfaces; no compile-time dependency on specific analysis providers |

Use logical partitioning within modules where fewer physical modules are demonstrably cleaner; preserve the service boundary and dependency direction. Do not have a plug-in depend on another plug-in's implementation. Share algorithm utilities or typed artifacts explicitly rather than calling plug-in classes directly. Consider moving truly general reusable DSP primitives into an appropriate shared existing or new non-UI utility module, only if justified; do not make `analysis_api` depend on concrete provider or UI components. A plug-in is not a full mission decoder or an Inspector panel.

```mermaid
flowchart TD
  I[inspector] --> AC[analysis_core]
  I --> API[Existing api/core public services]
  AC --> AA[analysis_api]
  AC --> API
  RF[analysis_rf] --> AA
  DM[analysis_demod] --> AA
  BS[analysis_bitstream] --> AA
  CC[analysis_ccsds] --> AA
  DM --> DSP[Reusable DSP / decoder_base where needed]
  CC --> CODEC[Verified codec utilities]
  AA --> API
  AC -. ServiceLoader discovery .-> RF
  AC -. ServiceLoader discovery .-> DM
  AC -. ServiceLoader discovery .-> BS
  AC -. ServiceLoader discovery .-> CC
  FUT[Future blind-code / ML providers] -. same SPI .-> AA
```

In the packaged modular Inspector, include `analysis_api`, engine and selected analysis providers; resolution of actual provider JARs must be optional. Inspector baseline remains usable when provider(s) are absent; degrade visibly, not with missing-class linkage errors. If the engine itself is made optional via a facade service, absence disables analysis cleanly; do not introduce complicated classloading just to achieve this. Standard named modules with `uses`/`provides` and matching `META-INF/services` support the established modular and classpath launch styles. Extend deployment module-graph allowlists, packaging tests and external-consumer tests only for the deliberately introduced dependencies. Keep JSatDecode deployment free of Inspector-specific providers by default. Installation at process startup is sufficient; hot-reloading untrusted Java code is not required. Providers are trusted installed code, not sandboxed extensions; validate registration and descriptors, report load errors, isolate runtime exceptions and disable repeatedly failing providers. Never imply that arbitrary blocking or malicious native/plugin code can be safely preempted in-process.

### 3.2 Service-provider contract (illustrative Java shape)

Specify the SPI before implementing algorithm modules, adapting types to existing project conventions. Keep public input/output types independent of Swing, concrete receivers and third-party DSP classes. An example shape:

```java
public interface SignalAnalyserFactory {
    AnalyserDescriptor descriptor();
    SignalAnalyser create(AnalyserConfiguration configuration);
}

public interface SignalAnalyser extends AutoCloseable {
    AnalysisResult analyse(AnalysisInput input, AnalysisContext context);
    // Reset/discard incremental state for a defined observation discontinuity.
    void reset(AnalysisResetReason reason);
    @Override void close();
}
```

This is not a requirement to use these exact Java signatures. In particular, implement an explicit applicability/readiness contract (`supports` or declarative requirements), stateful streaming/incremental support and cancellation/deadline context. Separate descriptor-level applicability (metadata, required artifacts, observation duration/size, supported domain) from processing. `analyse` shall not fetch hardware data, block waiting for new samples, write the UI, invoke other plug-ins, or spawn unmanaged threads. It processes an already bounded, valid observation/artifact set under engine scheduling. If a separate incremental interface is cleaner, introduce it with precisely documented ownership and invocation order. Only one owner invokes any stateful instance serially (unless a contract explicitly provides safe parallelism). Allocate instances per channel/hypothesis as required; never share mutable recovery state across candidates implicitly.

Each descriptor shall expose:

- Globally unique stable ID, display name, implementation/version and SPI compatibility version, category, descriptive applicability/limitations.
- Required/optional typed inputs and produced artifact/evidence types, minimum sample/bit count and span, necessary upstream metadata/observations, supported rate/domain/bandwidth where meaningful.
- Configurable parameters with units, default, bounds and descriptions; reuse `api.config`-style conventions if appropriate. Validate cross-parameter constraints and reject invalid configuration before starting a trial.
- Fast/periodic vs deep/incremental execution characteristics, estimated cost/memory class and whether cancellable; scheduling budgets enforced by the engine regardless of provider self-report.
- Optional profile tags (generic RF, satellite PCM/PSK/PM, CCSDS, burst, etc.), not hard-coded mission labels.

Define deterministic registration order, duplicate-ID error semantics, missing/incompatible-provider reporting, config persistence/versioning, and failure isolation tests. No UI coupling to exact provider class names. Optional algorithms not installed shall appear unavailable rather than failed or negative evidence. Adding a normal provider should require its JAR/dependencies/service registration and optionally a profile/config entry, but no edits to core's scheduling logic or Inspector's hardcoded class lists.

### 3.3 Typed artifact and evidence model

Use explicit immutable typed metadata/result objects; do not use string-keyed untyped `Map<String,Object>` as the main data plane. Define a stable extensible artifact kind/schema identifier and a negotiated schema version. Built-in data types remain strongly typed; external kinds can register descriptors and metadata/rendering fallbacks without adding a closed enum case or an `instanceof` branch in core for every future provider. Bulk IQ/symbol/bit artifacts use bounded leased/read-only storage with explicit lifecycle and metadata; result views hold small handles/metadata, not unbounded arrays. Allow efficient read-only windows/slices and explicit pinning/expiration. Exporting an expired artifact is an explicit error. Do not expose mutable primitive arrays in public results.

Minimum artifact families required across Phases 1–5:

| Artifact family | Required semantics/metadata (in addition to common provenance) |
|---|---|
| Wideband PSD | FFT/window/overlap/averaging, bin-frequency axis, power convention, observation span, effective rate, noise/guard/masks |
| IQ channel window/stream | Complex sample rate (Hz), centre/reference RF frequency, signed DDC offset, filter/decimation parameters, valid bandwidth, ordered sample/time mapping, gap/validity metadata |
| RF feature observations | Feature ID, numerical values, units, window, method, uncertainty/resolution and applicability |
| Symbol-rate hypotheses | Candidate rates in symbols/s, harmonics/subharmonics, estimator/evidence, uncertainty and applicable signal transformation |
| Modulation hypotheses | Family/order/waveform, carriers/subcarrier, sample/rate bounds, phase convention, alternative interpretations, supporting/refuting evidence |
| Soft symbols and soft bits | Stage, timing, I/Q or LLR/metric representation, sign convention, scaling, symbol mapping, valid windows, ambiguity, acquisition/transient/drop masks |
| Hard bits | Bit convention, symbol/line decode stage, polarity, bit order and sample/time mapping, rates (channel symbols/chips vs decoded bits/s), known erasures/gaps |
| Pattern/frame candidate | Pattern bits/length, stage, offsets, matching distances, interval/length evidence, confidence/false-alarm context, holdout findings |
| Decoding trial and codeblock | Explicit operation sequence, code/profile parameters and conventions, input/output lengths/rates, corrections/syndrome or path metrics, alignment, rejected/accepted reasons |
| Frame result | Candidate vs validated, precise validation checks and basis, frame type/length, optional parse results, timestamps/origin, data artifact reference; separate raw received, corrected and de-randomized products |
| Future features | Documented feature arrays or typed new artifacts with shape, units, applicable metadata, model/feature schema version; no model dependency in API |

Common provenance must include session/candidate ID, acquisition epoch, continuity generation, observation range(s), effective rates/absolute frequency where known, timestamps/source confidence, parent artifact IDs, algorithm version and parameters, hypothesis ID, data quality and result status. Allow multiple outputs and conflicting alternatives from one observation. Preserve actual measurements, not merely conclusion text. Use stable IDs and schema version in exports. Add a generic text/table/series artifact metadata presentation path so third-party evidence can be shown without a custom UI plug-in. Specialized spectrum/constellation/bitstream views can be supplied by Inspector based on common artifact types.

### 3.4 Hypothesis/evidence engine: graph, not fixed decoder pipeline

Maintain a bounded directed acyclic **per-observation derivation graph** of immutable inputs, transformations, and evidence. Allow the same input to be examined by multiple providers, shared intermediate results and branching/alternate operation order. A result can activate another eligible analyser. Iterative refinement generates a new observation/hypothesis revision; never allow unbounded cycles of transformations. Identify equivalent trials by canonicalized configuration, input artifact/window identity and algorithm version; cache/deduplicate only within valid data/epoch boundaries. Schedule only ready work and allow user pins/overrides (e.g. known symbol rate), marking manually supplied parameters distinctly from inferred ones. A provider returning unsupported or needing more samples is not a failure. Independent evidence is not double counted because two implementations used the same FFT/bitstream peak.

```mermaid
flowchart TD
  IQ[Channel IQ] --> EST[RF features and rate candidates]
  EST --> H1[BPSK, rate A]
  EST --> H2[BPSK, rate B]
  EST --> H3[PCM/PSK/PM, subcarrier C]
  H1 --> S1[Soft symbols A]
  H2 --> S2[Soft symbols B]
  H3 --> S3[Recovered subcarrier symbols]
  S1 --> BP[Bitstream pattern analysis]
  S2 --> V[Viterbi trial]
  S3 --> V
  V --> P[ASM / unknown marker search]
  BP --> E[Evidence comparison]
  P --> F[Aligned RS / CRC / protocol trials]
  F --> E
  E --> R[Ranked alternatives and validated results]
```

Each evidence item: `OBSERVATION`, `SUPPORTS`, `REFUTES` or `QUALITY_WARNING`, with source method, applicability, measurable score/statistic, threshold and units, sample/bit range, independence/provenance, and explanatory text. Distinguish evidence unavailable (insufficient data, unsupported, budget, cancellation) from refutation. Separate measurement uncertainty (e.g. Hz) from hypothesis confidence. Use ordinal statuses such as `OBSERVED`, `CANDIDATE`, `SUPPORTED`, `STRONGLY_SUPPORTED`, `VALIDATED` only with documented rules for each family; separate execution lifecycle (`WAITING_FOR_DATA`, `QUEUED`, `RUNNING`, `THROTTLED`, `FAILED`, `CANCELLED`, `STALE`, etc.). No fabricated calibrated probabilities. Numerical ranking scores are explicitly heuristic until calibration on held-out fixtures; don't compare incomparable raw DSP metrics. A validation state means exact checks passed on specified independent observations, not proof of mission identity or uniqueness. When no hypothesis is supported, emit `UNKNOWN`/`INCONCLUSIVE` with a reason; retain competing alternatives.

Define global/per-session limits on graph depth, active branches, children per hypothesis, total trials per observation, cache entries, artifact retention, compute budget, retry cooldown and session expiry. Prune weak/redundant hypotheses with auditable reasons, not simply the first to lock. Preserve user-pinned candidates within bounded limits; report when a pin cannot be scheduled. Track stable candidate IDs across scanner updates; selection is not invalidated by every small frequency estimate change. Coherent retunes of a channel must be explicit, bounded and reflected in provenance; no phase discontinuity without a reset or documented phase-preserving adjustment. Multi-signal sessions shall not share mutable hypotheses or mix sample origins.

### 3.5 Extension hooks for Phase 6 (design now; do not implement research algorithms)

- Future blind coding providers consume soft bits, hard bits, pattern/structure evidence, candidate block/period lengths, and previously transformed artifacts; produce code-family/parameter hypotheses and optional decoder trial configurations. The core must not restrict hypotheses to a fixed enum of currently known codes. A future validator can contribute independent checks without editing the scheduler.
- Future ML classifiers consume permitted IQ windows or derived features and produce ranked class/rate/structure hypotheses with model version, training-domain applicability, preprocessing/normalization, scoring convention/calibration state and quality warnings (including out-of-distribution/abstention where supported). Classical validation remains authoritative. Allow user configuration and disablement. No ML libraries, training datasets, network calls or opaque model dependency required now.
- Future protocol profiles register supported markers, coding/decoding stage prerequisites, validators and output artifacts. Allow alternate pipelines without hardcoding CCSDS inside core. A known mission-specific decoder adapter may be added later to compare outputs, but the blind engine must not depend on it.
- Add an integration test provider with a novel artifact kind and novel hypothetical coding/modulation label, exercising discovery, scheduling, evidence, generic display/export and cancellation. A future feature-provider/classifier shall attach to the same API without modifying existing algorithms, core hardcoded switches or baseline Inspector acquisition. Test on both modular and classpath launches. No unimplemented public placeholder that silently reports successful processing.

---

## 4. User interface, configuration and reproducibility

Integrate an optional, collapsible or separate `Signal Discovery & Analysis` panel into the existing Swing application; follow current UI conventions, reuse panels/widgets where possible. Do not replace the main spectrum/waterfall or move existing essential controls unnecessarily. Introduce controls incrementally as capabilities are delivered, disabling unavailable actions with clear reasons rather than decorative placeholders. All analysis runs locally.

| UI element | Required behaviour |
|---|---|
| Scanner on/off | Starts/stops discovery independently of acquisition and recording; visible state and errors. A sensitivity control (detection threshold in dB above the local noise median) is exposed directly in the scanner panel. Opening a channel via the UI suspends the scanner (toggle disabled while a channel is active); closing the last channel resumes it if it was running |
| Spectrum candidate overlay | Centre and bounds, candidate IDs/status; toggle overlay; preserve current frequency axes, waterfall rendering and spectrum scaling |
| Candidate table | Frequency (absolute or relative), occupied bandwidth/definition, SNR or relative evidence with units, type/occupancy, age/last seen, status, quality flags; stable sorting and multi-selection. Hidden while the scanner is disabled |
| Manual candidate | One dialog with multiple editable rows (offset + full passband per row, pre-filled from selected candidates or a blank manual row); the selected row opens the single channel within the acquired useful passband; do not silently retune SDR |
| Start/stop/reset analysis | The UI manages a single channel: opening a channel replaces the current one, and the open channel can be modified (offset and bandwidth) through one dialog. UI-opened channels are never dropped on signal loss (indefinite hold); the engine-level candidate-loss hold remains configurable through the provider API |
| Per-signal detail | Single-channel detail (no table, since the UI manages one channel) shown on multiple label rows: identity/binding, offset, passband, rate, relative power, generation and sampled occupancy; plus live time/frequency/rate/quality history; RF features; ranked alternatives, evidence and existing stages' artifacts, precise state and observation age |
| Hypothesis controls | Pin/enable/disable/try alternatives, declare manual priors, cap duration and complexity; history of accepted/rejected/insufficient trials |
| Visualisations (introduced when meaningful) | Channel spectrum/time trace, instantaneous phase/frequency, constellation, symbol-rate/periodicity plots, marker/frame offsets, coding/CRC statistics; clearly identify the input stage and units. The selected-channel plot stays visible at any window width (fixed minimum width with horizontal scrolling) |
| Export actions | Session report JSON plus concise text summary (or CSV for tabular data), optional selected IQ/bits/soft bits/frame outputs; choose destination; no disk writes merely from scanning |

Use stable IDs, sortable raw numerical values and meaningful display units rather than string sorting. Update EDT on coalesced snapshots (e.g. 2–5 Hz), not per sample/FFT event; never paint from mutable analysis buffers. When many candidates are present, cap UI history and rendering effort and show truncation. After source loss/retune, show prior reports as stale/closed with correct old metadata or clear them according to defined user-facing behaviour. UI update availability shall not affect recorder losses or processing. Access settings and user preferences via the established Inspector mechanisms; new preference defaults OFF, backward-compatible loading and validation. Persist only settings, not large histories/automatic analyses or sensitive/raw payloads. Validate all settings including maximum memory, count, rate, window sizes and paths before use, and show errors without destabilising reception.

### 4.1 Session and export format

Define a versioned analysis session/report schema early and extend compatibly. Include: source ID and verified/requested capture metadata, input rate and tuning, analysis epoch and windows, relevant gain/bandwidth/filter/decimation settings, observations/quality warnings, scanner and channel configuration, provider versions, hypotheses (including rejected alternatives and reason), evidence and validation counts/denominators, budget/overrun metrics, timestamps, artifact references and exact transformation chain sufficient for replay. Use explicit enum/status field meanings and units; use standard JSON finite numeric values (not NaN/Infinity), null/unknown states and deterministic ordering for reproducible replay comparisons. Use UTC for absolute time when known, sample offsets regardless. Reports should remain readable when new providers/fields are introduced. Record export errors and prevent unintended overwrite using existing file writing conventions. Explicit raw channel IQ exports CF32/CS16 with actual effective channel rate, centre/reference frequency, sample origin, gain/normalization and gaps in metadata; preserve legacy file recorder format and filenames unchanged. For soft/hard bits, document encoding, scaling, packing, bit order, bit count, polarity, stage, mapping, alignment, erasure/gap semantics and sample ranges in a sidecar/manifest. Candidate frames and validated frames must be separate or carry an unmistakable per-record status; do not overwrite raw evidence with corrected outputs. Include optional checksums for exported artifact files. Do not convert an uncertain carrier frequency estimate into calibrated RF metadata without indicating its provenance.

---

## 5. Phase 1 — Infrastructure, scanner and channel extraction

### 5.0 Authoritative Phase 1 scope decisions

The following decisions supersede conflicting Phase 1 wording in §§3–5:

1. Extension infrastructure is an ID-bound `ServiceLoader` factory that
   constructs an implementation behind an interface, as for sources. The
   independent scanner-provider example and discovery checks are sufficient;
   the novel-artifact, generic scheduler/display/export and hypothetical-label
   exercise in §3.5 is not a Phase 1 deliverable.
2. No headless analysis mode or deterministic headless replay is required.
   Inspector must support replay using existing file-source providers. Existing
   headless tests and exploratory tools may remain.
3. Validate channels against a reported usable passband when available. If it
   is unknown, explicitly report that status; do not treat nominal RF bandwidth
   or Nyquist alone as a verified usable passband.
4. Report potentially unresolved multi-peak regions and expose explicit links
   between overlapping narrow and broad parent candidates without asserting
   a common transmitter.
5. Provide channel-specific sampled occupancy evidence and an explicit,
   configurable candidate-loss hold/timeout policy. Manual channels remain
   independent and do not follow unrelated candidates.
6. Candidate activity uses the existing sampled-window pattern and fraction.
   It is not a continuous-time duty cycle and does not claim burst boundaries.
7. The user starts the scanner before opening a channel. The Inspector UI manages
   one channel at a time; opening another replaces the current channel. Opening
   a channel through the Inspector UI (manual offset or a selected candidate row)
   suspends the wideband scanner — the scanner does not need to
   run while a user-activated channel is active; closing the last open channel
   resumes scanning if it was active before the suspension. A user-activated
   channel is never auto-dropped: it persists even when its signal
   disappears, until the user explicitly stops it. The engine-level
   candidate-loss hold/timeout remains available through the provider API for
   candidate-bound channels while scanning continues, but the Inspector UI
   opens channels with an indefinite hold.

### 5.1 Objectives and scope

Deliver a fully usable first increment: opt-in scanner and tracked candidate display, manual and multiple channel selection, channel IQ extraction/monitoring and ID-bound scanner factory service infrastructure. Opening a channel through the UI suspends the wideband scanner (resumed when the last open channel is deactivated); a UI-opened channel is retained even if no signal is present. This phase shall not claim modulation, symbol-rate, frame, FEC or protocol identification. Replay uses existing file-source providers in Inspector; no headless analysis mode is required. Include integration into the Inspector deployment with analysis off by default.

### 5.2 Scanner implementation

- Use the existing complex FFT/window utilities on contiguous effective-rate IQ windows. Compute a documented linear-power PSD (including window energy/FFT/sample-rate normalization where using power/Hz); use linear units for power averaging, and convert to dB only for reporting/detection comparisons. The existing display may use different averaging modes and uncalibrated relative bin powers: do not reinterpret them as absolute power or change them. Document relative dBFS/power normalization, equivalent noise bandwidth, frequency bin spacing versus resolution and edge validity. Do not report dBm without calibrated input conversion. Make scanner FFT size/overlap/dwell/update rate independent of display, constrained by resource policy.
- Estimate the local noise floor robustly (guarded neighbouring bins, median/quantile and robust smoothing or a CFAR-like method), avoiding inclusion of signal regions and known unusable bins. Account for broad signals/occupied neighbourhoods: flag unreliable noise reference rather than invent SNR. Apply threshold/hysteresis and persistence suitable for narrow and broader candidates; combine a fast temporal detector with a longer average where feasible. Support configurable minimum bandwidth, dwell/occupancy, threshold above local noise, maximum missed updates and candidate count. Avoid chopping short detectable bursts by unconditional long averaging. Track matched detection quality and observation duration.
- Group contiguous above-threshold regions, close small gaps only by documented criteria and detect/flag separated peaks or plausible related sideband groups. Keep narrow peaks and possible parent group separately linked instead of assuming they are one modulated signal. Allow nearby distinguishable candidates, and report overlap/unresolvable candidates. Estimate occupied bandwidth with explicit method (e.g. 99% of noise-subtracted signal power over a defined region, or threshold-based extent), plus frequency centroid, peak frequency and uncertainty/quality. Never treat a PSD peak as universally the carrier. Provide relative integrated SNR over a defined bandwidth when justified, distinct from peak-to-local-noise ratio. Report activity from sampled analysis windows, without claiming continuous-time duty cycle.
- Provide configurable masks/quality flags for centre DC artefact, Nyquist/filter roll-off regions, known interference lines/combs and overload/clipping conditions. Do not assume every centre signal or regular spacing is interference. A candidate at a mask remains inspectable manually (if valid acquired data) and can be marked suspect. DC removal/notches (when added) must be explicit, reversible analysis transformations; no alteration to original recording. Avoid fixed 31 kHz/5 Hz/mission-specific assumptions; provide general periodic interference analysis later. Distinguish no signal detected from data invalid.
- Implement tracking across observations (stable IDs, nearest compatible frequency/bandwidth/motion, missed updates, merge/split semantics), accounting for drift. Report `NEW`, `TRACKED`, `STALE`, `LOST` or equivalent separately from signal class. Bound candidate count and expiry with priority policy. Maintain a selected channel session even if candidate temporarily disappears, per configurable hold/timeout and without following an unrelated signal. A lost candidate does not become negative modulation evidence. Manual edit/selection is explicit and has well-defined reset/identity semantics. A user-activated channel is never auto-dropped, even if its signal disappears, and opening any channel through the Inspector UI suspends the wideband scanner until the last open channel is closed (see §5.0 decision 7). The engine-level candidate-loss hold remains configurable through the provider API.

### 5.3 Channel extraction

- Accept a channel centre/offset and requested usable bandwidth within effective RF span. Validate bounds against input Nyquist guard and reported usable passband; handle requests near edges with warnings/rejection, never alias silently. Distinguish displayed bandwidth from extraction bandwidth and preserve residual sidebands/modulation as needed. Do not truncate meaningful sidebands by basing the filter solely on a CW peak.
- Use a phase-continuous complex mixer/NCO with correct sign, carry phase/frequency state across sample blocks and bounded tuning/drift updates. Apply a stateful anti-alias FIR and integer/multistage or justified rational resampling, keeping transition bandwidth and output Nyquist margins. Use existing primitives where mathematically suitable. Document passband, stopband, delay and sample-rate selection. No sample skipping as decimation.
- Allow multiple independent channels from the same input; shared processing where beneficial but do not prematurely implement PFB unless profiling justifies it. Independent bandwidth/sample-rate choices; per-channel history stored in analysis-owned bounded buffers. Expose read-only channel stream/windows with correct rates, sample origin/time offsets, transient/validity metadata and gaps. Stop/reconfigure channel without affecting other users of input. Show extracted spectrum and signal power/occupancy; explicit channel recording/export with metadata. Selection without signal energy is supported and produces `WAITING_FOR_SIGNAL`/insufficient evidence.

### 5.4 Phase 1 quality gate — all mandatory

| ID | Test and acceptance condition |
|---|---|
| P1-G01 | All existing baseline reactor, Inspector, source, recorder, spectrum, settings, drop-sample, deployment and integration tests pass or preserve explicitly documented unrelated baseline exceptions. No new existing-function regression. Test both launch modes and current preferences; disabled mode and no providers installed operate normally. |
| P1-G02 | Provider discovery (SPI descriptors, duplicate/incompatible provider handling, exception and cancellation), modular/classpath and independent factory-service integration tests pass. No dependency cycle and no forced provider dependency in source, core decoder runtime or baseline CLI. |
| P1-G03 | Deterministic fixtures: single/multi CW, modulated narrowband/broadband, DC, noise-only, close/overlapping signals, drift, burst and edge candidates. On a committed *reference easy-case suite* (well-separated in-band signals above local noise, agreed SNR/dwell and known bandwidth), detect all expected candidates, no unexpected tracks above configured persistence threshold; centre error <= max(2 bins, documented estimator uncertainty) for stationary single carriers and comparable bounded error for symmetric modulated signals. Quantify bandwidth accuracy at the defined method versus reference (target <= max(2 bins, 10% reference bandwidth) on qualified bandlimited cases). Document ambiguous overlaps and measured false alarm/recall at additional SNRs; no blanket promise in weak cases. Establish fixtures and thresholds before tuning. |
| P1-G04 | Independent DDC/filter tests with positive/negative offsets, complex tones, near-band edges, varying block sizes, filter state and continuous NCO: extracted frequency/sign, sample counts, group delay and passband/stopband match mathematical reference/declared design tolerances (e.g. initial passband ripple <=0.5 dB, stopband rejection >=60 dB when chosen filter specification supports this). One large block vs arbitrarily partitioned input yields equivalent outputs within documented numerical tolerance. Aliased out-of-channel tones rejected by specified stopband. |
| P1-G05 | Multi-channel selection, independent cancellation, candidate loss/reappearance, source EOF/error, connect/disconnect, retune, source settings and analysis overload tests: no cross-session contamination, stale publication, unbounded queue or leaked lease. Inject discontinuities and verify reset/mapped ordering. Legacy and leased sources both work. |
| P1-G06 | Golden recorder comparison analysis OFF/ON using identical deterministic replay/loopback input: bytes and sample counts match under supported non-overloaded recorder workloads; legacy file names/preferences and exact format unchanged. Inject slow analysis and verify acquisition/recording remain unaffected, analysis drops are explicitly reported, source pool exhaustion is not induced. |
| P1-G07 | Desktop checks for selection, overlay, correct frequency coordinates, sorting, controls/visibility, independent recording, settings migration, responsive updates and cleanup; exercise maximum existing FFT and independent dB/linear averaging modes. Existing UI tests retained; include new headless view-model checks. |
| P1-G08 | Real-signal qualification: user-provided wideband capture(s) with known channels and artefacts; compare discovered frequencies, occupancy and channel IQ with reference/spectrum or independent extraction; record false positives/misses. Live paced test and resource baseline per §2.4; live hardware gate may be deferred only per §0.2. |

**Deliverables:** documented scanner factory SPI; scanner/DSP provider and tests; Inspector UI, configuration, file replay and packaging; per-phase report with baseline comparisons and capture qualification. Do not begin Phase 2 until gate passed/authorized deferrals recorded.

---

## 6. Phase 2 — RF characterisation, symbol-rate estimation and modulation classification

### 6.1 Objectives and operating model

Build independent, interchangeable RF feature/estimation plug-ins in the reusable provider module. Reuse Phase 1 channel IQ and observation metadata. Results update incrementally as contiguous observation windows become long enough; expensive features run less often. Output multiple plausible waveform/modulation/rate hypotheses, uncertainty and evidence, not an asserted decoder. Retain the ability to analyse a selected manual channel. Each plug-in can operate headlessly and has applicability criteria and independent numerical tests. Keep carrier offset, carrier/subcarrier frequency, symbol/chip/bit rate and FEC information clearly distinguished.

### 6.2 Required analyser families

| Analyser family | Required observations and methods |
|---|---|
| RF statistics and data quality | IQ power, envelope distribution/variation, clipping indicators, DC and IQ imbalance indicators, in-band noise/SNR estimates and validity, frequency stability/drift; do not imply calibrated amplitude or source hardware measurements. Compare across windows, flag transients and interference. |
| Temporal/burst activity | Sliding energy with adaptive threshold, hysteresis, onset/end and uncertainty from windows, occupancy/duration/inter-burst periodicity, event histograms; detect pulses/fades and continuous carriers without mistaking sparse bursts for noise. |
| Residual carrier/sideband/subcarrier | Detect narrow carrier component vs suppressed carrier; inspect symmetric sideband offsets and width/shape; estimate offset, spacing and carrier-to-sideband power; preserve the possibility of unrelated carriers and spurious lines. For residual-carrier PM, offer modulation-index estimate only with a justified signal model (e.g. applicable sinusoidal phase modulation sideband ratios or phase deviation under a suitable model) and uncertainty; do not apply a generic Bessel-ratio formula to an arbitrary modulated waveform. |
| Instantaneous phase/frequency/amplitude | Phase differences from successive complex samples, amplitude/envelope statistics, frequency-deviation distributions, spectral peaks of appropriate derived features. Compute only on valid, sufficiently energetic samples, handle wrapping, and distinguish CFO/drift from modulation. Detect candidate FSK/CPFSK/MSK/GMSK/PM/FM behaviour and multi-level amplitude behaviour. |
| Rate estimation | Implement at least two complementary estimator families: useful nonlinear/delay-product or squared-envelope/phase-difference spectral analysis and autocorrelation/cyclic correlation. Add bounded second-order cyclostationary/SCF analysis (e.g. targeted cyclic frequencies or FFT-accumulation method, with explicit window/hop/conjugation) refining promising rate candidates, not an unbounded full 2-D search. Document appropriate signals where a feature may disappear. |
| Modulation feature extraction | Higher-order moments/cumulants (normalized with stated corrections), amplitude statistics, spectral rolloff/shape, N-th-power complex spectral lines for applicable PSK families, frequency distributions and temporal characteristics. Avoid claiming cluster count before timing/carrier recovery. Candidate samples and approximate cluster/time consistency can refine hypotheses when available. |
| Modulation hypothesis combiner | Provider-driven evidence aggregation testing CW, BPSK/QPSK/OQPSK/8PSK, ASK/OOK, QAM, 2/4-FSK and CPFSK/MSK/GMSK, FM/AM/PM and residual-carrier PCM/PSK/PM families; return coarse families when order or exact pulse shaping is not justified. A residual carrier plus symmetry alone is not proof of PCM/PSK/PM. Provide generic unknown/multi-carrier/overlap outcomes. Initial class coverage depends on qualified fixtures and documented applicability. |

For satellite signals specifically prioritize residual-carrier PCM/PSK/PM (including BPSK on a subcarrier), direct BPSK/QPSK/OQPSK and FSK/GMSK families. Avoid applying one signal model to every satellite. Recognise continuous unmodulated CW as an RF observation, not an arbitrary bitstream. Broad classifications (e.g. PSK candidate vs likely QPSK) should improve after Phase 3 demodulation rather than fabricate detail in Phase 2.

### 6.3 Estimator and ranking details

- Rate estimators work on bounded windows and return candidate rates, spectral/correlation peak widths, relative strengths, effective observation resolution and applicable lag/cyclic-frequency metadata. Use interpolation only when justified; do not promise estimates finer than measured resolution/uncertainty. Reject impossible candidates violating effective rate/channel bandwidth or show alias ambiguity. Configure search bounds in Hz/symbols/s and ensure adequate samples per symbol for each algorithm.
- Candidate fundamentals, harmonics and subharmonics (Manchester chip rate vs information bits, even/odd transitions, subcarrier vs symbol rate, multipliers of M-th power CFO) must remain distinguishable; show alternative rate interpretations (e.g. 2R and R) until later validation. A symmetric sideband spacing is not the symbol rate. N-th-power spectral carrier estimates are ambiguous modulo sampling rate/order; do not unwrap without prior evidence. Do not equate occupied bandwidth with exact symbol rate unless pulse shape/rolloff is justified.
- High/low SNR, burst length, filtering, unknown pulse shaping, residual carrier, frequency offset/drift, severe IQ imbalance/quantisation and interference change statistics. Use per-method applicability and minimum observation length. Combine complementary evidence with clear independence assumptions; do not sum raw metrics or force a modulation class. Stable repeated observations increase support only when warranted; retain conflicting candidates. Do not down-rank merely because a provider is missing. Classifier scores shall be heuristic ranks with quality descriptors, not calibrated posterior percentages.
- Estimate feature repeatability using separate windows; for noisy or short observations, produce unknown/inconclusive or alternative candidates instead of overprecise values. Avoid future leakage: delayed windows/results must not be attributed to an earlier live decision time. Expose spectra/correlation plots and peak annotations for significant evidence; no plots with invented data or false real-time precision.

### 6.4 Phase 2 quality gate

| ID | Test and acceptance condition |
|---|---|
| P2-G01 | All Phase 1 and existing baseline tests continue passing. Analysis modules runnable headlessly; add independent external feature provider in test without modifying engine code. |
| P2-G02 | Deterministic generated RF fixtures with known amplitudes/rate/offset/bandwidth, bursts, residual/suppressed carriers, asymmetric and symmetric sidebands; verify feature values within stated error/resolution, burst timing within defined detection-window tolerance, proper DC/overload/interference flags. Modulation index estimate checked only on model-matched fixtures (target error <=0.1 rad or 10% where applicable); mismatch produces unavailable/uncertain result. |
| P2-G03 | Symbol-rate estimation on pre-defined cases with sufficient oversampling, observation length, raised-cosine or valid alternate shaping and clean/qualified SNR: true fundamental appears in top 3 candidates within max(1% rate, stated estimator resolution) on every qualified reference case; alternative harmonics explicitly labelled. Verify multiple block partitions and complete/partial windows. Test insufficient observation, near-Nyquist, severe noise, rate ambiguity and carrier drift. Do not silently force a rate from an unrelated spectral line. |
| P2-G04 | Pre-register a deterministic synthetic class/SNR matrix. At high SNR on well-separated, supported, non-ambiguous reference cases, the correct modulation family must be in the top 3 and the top-ranked result on at least 90% of these cases; report confusion matrix, family/order distinctions and abstentions. Inherently ambiguous cases may return coarse families or ranked alternatives, not false certainty. Test noise-only, pure CW, unrelated tones, radar-like swept pulses, impulsive interference and unsupported waveforms; none may be called validated modulation/protocol. Report performance across weaker SNRs, including failure boundaries, rather than redefining easy cases after running. |
| P2-G05 | Replay user captures with independently established parameters (including PM/subcarrier and direct modulation, if available), compare frequency, subcarrier, known rates, burst behaviour and ranked hypotheses to reference with units/errors. Hide ground-truth configuration from blind engine; any assisted runs labelled separately. Document findings and misses. |
| P2-G06 | Concurrent sessions with different rates and signal types, gap/retune, slow/failed feature provider, CPU/memory budgets and responsive UI; no impact on acquisition/recording in reference workload. Validate evidence provenance, stale results and unsupported/inconclusive outcomes. |

**Deliverables:** RF plug-in set, mathematical/method notes and parameter reference, deterministic generators/fixtures, UI RF evidence views, reproducible classification evaluation and per-phase report. No claim that a rate or modulation rank alone proves correct bits.

---

## 7. Phase 3 — Bounded automatic demodulation trials

### 7.1 Objectives

Transform plausible RF/rate hypotheses into candidate recovered symbol and bit streams. Select/instantiate demodulation providers by their declared applicability, not mission names. Test several alternatives concurrently or sequentially under budget. Use existing recovery algorithms and known-good DSP where possible; verify streaming, soft output and sign/unit conventions independently. Retain all useful evidence even if further decoding is not yet possible. Provide UI plots for the actual extracted and recovered stages. Allow a user to manually specify or pin family, centre/CFO, subcarrier, symbol rate, rolloff/deviation, mapping, inversion and loop parameters for an assisted trial, clearly tagged as user-supplied.

### 7.2 Required initial demodulation providers and functions

| Provider/family | Initial capabilities |
|---|---|
| Direct PSK | BPSK, QPSK and OQPSK with suitable carrier/timing recovery and mapping; 8PSK where a reusable correct implementation is available (implement or explicitly scope unsupported, never mislabel). Try residual CFO and phase ambiguities; support PSK power/Costas/coarse estimators as appropriate. OQPSK I/Q offset handling must be explicit, not relabelled QPSK. |
| Residual-carrier telemetry | Coherent carrier recovery/tracking, PM phase recovery, subcarrier detection/translation/filtering/synchronisation and BPSK/line-coded digital recovery; preserve carrier plus both sidebands where needed. Expose modulation index and recovered subcarrier evidence; support phase/frequency correction using recorded provenance. Consider alternate carrier recovery for weak carriers only with validation, not hardcoded true carrier frequency. |
| FSK / CPM | Binary and 4-level FSK where separation and shaping are appropriate; discriminator or matched-filter/correlation approaches; MSK/GMSK candidate demodulation with verified continuous-phase assumptions and configurable pulse/deviation parameters. Distinguish reliable noncoherent recovery from optimal coherent demodulation. If waveform is unsupported by a given provider, emit explicit unsupported rather than decoding with an incompatible scheme. |
| ASK/OOK | Envelope-based symbol recovery, gain/threshold adaptation with clear limitations under fading/AGC, and timing/slicing. |
| QAM | Extensible QAM order/symbol mapping, minimum qualified 16-QAM reference profile with amplitude/phase normalization and timing/carrier recovery where feasible; avoid claims about arbitrary order, channel equalization or differential mapping. |
| FM/AM/analogue PM/CW | RF characterisation or optional discriminator/envelope waveform preview under the common API; do not generate meaningless digital bits for an unobserved data modulation. |

Mandatory first qualified coverage: direct BPSK, QPSK, OQPSK, residual-carrier PCM/PSK/PM with BPSK subcarrier, binary FSK/GFSK/MSK/GMSK as applicable to supplied fixtures, OOK and 16-QAM on synthetic reference cases. Additional order profiles (e.g. 8PSK, 4-FSK, higher QAM orders) may remain candidates with explicit unsupported demodulation if implementation cannot qualify, but document scope/decision and do not claim tested support. Prioritize robust satellite telemetry, not arbitrary receiver equalization. Keep all providers independent so further demodulators attach without changing Inspector or core. Exact choices of reusable third-party components require checking the current code/API and license, not hypothetical imports.

### 7.3 Trial construction and processing

- Generate bounded candidate configurations from reliable RF evidence: channel centre, CFO/Doppler drift estimates, symbol-rate alternatives, bandwidth/pulse-shape/rolloff, modulation order, subcarrier/deviation. Do not equate exact rate guessed from BW with a confirmed rate. Use explicit reasonable defaults/search intervals with applicability and units; avoid sweeping the Cartesian product. Stage coarse/prior-driven attempts then refine high-quality ones. Observe an adequate acquisition/dwell length before declaring a trial rejected; a burst may end before timing lock. New plausible evidence can retry a budgeted subset of candidates. Document retry/backoff/pruning and allow user-directed trials.
- Implement the relevant channel transform, AGC/normalization, DC/correction only where applicable, matched filtering and stateful fractional symbol timing interpolation. Choose timing recovery algorithms appropriate to waveform and samples/symbol (e.g. Gardner or Mueller & Müller where their assumptions hold), documented carrier/phase loop parameters and coarse/fine acquisition strategies. Maintain state across input blocks; never reset at each block. Handle acquisition transients, deterministic resets and invalid samples. Do not interpret oscillator drift or phase jumps as payload events without supporting evidence. Respect analysis epochs and known gaps.
- Estimate and expose independent carrier and symbol timing lock/quality, lock duration, residual frequency, timing error/drift, constellation/eye or frequency distribution, SNR/EVM-like metrics when valid and normalized, and reasons for loss of lock. Validate lock criteria against known reference signals and noise; loop settling is not proof of correct data. EVM relative to a hypothetical constellation only compares that hypothesis, not proof of a protocol. Mark tentative vs valid output range.
- Expose carrier-corrected IQ, timing-recovered complex symbols (or appropriate real/discriminator metrics) and soft-bit candidate metrics. Define LLR sign convention explicitly (e.g. `log(P(bit=0)/P(bit=1))`, positive supports zero), distinguish real calibrated LLR from uncalibrated signed decision metric, clipping/saturation, mapping/table and reliability. Preserve soft information to coding trials; never unnecessarily hard-slice first. Document per-symbol mapping and bit ordering. Mapping rotation, I/Q permutation/conjugation, bit polarity/inversion, differential state and input chip/bit ordering remain explicit alternatives to test; avoid multiplying all ambiguity branches without evidence/budget. For differential/Manchester decoding, track initial dependency and validity after gaps. Manchester/NRZ conventions may be explored by Phase 4 line-code providers; preserve raw physical symbol decisions.
- Preserve data rate distinction: sample rate, channel symbol/chip rate, bits per modulation symbol, line-coded rate, FEC-decoded bit rate, payload throughput. Map each symbol/bit artifact back to source sample ranges including fractional timing, filter delay and decoding delay, and declare uncertainty; no wall-clock timestamp guesses. When replaying overlapping windows, use unique valid sample/bit intervals to avoid duplicated symbol evidence. A streaming provider consuming a dropped window must reset, not silently bridge it. Buffering and exports must be bounded and separate from raw source recorder.
- Provide monitoring plots (constellation, timing/loop quality, symbol distributions, channel spectrum, phase/frequency traces) at an appropriate UI cadence with exact stage/units. Plot downsampling shall not affect actual demodulator input. Offer selected soft and hard bitstream export, including bit count and convention. Session state should show waiting for signal/data, acquiring, carrier/symbol lock, rejected/insufficient, but no frame lock in this phase just from a demodulator.

### 7.4 Phase 3 quality gate

| ID | Test and acceptance condition |
|---|---|
| P3-G01 | All prior phase tests and baseline verification pass; no changes to mission decoder outputs, API semantics, existing recordings or acquisition, even when reusing shared DSP. Any touched shared primitive must pass old and new regression tests. |
| P3-G02 | Deterministic independent transmit generators/reference vectors for mandatory waveform profiles, with random bits, known rate/CFO/initial phase/timing, pulse shape and suitable oversampling. At noiseless or pre-declared high-SNR qualified conditions, after documented acquisition/transient and permitted finite ambiguity resolution, require zero bit errors over >=10,000 scored bits per reference profile/window set; demonstrate emitted soft-metric sign/mapping and sample ordering. For noisy fixtures report BER versus known truth, convergence, valid-bit coverage, failed lock attempts and latency; compare against an independent or established decoder at comparable settings/tolerance rather than assert a theoretical optimum. Acceptance thresholds for each noisy reference case fixed in its manifest before tuning. No cherry-picking only successfully recovered data without reporting missing runs/bits. |
| P3-G03 | Vary fractional sample/symbol timing, CFO sign/phase, Doppler, block partition, gain, rolloff/deviation, SNR, burst duration, spectrum inversion and mapping ambiguities; verify correct recovery on documented supported ranges, graceful partial/inconclusive results outside them, and no fabricated confident lock for noise/interferer. Test residual-carrier/subcarrier chain with actual modulated sidebands, not only direct BPSK. |
| P3-G04 | Stream integrity: one-window vs incremental partition tests, retune/gap reset, multiple candidates/hypotheses, cancellation of every provider stage, bounded soft-bit queues and no cross-epoch output. Verify time/sample mapping against known symbol starts and documented delay. No duplicate data due to overlapping analysis windows. |
| P3-G05 | Replay supplied recordings using blind mode and separately assisted settings where useful. Compare recovered bits/soft decisions with independently validated decoder taps or aligned ground-truth bits where obtainable; report alignment/polarity transformations explicitly, bit count/BER/coverage and misses. If only accepted frames available, defer bit-level comparison to P5 and clearly state this limitation; do not count unknown truth as zero errors. |
| P3-G06 | UI plots/controls/exports correspond to actual data and valid lengths; resource and concurrency tests run with competing hypotheses and deliberate overload. Recorder/acquisition unchanged and analysis tasks throttled/dropped safely. Verify correct budget/lock/quality states with a failing demodulation provider. |

**Deliverables:** documented demodulation plug-ins, reusable symbol/bit artifact contracts, monitoring metrics/plots, deterministic reference evaluation, real-signal comparison, examples of manual and automatic trials. Do not claim decoded protocol or FEC from timing lock/constellation.

---

## 8. Phase 4 — Bitstream investigation, marker discovery and candidate frames

### 8.1 Objectives

Investigate bitstreams without assuming a protocol. Discover repeated patterns, candidate symbol/bit transformations, framing periodicity and structural properties. Include known-marker profiles through a provider registry but do not hardcode a marker in core or mistake an occurrence for a valid protocol. Accept physical hard decisions and soft outputs, as well as future post-FEC bitstream artifacts (Phase 5 feeds back into the same plug-ins); output marker/frame candidate evidence, not necessarily valid frames. Work on continuous and burst observations, preserving gaps and per-stage rates.

### 8.2 Required plug-ins and method details

**Line transformation providers.** Implement independently testable identity/NRZ-L (polarity), NRZ-M/differential variants (explicit convention and previous state), Manchester/biphase variants (chip pair phase, polarity and valid-transition tests), bit inversion and relevant bit/symbol ordering hypotheses. Preserve variants and origins, report line-code violation rates and recovered valid-bit ranges. A high proportion of valid Manchester transitions at one alignment supports but does not prove Manchester; compare both phases and random/noise controls. When low quality, keep soft metrics or erasure information where mathematically valid. No implicit double application of differential decoding, inversion or line coding. Input/output units/rates and transformations explicit.

**Known-pattern search.** Provider-supplied marker catalogue keyed by stable protocol/profile IDs, expected marker lengths, bit order/stage and optional expected frame lengths (e.g. conventional CCSDS TM ASM `0x1ACFFC1D`, alternatives from verified standards, applicable HDLC flag and other documented profiles). Search contiguous range at all permitted bit offsets using efficient exact and bounded Hamming-distance or normalized soft correlation. Treat thresholds as tunable and context dependent. Test polarity/phase mappings only as explicit hypotheses. Rate-limit hit output, merge overlapping/duplicate hits from repeated windows, account for gap/transients and preserve sample/bit offsets, marker orientation and quality. Keep catalogue data/version/provenance; a common or short flag is weak evidence alone. Defer conventional CCSDS coding-dependent marker placement to P5 profiles.

**Unknown-pattern discovery.** Implement bounded repeated-substring discovery and approximate recurrence checks. A starting algorithm might count rolling hashes/bit-packed k-mers for selected lengths (e.g. 8, 16, 24, 32, 48, 64 bits), recover exact words to resolve collisions, keep top bounded candidates, then test approximate recurrence using independent windows. Alternatively autocorrelation/lag analysis first generates candidate spacings; use aligned soft/hard samples to infer conserved bit positions and consensus marker. Restrict lag/length ranges and operation count/memory; do not run naive unbounded O(N^2) search over the entire history, retain every substring or recursively try all sync words. Account for repeated payload/idle sequences, repetitive runs, bias, scrambler artifacts and periodic interference. Random data contains recurring short patterns by chance.

**Frame periodicity and alignment.** Compute interval histograms and robust differences/autocorrelation of marker offsets and whole-stream recurrence. Estimate candidate lengths in bits with uncertainty, harmonics/multiples and skipped-frame tolerance. Reject implausible lengths/overlaps and track multiple hypotheses; do not group observations across bit gaps. Track candidate boundaries and spacing in a held-out contiguous interval; user-provided lengths optional priors. For variable/burst framing report burst-relative patterns, plausible start/end flags and distribution of candidate lengths rather than forcing fixed lengths. Extract candidate frames with precisely defined inclusion/exclusion of marker, bit packing/order, length units and validity masks. Incomplete/ambiguous frames remain partial candidates. Preserve bit-level results if not byte aligned; do not silently pad or truncate. Candidate frame metrics: occurrence count, matched bits, spacing consistency, distinct frames, corrupt/missed intervals, duration and uncertainty.

**Bitstream structure and statistics.** Calculate one/zero balance, run length distribution, transitions, entropy estimates across windows and bytes (where byte alignment justified), bit/byte-position distributions/entropy across candidate frames, constant/variable fields and candidate counters. Scan a bounded set of offsets/widths, account for wraparound, alignment and gaps; report correlations and interpretations as hypotheses. Do not infer encryption, compression, randomisation or a specific spacecraft ID solely from apparent random/constant data. Export aligned view/heatmap or tabular candidate structures; never invent protocol field names.

### 8.3 Statistical discipline and validation levels

For pattern length L and up to e hard-bit errors, under an independent unbiased-bit null model, probability of a match at one offset is `2^-L * sum_{k=0..e} binom(L,k)`. Account for number of tested offsets, words, polarities, alignments, lengths and hypotheses (multiple comparisons; expected accidental hits is approximately number of tests times this probability under that simple model). This is only a sanity check: biased/correlated bits, coding and overlapping windows violate simple independence. Compare against empirical nulls (e.g. noise, shuffled/appropriate surrogate or biased test streams) where justified. Distinguish a chance hit from recurrent, aligned evidence. Use discovery windows for candidate generation and separate non-overlapping held-out windows/frames for confirmation. Document minimum counts, tolerated errors and stability thresholds; configurable defaults should be conservative rather than universal. No percentage probability of correct protocol based on the null formula alone.

Initial policy for a candidate frame lock/support state: at least three consistent marker-boundary intervals in contiguous observations, with a matching spacing hypothesis supported on independent subsequent data and sufficient agreement/false-alarm evidence, unless a known protocol validator later provides stronger checks. A single isolated valid-looking header is insufficient for automatic strong framing identification; very short captures may remain candidates. Explicitly document any alternate criteria justified by variable-length protocols/burst preambles. Phase 4 reports pattern/framing support or tentative extraction, not validated FEC/protocol frames. Keep confidence separate from evidence execution status.

### 8.4 Phase 4 quality gate

| ID | Test and acceptance condition |
|---|---|
| P4-G01 | All preceding and existing baseline tests pass. Independent bitstream plug-ins run directly on generated bits and live demodulated artifacts; new marker catalogue provider requires no core code change. |
| P4-G02 | Bit transformations match independently defined golden vectors at all allowed initial alignments/polarities, differential initial states, Manchester phases, including block boundaries, line-code violations, bursts and gaps; origin/rates/bit counts and soft erasures correct. |
| P4-G03 | Known and unknown framing: use deterministic streams with fixed known ASM and deliberately unfamiliar markers, mixed payloads, varying starting bit/byte offsets, false incidental marker hits, optional bounded marker corruption, missing frames, inverted bits and non-byte-aligned lengths. On predeclared clean fixtures with long enough observations, expected marker/phase and exact frame length top-supported on held-out data, extracted frame bits/offsets equal golden data; document equivalent marker rotations/ambiguities. For variable-length frames, no false assertion of fixed spacing. |
| P4-G04 | Negative controls: independent unbiased random, biased/correlated and repetitive idle payload, short windows, pure noise demod output, marker-like substrings embedded in payload, gaps and unrelated repeated patterns. No incorrect strong/validated protocol or frame lock on bounded predeclared noise/false-pattern suite; report candidate false positives, false alarm threshold assumptions and search extent. When a repeated non-framing pattern is real, report the pattern but do not claim a unique true frame boundary. |
| P4-G05 | Candidate search/time complexity bounded under maximum configured history/lag/pattern limits; adversarial all-zero/all-one data and high-hit short markers cannot flood memory/UI or starve other sessions. Repeated overlapping windows deduplicated; no marker matches spanning a discontinuity. |
| P4-G06 | Replay user recordings with independently known framing where observable before FEC; compare marker position and interval, extracted bytes/bit offsets and observed repeats. For signals requiring FEC before markers can be seen, correctly report that limitation rather than force sync. Record actual detection/extraction coverage including missed frames. |
| P4-G07 | UI displays actual marker occurrences, interval plots, candidate frame boundaries and structural evidence with stage, validity and provenance; export raw/candidate frames separately with documented padding and partial status. Retain all acquisition/recording and resource gates. |

**Deliverables:** line-code, bitstream and pattern analysers, protocol marker catalogue extension SPI, frame candidate model, bitstream visualisations/reports, numerical and real-signal validation. No arbitrary FEC discovery yet.

---

## 9. Phase 5 — Hypothesis-driven standard coding and protocol identification

### 9.1 Objectives and scope

Add a library of explicit, independently pluggable coding and protocol profiles to the framework. This is **bounded known-family identification and trial decoding**, not reconstruction of arbitrary codes. Use Phase 2 RF evidence, Phase 3 soft metrics and Phase 4 framing/line-code results to select plausible trials. A successful transform generates a new typed artifact; any compatible marker/structure/FEC/validator plug-in can operate on it. Competing hypotheses can use different legal operation order, mappings, alignments and parameters. Limit search breadth, depth, time, observation length, code profiles, alignment/interleaving candidates and repeated attempts. Expose unsuccessful trials and evidence so the user can see what has been tested. Reuse trusted Java implementations, checking interoperability/basis/conventions on independent fixtures. A codec's return status alone is not final protocol validation.

### 9.2 Initial profile registry and required functions

Implement profiles as explicit declarative descriptors and reusable transformation/validator providers. A profile identifies referenced standard/version, stage order/prerequisites, exact algorithms and supported parameter sets, permitted bit/mapping ambiguities and independent checks. It is not a guessed mission name, not a string of arbitrary executable commands and not a hardwired core workflow. Allow partial profiles (e.g. convolutional Viterbi + marker discovery without RS) independently, and user-specified/prior parameters. Profile availability and qualification displayed per tested variant. Use authoritative standards and existing validated decoder documentation available locally; during implementation verify standard editions and actual generator sequences, polynomial/basis conventions. Do not copy entire external standards into code/docs; provide necessary mathematical parameters and source references.

| Profile/operation | Required behaviour and evidence |
|---|---|
| Uncoded/line-coded path | Known and unknown framing on raw/differential/Manchester transforms, no forced FEC. Support identity and explicit whitening alternatives. |
| CCSDS convolutional code | K=7, rate 1/2 standard-compatible soft-decision Viterbi, verified generator order, inversion conventions, node alignment and valid acquisition/traceback; common standard puncturing patterns supported as explicit qualified profiles, not exhaustive unknown generator search. Reuse known-good codec if available. |
| CCSDS Reed-Solomon | Standard RS(255,223), CCSDS field/generator/first-root/primitive conventions and symbol basis (not interchangeable with arbitrary RS(255,223)); explicitly represent supported interleaving depths (initial set I=1,2,3,4,5 and 8 only where applicable/supported and documented), supported shortening/virtual-fill options, block boundaries and correct deinterleaving. Qualify depths used in user recordings. I=4/5 shall not be assumed mission defaults. |
| Randomisation | Supported CCSDS TM randomiser profile(s) with exact sequence/seed/bit order/reset boundary per standard/profile, including enabled/disabled alternatives; expose transform order and independently generated known vectors. Add other documented randomisers as separate providers, not heuristic arbitrary scrambler discovery. Entropy is not evidence that a specific randomiser was used. |
| Synchronisation | CCSDS ASM profile, relevant coding-dependent marker search and stage ordering, candidate polarity/bit order and valid cadence. Handle marker recognition before/after transforms as profile requires; do not strip/insert marker twice. Distinguish channel sync/CADU/codeblock/transfer-frame sizes and bits/bytes. |
| CRC/FECF | Named common CRC profiles (e.g. CRC-16/CCITT-FALSE and standard-equivalent CCSDS FECF when applicable, CRC-16/X-25 for HDLC/AX.25, selected standard CRC-32 variants), with exact polynomial, init, refin/refout, xorout, residue/check, byte/bit order and coverage rules. Distinguish CRC absent/unknown from failed/valid. No brute-force unlimited CRC search or single-match validation. |
| TM / AOS / USLP recognizers | Use independent validated CCSDS parser utilities where appropriate or minimal standards-based header validators; parse only within available length and applicable profile. Validate structural constraints, consistent version, header/length fields, plausible SCID/VCID, counters and optional checks with known presence/coverage. Do not guess missing managed parameters or infer mission identity from SCID alone. |
| HDLC / AX.25 | Independent profile/provider for common flag orientation/NRZI or configured line decode, bit unstuffing rules, frame structure and FCS checks; valid versus abort/error/padding semantics. No AX.25 identification from `0x7E` alone. |
| BCH and additional known schemes | Provide a bounded registry of explicit BCH/other profiles with exact code parameters, parity/bit-order/shortening conventions and tested checks/correction. Initial satellite-oriented BCH profile(s) chosen from documented user fixtures or authoritative reference vectors; if unavailable, implement/qualify a documented known BCH reference profile and leave DCP-specific interpretation explicitly unqualified until reference data. Do not call generic BCH syndrome success DCP validation. Other new protocols/LDPC/turbo/custom codes can be added later with the SPI; general blind code reconstruction is out of scope. |

Prioritize the verified CCSDS telemetry chains actually represented by the user's recordings (e.g. direct or residual carrier PSK, conventional Viterbi, randomisation and RS). Implement each initial declared profile on golden fixtures, with a precise coverage table. Where alternative (punctured, shortened, optional check field or specific protocol version) is not supported or not qualified, report that explicitly; do not silently assign a broader supported family. The standard's permitted operations and managed parameters, not generic guesses, define profile contents. Some established coding parameters are not signalled in the radio stream; a result may remain nonunique without mission-level metadata.

### 9.3 Example derivation paths (conceptual; implement profile-specific actual order)

```mermaid
flowchart TD
  S[Candidate soft symbols / bitstream] --> U[Uncoded or line-code hypotheses]
  S --> V[Convolutional hypotheses and node/phase choices]
  U --> M[Marker and periodicity analysis]
  V --> M
  M --> C[Candidate aligned CADU / codeblock]
  C --> R[Profile-specific de-randomisation and RS/deinterleaving in specified order]
  R --> H[Transfer-frame or higher structure validation]
  C --> N[Alternative unprotected / CRC-only path]
  N --> H
  H --> E[Evidence comparison and validated frame results]
  R --> B[Re-run bitstream analysts on decoded artifacts]
```

This diagram deliberately does not define a universal RS/randomiser ordering. For each profile use its exact **transmit order reversed correctly on receive**, including marker insertion, shortening, interleaving, randomisation, FEC and mapping. Example conventional CCSDS concatenated receive chain shall be derived and verified against the relevant specification and reference: recover channel soft bits; undo mapping/node ambiguity; Viterbi where applicable; acquire the appropriate ASM in the relevant stage; align the following codeblock; undo profile-defined transmitted randomisation where appropriate; deinterleave and RS decode using the correct field/basis/conventions; extract a transfer frame and validate it. Do not assume one chain applies to every CCSDS coding option. Other profiles may align codeblocks differently or find sync before channel decoding. If a candidate decoder output reveals new patterns, feed that output to the P4 analyser instead of duplicating framing logic in every codec provider. Canonicalize equivalent paths to avoid repetitive double transforms.

### 9.4 Coding trial details and strength of evidence

**Viterbi/convolutional.** Use soft inputs where available, clear soft scaling/sign, branch metrics and erasure/puncturing treatment. Evaluate a bounded set of supported generator-output mappings, polarity/inversion, node phase, puncture phase and traceback/termination assumptions. Record normalized path or re-encoding/residual metrics against a suitable uncoded/wrong-code baseline, with valid input/output lengths/rates and transients discarded. A Viterbi decoder will produce output even from arbitrary inputs: path completion and a low metric in isolation are not proof. Look for meaningful new marker recurrence, expected geometry, stable subsequent FEC/CRC/header checks and consistency on held-out data. Preserve raw and decoded artifacts separately. Re-encoding checks must be computed with true independent observed soft/channel bits, not comparing a decoder output to itself.

**RS/BCH/block code.** Apply only to aligned candidate codeblocks of the correct length and profile; use specific field/generator, interleave/deinterleave and shortening/virtual-fill handling plus transmitted randomisation order. Record pre-correction nonzero syndromes, no-error blocks, number of corrected symbols/errors or erasures, failed/uncorrectable blocks, post-correction syndrome validation and input/output element sizes, excluding invalid/partial block windows from successful qualification denominators only with explicit accounting. Do not treat arbitrary decoder return values, padding or all-zero syndromes after an invalid transformation as proof. Verify correction counts where observable, codeword validity, plausible output and repeatability. Beyond correction capability some patterns miscorrect or produce another valid codeword; independent CRC/header/sequence evidence is important. Do not promise universal detection of every over-capacity error pattern. Keep original bytes and correction data/provenance; do not silently replace evidence with corrected output. CRC field coverage/presence must be profile-correct, not guessed from a lucky residue.

**Randomisation.** Standard profile sequence, reset at the specified boundary, phase/order, application stage and explicit byte/bit direction. Verify against independent published/test vectors and known capture bytes; support enabled/disabled alternatives. Never claim a scrambler is identified solely because output entropy changed or a pattern became visually interesting. A meaningful CRC/RS/header outcome on independent frames is stronger evidence.

**Protocol validation.** Distinguish syntactic parse, supported framing, codeblock validation, FEC correction success, optional CRC/FECF verification and protocol identification. For fixed or variable layouts respect the supported frame type and managed parameters, required lengths and reserved/valid fields, and version-specific TM/AOS/USLP semantics. Never treat a parser accepting byte arrays as an independent checksum. SCID and VCID consistency, plausible sequences/counter increments including wrap/known gaps, frame geometry and independent CRCs can support a hypothesis; counters are not required to be monotonic across unrelated VCs. Do not require a CRC where a profile genuinely has none. Do not falsely label a candidate protocol validated when an essential parameter/field presence remains unknown.

**Competing configurations.** Do not perform all combinations of every interleave depth, marker length, bit offset, code rate and randomisation variant on every FFT tick. Use marker spacing, decoded length/rates, supported profile constraints, observed codeword geometry, quality and evidence to eliminate impossible combinations early. Test a bounded shortlist and let the user enable broader search or provide specific priors. Keep records of methods attempted, unsupported, rejected, throttled and not attempted. Explore polarity, bit-order and I/Q ambiguity exactly once per unique upstream path. Schedule FEC tests on complete independent candidate blocks only; if insufficient data, wait. New high-quality frames can justify a retry; stable failing paths should back off. Preserve several viable alternatives if validation is nonunique.

### 9.5 Validation states and visible reporting

Report result status per artifact/trial/frame, separately from session lifecycle:

| Status | Example required evidence |
|---|---|
| `OBSERVED` | 32 kBd candidate estimator peak or measured residual carrier |
| `CANDIDATE` | A plausible modulation/rate/codec/profile configuration that has not been validated |
| `SUPPORTED` | Carrier and timing acquisition plus meaningful repeated marker evidence; disclose actual checks |
| `STRONGLY_SUPPORTED` | Consistent marker cadence/geometry and multiple independent confirming codeblock or structural results, with holdout/quality evidence; ambiguity still possible |
| `VALIDATED` (specific frame/codeblock) | Required checks for that profile pass, e.g. correct codeword/RS validation and expected frame checks including valid FECF when known-present; state the exact level (valid codeblock vs valid transfer frame vs valid CRC), not mission identity |
| `UNKNOWN` / `INCONCLUSIVE` | No adequate evidence, insufficient valid bits, conflicting alternatives, unsupported profiles, low SNR, budget or data-quality limitation; list reason |

Define per-profile rules and test them. Use multiple independent non-overlapping frame/block intervals for an automatic strongly supported profile claim (initial conservative reference threshold: at least three valid independent complete blocks plus repeated alignment/geometry or other independent protocol evidence on later data). Adapt where a documented independent strong check and burst format justify different thresholds; do not confuse per-frame valid CRC with certainty about the entire signal. Distinguish `CRC_NOT_PRESENT`, `CRC_UNKNOWN`, `CRC_FAILED`, `CRC_VALID`; distinguish received/no corrections from corrected, uncorrectable and untested. No automatic claim of a CCSDS protocol based merely on ASM, syndromes from a single arbitrary block or a statistical modulation classifier. Reports shall include all observed/attempted complete blocks, overlaps deduplicated, partial/missed/rejected counts, corrected frames and error counts, valid/invalid checks, rate/throughput and the exact chosen hypothesis. Raw byte exports and corrected/derandomized valid-frame exports have independent status and checksums.

The detail panel at the end of Phase 5 should make a coherent investigation readable, for example (values illustrative, not reference data):

```text
Selected channel [frequency, observation, quality and continuity]
  RF: residual carrier + symmetric subcarrier-sideband structure
  Rate hypotheses: R, 2R (method and uncertainty shown)
  H1: PCM/PSK/PM -> recovered BPSK symbols -> Viterbi profile X
      -> ASM matches at recorded offsets and frame geometry
      -> profile-specific PN/RS trials -> corrected codeblocks
      -> TM transfer-frame checks, FECF status and counters
  H2: direct BPSK -> tentative lock -> no consistent framing evidence
  H3: alternate rate -> insufficient observation, not ruled out
  Result: profile H1 strongly supported / specified frames validated
  Evidence: exact counts, windows, checks, versions, rejected alternatives
```

The user may export a suggested decoder configuration or machine-readable transformation plan useful for building a JSatDecode mission decoder, but do not claim auto-generating production-ready decoder software. If the framework cannot generate the mission decoder's exact configuration, export the evidence and fully specified hypotheses instead.

### 9.6 Phase 5 quality gate

| ID | Test and acceptance condition |
|---|---|
| P5-G01 | All prior quality gates and baseline reactor pass; mission decoders produce identical baseline results on established fixtures. No changes to existing mission pipelines except independently justified reusable utility fixes with full regressions. Provider code/standard parameters documented and SPI extension test for a new coding profile passes without core/UI changes. |
| P5-G02 | Convolutional/reference vectors: verify every claimed rate/mapping/puncturing/phase convention, soft metric orientation, traceback/valid range and decoded bits against independent known vectors. Test nontrivial random data, wrong phase/inversion, puncture alignment, gaps, non-code and noisy inputs; require exact decoded output on clean qualified vectors and declare supported recovery range with measured BER/coverage at noisy reference points. |
| P5-G03 | RS/BCH/reference vectors: exact codeword encoding/decoding/deinterleaving and selected shortening/basis per profile; zero-error cases plus deterministic errors up to correction bound per codeword, errors beyond bound including miscorrection possibility, invalid lengths, wrong fields/interleave/phase/randomisation. Correctable qualified vectors recover exact reference bytes and expected metrics; unsupported/failed/ambiguous trials honestly reported. Never require every beyond-bound pattern to be detected purely by FEC; ensure independent checks guard false protocol claims. |
| P5-G04 | Randomiser and CRC golden vectors independent of provider under test, including reset/coverage, invalid bit order and corrupted data. Verify known ASM/marker stage placement, CADU/transfer frame lengths and exact frame alignment. Check absent/unknown FECF semantics. For each advertised TM/AOS/USLP and HDLC/AX.25 recognition profile, at least one independently generated valid vector sequence and malformed/false-pattern/corruption controls, with exact parsed fields/bytes. |
| P5-G05 | End-to-end synthetic replay from IQ with concealed profile parameters: at least direct PSK uncoded/frame case, concatenated Viterbi+randomisation+RS telemetry with correct profile order, residual-carrier subcarrier case, and non-CCSDS line-coded/HDLC or other qualified profile. Validated accepted frames must be byte-identical to independent expected data with correct origin and no wrong positive accepted frame on qualified cases. Require all expected complete clean steady-state frames after specified acquisition/traceback transients; report missing, partial and corrupt counts, output coverage and latency. Define scored time intervals and expected counts before tuning. |
| P5-G06 | Adversarial/negative controls: noise, random/biased bits, incidental ASM, wrong FEC ordering, incompatible generator/RS basis, misaligned/interleaved blocks, misleading one-off valid CRC and repeated unrelated patterns. No incorrect strong/validated protocol classification on predeclared negative reference set; report false candidates and trial search scope. Multiple comparison/holdout logic exercised; no counting one overlapping frame both as discovery and independent confirmation. |
| P5-G07 | User capture matrix: blind replay vs independent validated decoder outputs, plus clearly separate assisted replay if needed. For each accepted validated frame aligned to reference, compare exact bytes at matching stage and report false positives/misses/upstream causes. For high-quality reference windows where the established decoder confirms frames and supported profile applies, pre-agree per-capture expected frame recall/coverage and BER thresholds before tuning; target >=95% of baseline accepted complete frames and zero incorrectly accepted frames on the named qualified windows, excluding only explicitly manifest-declared warmup/gaps and reporting full denominators. A failing capture remains unqualified; do not quietly relax thresholds. Stronger criteria for clean synthetic fixtures remain mandatory. Unknown protocol captures do not become false verified truth. |
| P5-G08 | All performance/lifecycle/overload and end-to-end live bench gates pass. Launch both packaged applications on supported paths; perform opt-in desktop and hardware checks on available Windows/Linux hosts. Verify final reports/export roundtrip, configuration persistence, cancel/retune while recording, analysis disabled and missing-provider scenarios. Run `mvn clean verify` at final revision and archive output. |

**Deliverables:** codec/protocol providers with exact profile coverage and limitations, profile authoring guide, end-to-end reproducible fixtures, real capture qualification report, integrated UI and versioned exports, backward-compatible deployment and complete final acceptance report.

---

## 10. Verification strategy and use of the user's recordings

### 10.1 Corpus separation and reproducibility

The user has many IQ captures and independently validated decoders. Use them as the main empirical qualification resource, in addition to deterministic synthetic fixtures. The user has not supplied a capture manifest or capture bytes as part of this specification; do not assume files exist at guessed paths or copy large raw samples into Git. Ask for the minimal required representative datasets when the implementation reaches the relevant phase. Prefer a local external data directory configured via a test property/environment variable, with a machine-readable versioned manifest of fixture metadata and expected evidence. Commit small independently generated vectors, manifests/schema, scripts and invocation instructions; do not commit large IQ captures, reference payload contents, or absolute user-local paths by default. Reference decoders are independent tools/oracles for qualification and tuning, not hidden runtime dependencies or sources of blind answers.

Create separate datasets:

1. **Deterministic unit/synthetic fixtures:** generated with seeded, independently specified transmitters or published golden vectors; reproducible with no external data, covering algorithm invariants and impairments. Avoid tests where the same flawed codec generates both expected and observed data. Use known independent vectors or independent reference calculations for exact code parameters.
2. **Development/tuning captures:** user-supplied known signals with reference parameters/output; permitted for threshold tuning and diagnosis, with documented configuration and findings. Keep their evaluation transparent.
3. **Held-out qualification captures/segments:** different time intervals/transmissions (prefer different captures), not used during threshold or classifier tuning. Freeze thresholds/code/profile configuration and reference manifest before evaluating. If implementation is tuned after a failure, retain the previous result and use a new held-out interval for independent confirmation. Avoid leakage via overlapping windows or correlated retransmissions. Do not feed reference modulation/rate/SCID/frame offsets/CRC assumptions into blind analysis. Compare assisted runs separately; user pins are legitimate but not blind identification.
4. **Negative and unknown captures:** RF terminated load, DC/spur lines, radar/interference, low-SNR/burst, mixed/adjacent/co-channel signals and unknown transmissions. Negative controls shall not produce false strong claims. Unknown signals can be useful case studies, not truth-labeled classifier successes. If no truth for some property, report observed evidence and uncertainty only.

### 10.2 Fixture manifest template (illustrative YAML; no actual capture supplied)

```yaml
schema_version: 1
fixture_id: EXAMPLE_REPLACE_WITH_ACTUAL_ID
split: tuning                 # synthetic | tuning | qualification | negative | unknown
capture:
  relative_path: replace_with_recording.cs16
  sha256: null                # populate from actual bytes
  format: CS16                # CF32 | CS16 | WAV, per source contract
  endian: little
  iq_order: IQ
  scaling: null               # actual producer convention, when known
  center_frequency_hz: null   # actual / requested / unknown distinguished below
  center_frequency_status: unknown
  sample_rate_hz: null        # effective recording rate, not SDR PHY rate
  start_utc: null
  expected_continuity: unknown
  annotated_gaps: []          # sample ranges and evidence, not assumed complete
  source_hardware: null
  front_end_settings: {}
segment:
  start_complex_sample: 0
  sample_count: null
  acquisition_warmup_samples: 0
  truth_valid_ranges: []
reference:
  decoder_repository: null
  decoder_revision: null
  configuration_sha256: null
  run_command: null           # executable reference instructions, no secrets
  reference_artifacts: []    # paths, hashes, stage (symbols/bits/CADU/frame), format
  annotated_signals: []      # ground truth only; not provided to blind analyser
  expected_complete_frames: null
  alignment_rules: {}        # mapping, units, timing/bit alignment policy
acceptance:
  required_phase_gates: []
  expected_detected_candidates: null
  frequency_error_hz: null
  symbol_rate_error_fraction: null
  expected_modulation_family: null
  max_ber_scored: null
  min_bit_coverage: null
  min_frame_recall: null
  max_wrong_validated_frames: 0
  notes: []
```

The manifest is evaluation metadata, not necessarily input configuration. Split `capture`/segment metadata needed to replay IQ from ground-truth annotations and acceptance criteria. The blind run receives only the ordinary Inspector/source metadata, user selection (document whether automatic or manual) and configured generic search bounds. Ground-truth labels or decoder reference bytes shall be available only to evaluation code. Optional assisted mode supplies explicit priors (mark them in the report). Validate manifest version, file hashes, lengths, endian/scaling, sample rate, start/end offsets and reference stage; do not infer correct sample rate just from a filename. Preserve capture immutability. Long recordings should be processed by seeking/segmenting through existing file APIs where supported; no need to load an entire 41 GB capture for a short observation. Respect chunk boundaries, continuity and original sample indices/timestamps.

### 10.3 Representative qualification matrix

User-provided local capture references (2026-12-22):

- Hinode: `E:\SDR_recordings\Hinode_2256199998_1000000_32_20261108T163517.cs16`, reported sample rate 1,000,000 complex samples/s.
- Elektro-L 3 GGAK: `E:\SDR_recordings\GGAK_1Msps_2026-11-09_19-05-52_1000000SPS_1693000000Hz.cs16`, reported sample rate 1,000,000 complex samples/s.

These are references for qualification, not classifier priors. Confirm the capture format, tuning frequency, scaling, sample indices and independent reference data before using them as ground truth. The paths are external to the repository and must not be required by the standard Maven tests.

The remaining entries refer to signal categories rather than guaranteed ground truth. Obtain verified parameters/reference outputs from the user; use actual manifest values, not the signal names as classifier priors.

| Capture category | Relevant gates and intended checks |
|---|---|
| CW and/or terminated receiver / quiet noise | P1 detection, interference masks without hiding valid DC-area signals, P2 residual carrier vs modulation, P3–5 negative controls, false hit/validation rate |
| Multi-carrier wideband L/S-band captures | P1 tracking, overlapping/grouped sidebands, independent selection, drift and channel extraction, multi-session throughput |
| Hinode | P1–2 subcarrier/RF and rate, P3 recovered PM/PSK symbols, P4 framing before/after appropriate transforms, P5 independently validated coding and exact recovered reference frames |
| CryoSat-2 | Residual-carrier telemetry characterisation; subcarrier/rate, CCSDS RS/randomisation/interleaving and frame validation where established by reference decoder |
| Metop-B | Satellite telemetry characterisation, frame evidence and reference decoder comparison, correct coding/profile where supported |
| Tianlian | RF/sideband and low-SNR candidate investigation, confidence/abstention, reference decoding comparison only if independently confirmed |
| Elektro-L | RF/data framing investigation, candidate proprietary structure and independently verified checksum/protocol adapter where available; do not claim CCSDS if evidence says otherwise |
| Meteosat SRDCP and HRDCP band | Wideband burst/near-channel discovery, continuous/beacon vs intermittent activity, residual carrier/Manchester/rate candidates, BCH/RS/CRC profile trial where documented and qualified. User reference DCP decoder outputs can validate aligned messages. Full DCP protocol decoder integration is not assumed to be a Phase 5 requirement. |
| Radar-affected, spur-affected and suspected sample-loss captures | Detection false positives, ambiguity, feature contamination and continuity warnings, recovery/reset, throughput and negative controls; hidden sample loss may remain undetectable. |
| Clean direct BPSK/QPSK/OQPSK/FSK/GMSK/ASK/QAM reference IQ | Qualified classes without mission bias, waveform variety, robust timing/phase mapping, negative alternatives; obtain real where available and supplement with synthesised and independent vectors. |

Prefer at least one well-understood representative capture per target waveform and coding family, plus challenging captures. Ground-truth tests should use the most appropriate existing decoder: JSatDecode, SatDecode, the user's CCSDS Java utilities or DCP receiver outputs, with exact versions and comparable observation stages. Do not invoke independent reference decoders as part of the production blind classifier. Raw payloads and ground-truth fields are for offline evaluation; no transmission or external sharing is required. Ask for a small representative extract and corresponding output if data size is a barrier. Record settings, actual hardware and known interference/gaps, reference limitations and required bit/byte alignment.

### 10.4 Metrics and comparison rules

- **Scanning:** expected true positives/misses vs labelled signals and time/frequency matching tolerance; extra/false candidates, precision/recall, tracks split/merged, acquisition duration, frequency/bandwidth error, SNR error only with known noise/power reference. Do not count distinct time windows as independent signals unless manifest defines them. Define matching before evaluation.
- **Classification/rate:** top-1/top-k family accuracy, confusion matrix, percentage of abstentions/unsupported, candidate rate errors and harmonic ambiguity, confidence reliability only if separately calibrated. Use all labelled observations with defined quality/ranges, not only confident predictions; separate clean and challenging cases. Report sample count and SNR conditions. Never claim universal accuracy from a few captures.
- **Demodulation:** valid recovered bit coverage vs expected bit intervals, errors/BER, acquisition time and lock loss, residual CFO and timing quality. Align permitted ambiguities using an explicitly defined process; do not use arbitrary per-frame bit rotations/alignments to inflate results, and score independent holdout after alignment. Recovered soft bits, hard bits and post-code bits are different stages; compare like with like. Report missing/erased intervals, no lock and missed frames as coverage losses, not correct bits.
- **Framing:** exact marker/offset, hit/miss/extra counts, recurrence lengths, candidate versus true boundaries, partial/excluded frame counts, lengths in bits/bytes and output span. Compare at correct stage, including whether ASM, parity or randomisation is included. Do not count a duplicate overlapping window twice.
- **Coding and protocol:** independent reference byte comparison per complete aligned frame/codeblock, accepted and failed/partial/missing, profile/check-specific validity, correction counts, true/false validated frames, recall/precision and runtime/throughput. Verify exact content not just SCID/CRC or frame count. Use reference decoder output stage explicitly; if independent truth unavailable, report only consistency/validation evidence, not actual BER or exact-match percentage. Use precise time/sample indices and permitted constant alignment (incl. known decoder delay); allow documented tolerance when independent timestamps are completion-based, not arbitrary matching that maximizes success.
- **System performance:** identical input and recorder configuration with feature OFF/ON, actual source counts/index gaps, source reported overrun and recorder failure, analysis accepted/dropped/rejected, independent stage throughput, CPU (core count/profile and sampling method), heap/pool retained bytes/peak, allocation rate/GC, queue depth, latency to first candidate and first valid evidence, event/UI update cadence, cancellation/stop time. Repeat warmed JVM workloads and compare medians/percentiles and run-to-run variance. Distinguish no *observed* gap from proven lossless hardware input (may be impossible with some providers). Use input hashes and byte-exact recordings when replay makes it possible. Run cap tests at declared maximum settings, not only default conditions.

Store evaluation output in machine-readable CSV/JSON and human-readable Markdown with reproducible commands. Define scoring thresholds and negative suites before tuning, explicitly versioning any agreed change. Include both clean reference acceptance and challenging empirical robustness surfaces. Phase numbers do not imply universal success rates.

### 10.5 Required cross-cutting negative/regression scenarios

Retain these in the automated suite where possible, and run at each applicable phase:

- Source provider missing; analysis provider missing, duplicate ID or incompatible SPI version; provider failure during creation/processing/close; deadline expiry and cancellation; start/stop repeated rapidly; rejected executor submissions; stale async result after stop/retune; multi-session epoch changes and independence.
- Connect/disconnect with/without active recording, live source parameter changes (successful, rejected and partial/failure), file EOF/repeat/seek, legacy and leased sample providers, unknown centre/timing metadata, varying block lengths and no samples; old preferences and launchers.
- Queue saturation, slow plug-in/export/consumer, large candidate set, max FFT, maximum configured observations, allocation pressure, no source-lease leak, no blocking on producer/EDT, bounded logs/caches and orderly shutdown. Simulate source-pool headroom exhaustion/rejection safely; do not induce acquisition failure by holding leases. Verify accounting on all release paths, test with sentinel/poisoned reused blocks to detect illegal retention/mutation where appropriate. Track acquisition, FFT/UI, recorder and analysis drop counters separately.
- Known sample discontinuity, duplicated/out-of-order analysis input, filter startup/transients, retuned centre, invalid quality metadata, frequency edge, negative offset, source rate change, different sample rates including fractional mapping, strong interference, noise-only, short burst, overlapping adjacent carriers and unknown modulation.
- Inspector disabled mode: identical default UI/behaviour, existing spectra/waterfall settings and FFT averaging domain, source settings/run-time updates, radio test mode and diagnostics, output CF32/CS16 exactness, recording stoppage/failure semantics, preferences; existing CLI decoder and distribution functionality unchanged. Existing mode must not require analysis JARs/tools/runtime. Independent source/distribution provider tests and deployment module graph checks remain valid.

---

## 11. Implementation documentation and delivery requirements

Maintain concise, authoritative documentation under appropriate repository paths (follow current conventions; proposed names):

- An overall architecture/developer guide (`analysis` module README and `docs/signal-analysis-architecture.md` or equivalent), responsibility boundaries, threading/ownership and sequence diagrams, rate/origin conversion and known limitations.
- Analysis API/SPI reference and authoring guide with minimal independent provider example, JPMS and classpath service metadata, descriptor/config/result model, tests, ownership/lifecycle, version compatibility and adding new RF/demod/bitstream/coding/validator or future classifier providers.
- User guide in Inspector docs: scanning frequency span, candidate selection/manual region, controls, observations, status semantics, interpretation limits, evidence/hypotheses, profile coverage, performance/resource settings, export/replay and troubleshooting. Explicitly document that analysis does not prove continuity or mission identity, and may be inconclusive.
- Configuration reference with units, defaults/bounds/restart semantics, resource budget and runtime effects. Do not use redundant aliases or silently inject defaults changing existing receiver behaviour.
- Method/algorithm notes for implemented DSP, estimator resolution, scoring/false alarm and confidence rules, coding profile standards/versions/order/conventions, supported ranges, known failures, dependencies and licensing. Avoid unsupported marketing statements.
- External recording manifest/schema, fixture-generation/evaluation instructions, exact build/replay commands, phase quality gate reports, performance methodology and results. Add example reports generated by actual tests, not fabricated successful screenshots.

### 11.1 Reference reading and standards (verify versions at implementation time)

Start with the actual repository and its documentation (§2.1). For specialist algorithms/profiles use the corresponding references or equivalent authoritative sources available in the user's environment:

- JSatDecode repository: <https://github.com/dariol83/jsatdecode>; current `inspector/README.md`, `inspector/docs/jsatinspector.md`, `api/README.md`, `core/docs/java-modules.md`, `deployment/README.md` and applicable DSP and decoder implementation guides.
- ITU-R SM.1600-1, Technical identification of digital signals: <https://www.itu.int/rec/R-REC-SM.1600/en> (signal identification, statistical and cyclostationary approaches).
- Parameter estimation for blind classification of digital modulations (IET Signal Processing): <https://doi.org/10.1049/iet-spr.2015.0373> (symbol-rate estimation approaches); validate method applicability and computational complexity for selected profiles.
- CCSDS 131.0-B series, TM Synchronization and Channel Coding (consult applicable edition, e.g. <https://ccsds.org/Pubs/131x0b5.pdf>), and CCSDS 130.1-G concept/rationale (e.g. <https://ccsds.org/Pubs/130x1g3e1.pdf>) for code order, marker variants, randomiser, code parameters and managed parameters.
- Applicable CCSDS TM, AOS, USLP protocol standards and validated decoder/parser utilities; verify version, length/field semantics and optional FECF rules for the chosen profile. Applicable AX.25 specification/HDLC conventions for the independent non-CCSDS profile. Verified published golden vectors or independently generated exact reference vectors for each codec/CRC/profile.
- Existing jradio and user's CCSDS project APIs/dependencies only as verified in the target checkout. Document exact versions and licensing implications before adding dependencies.

The links identify relevant reference material; do not assume Internet availability in an offline agent environment. If the required standard/parameters/reference vectors are unavailable locally, request the authoritative source or limit the profile until verified. Do not invent code parameters or a presumed standard edition.

### 11.2 Phase completion report template

```text
Phase / revision / baseline SHA:
Implemented scope and files/modules:
Design decisions vs specification (and justification):
Public API/SPI/JPMS and deployment changes:
Reference hardware, JVM, OS, limits/configuration:
Baseline and final verification commands / exit statuses:
Gate ID | PASS/FAIL/BLOCKED/NOT EXECUTED | Evidence (test, log, fixture)
Fixture hashes, blind vs assisted mode, expected/observed metrics:
Comparison to baseline acquisition/recording and mission decoders:
Resource/overload/lifecycle and negative-control results:
Known issues, unsupported profiles, false positives, false negatives:
Skipped checks and why; input/permission needed:
Documentation and reproduction commands:
Go/no-go for next phase, explicit approved deferrals if any:
```

### 11.3 Final acceptance checklist — Phase 5 completion

- [ ] All mandatory synthetic/unit/integration and preservation gates P1–P5 passed on final revision. No undisclosed failures; approved external/environmental deferrals individually listed and not represented as full qualification.
- [ ] Inspector works as before with analysis disabled, and default start does not acquire/start analysis; source, spectrum, waterfall, settings, recording, diagnostics, test mode and existing deployment behaviour preserved. No new required dependencies for ordinary JSatDecode CLI/mission-decoder execution.
- [ ] Multiple live/manual-selected channels analysed independently with stable tracking, correct frequency/time mapping, bounded memory, queues and scheduling. Scanner and recorder/UI cadence remain independent. Actual sources and sample rates supported by existing providers used without source-specific analysis code.
- [ ] All supported modalities, parameter estimates and profiles have declared applicability, reproducible fixtures, observable evidence and honest unknown/unsupported/low-quality outcomes; no forced guess or ungrounded percentage confidence.
- [ ] Carrier/symbol quality, candidate bitstreams, known/unknown marker discovery and standard coding trials produce typed provenance-preserving artifacts. Correctly distinguish candidate, codeblock validation, transfer-frame validation, CRC absent/unknown/failed/verified and mission identity not proven.
- [ ] Independent exact-content comparison against independently validated decoder outputs of supplied captures; report recall, incorrect accepted frames, missing/partial/failed counts and empirical limits. Synthetic dirty/negative and held-out real qualification data evaluated without hidden truth inputs. No unsupported “all signals decoded” claim.
- [ ] Budgets, gap/reset, lease ownership, failure isolation, stale publication, cancellation and overload tested; no acquired-sample mutation, analysis-induced recorder failures/observed drops under defined reference load, and bounded heap/pool. Honest statement of source/hardware continuity limitations. Live hardware soak completed or explicitly blocked/approved deferral.
- [ ] Versioned reports and explicit selected-artifact export with units, configuration and reproducibility metadata. Documentation and supported profile matrix complete; no claims about profiles not qualified.
- [ ] External provider demonstration works through ordinary Java service discovery in module-path and classpath launches; future blind coding / ML classifier providers can add hypotheses, evidence and artifact kinds without core algorithm rewrites or source/UI dependencies. No unnecessary dependency or research feature implemented prematurely.
- [ ] `mvn clean verify` at final commit, relevant Inspector/deployment and standalone consumer checks, and actual GUI/recording acceptance results recorded. Working tree contains only authorized changes. No commit/push/merge outside the user's instructions.

**Definition of done:** A useful, explainable, resource-bounded Signal Discovery & Analysis Framework that supports automatic and assisted investigation from live or recorded IQ, delivers evidence rather than unjustified certainty, validates supported standard decoding paths, and permits future incremental plug-ins. It must remain an optional enhancement of the existing JSatInspector, never a regression to acquisition, recording, UI or established mission decoders.

---

## 12. First action for the implementation agent

Start with Phase 1 only. Inspect the repository at the chosen baseline; run the baseline verification and produce a concrete integration plan naming the actual receiver callback, lease boundaries, effective-rate stream, relevant FFT/utilities, UI/packaging points and test files. Identify baseline performance workload and the smallest representative real capture(s) for P1. Establish the initial public data model, SPI and byte/count budgets. Implement and verify Phase 1 against P1-G01–P1-G08. Stop and report if any gate is not passed (subject only to explicit approved deferrals), or proceed to Phase 2 once the phase is accepted. Repeat this discipline through Phase 5.
