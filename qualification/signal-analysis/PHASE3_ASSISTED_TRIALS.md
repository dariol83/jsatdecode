# Phase 3 assisted snapshot trial — synthetic reference plan

Deterministic independent rectangular-symbol generators use 8192 samples/s,
512 symbols/s, +128 Hz carrier offset, 0.31 rad phase and a known 8-sample
symbol-centre strobe. The trial is supplied those parameters; this is assisted,
not blind acquisition. Generate 10,000 random symbols for BPSK, QPSK, OQPSK with Q delayed half a symbol, OOK and
binary continuous-phase FSK with ±512 Hz deviation, and unnormalised square
16-QAM with I/Q levels ±1 and ±3. Verify all corresponding
hard decisions derived from the soft sign against ground truth, source sample
positions, and bit-for-bit output invariance between 60,000- and 173-sample
partitions. QPSK and OQPSK have 20,000 ordered I-then-Q bits; OQPSK reports the I
sample position and explicitly observes Q half a symbol later. 16-QAM has 40,000 bits,
ordered I sign, I inner/outer, Q sign, Q inner/outer; positive is bit 0 and
inner is bit 0. Also check gap reset, overlap
rejection, non-finite samples, unsupported MSK and SPI discovery.

As a limited noisy diagnostic, add independent Gaussian noise with I/Q standard
deviation 0.1 in uncalibrated IQ units to each profile, use a separate noise
seed, and report errors across all 10,000 symbols without dropping any. Before
running, require fewer than 5% bit errors for BPSK/QPSK/OQPSK/OOK and fewer than 10%
for binary FSK, and 5% for 16-QAM, on this exact fixture; these are fixture thresholds, not general
performance targets or Phase 3 qualification. Fractional timing and large source
index arithmetic are tested separately.

## Initial results

For the stated fixed-parameter, noise-free rectangular fixtures, all 10,000
symbols of each BPSK, QPSK, OQPSK, OOK, binary FSK and 16-QAM profile produced
the expected soft-sign bits; outputs were identical across the two specified
partitionings. The tested noisy fixtures produced BPSK 0/10,000, QPSK
0/20,000, OQPSK 0/20,000, OOK 0/10,000, FSK2 28/10,000 and 16-QAM 0/40,000
bit errors. The test did not omit failed symbols. These results depend on the
provided timing, phase, frequency, amplitude and simple pulse shape, and do not
qualify blind detection, timing or carrier recovery. Filtered pulses,
fractional timing errors, drift, burst acquisition, weaker SNRs, stream stress,
independent captures and live hardware remain to be tested.

The full `mvn -pl inspector -am verify` regression passed before the final
contract/general-export refinement: 233 analysis JUnit tests, 66 Inspector
JUnit tests (four desktop lifecycle tests skipped without a display), and one
HackRF test skipped without hardware. The final affected provider, snapshot,
export and constellation tests were then run through the Inspector package
reactor. A separate Java module-path probe discovered the demodulator service.
These checks do not qualify the actual desktop interaction or live trial load.

The full regression's paced synthetic IIO stress run reported 1,808 CF32 and
1,792 CS16 analysis drops with the scanner enabled for 4,194,304 samples;
8,388,608-sample default-load runs reported 60 CF32 and 98 CS16 drops. The
scanner-off runs reported none. No demodulation trial was active in that load
measurement; it neither attributes drops to this change nor qualifies Phase 3
resource impact. Automatic scheduling, timing/carrier recovery, residual PM,
GFSK/MSK/GMSK and lock/quality outputs remain implementation work, in addition
to the remaining synthetic, desktop, capture and hardware qualification.

## Coarse PSK acquisition continuation

A deterministic 8,192-sample rectangular BPSK fixture with 64 Hz offset and
0.37 rad initial phase checks acquired soft-sign bits up to polarity, overlap
rejection and reacquisition after a gap. A 96 Hz QPSK fixture checks all 1,024 bits up to a quarter-turn ambiguity; a
zero-input QPSK fixture remains acquiring without emitting symbols. Focused
coarse and assisted tests passed. This is a narrow synthetic sanity check;
off-bin frequency, noise, shaped pulses, tracking, timing
recovery and real captures require further implementation and qualification.

## Integer-grid timing continuation

A deterministic 8,192-sample rectangular BPSK fixture, with 64 Hz offset and
an intentionally wrong supplied timing, selected the correct 8-sample centre
and recovered 512 symbols up to BPSK polarity. A non-integer 8192/500
samples-per-symbol fixture returned `UNSUPPORTED`. The focused timing, coarse
PSK and assisted-provider test suites passed; broader QPSK, pulse-shaped,
noise, fractional-rate, drift, desktop and real-capture qualification remains.

## Off-bin PSK carrier refinement

The carrier estimator now refines the power-spectrum bin using the phase
change between two non-overlapping halves of the acquisition window. In the
synthetic noiseless rectangular BPSK check, offsets +64.21 Hz and −71.22 Hz
retained all 1,536 decisions across three contiguous 8,192-sample blocks up
to the inherent polarity ambiguity. Focused refinement, timing, coarse and
assisted tests passed. This does not test frequency drift, noisy or shaped
signals, weak moments, wrong ambiguity branches, or live performance.

## Streaming trial-runner continuation

`DemodulationTrialRunnerTest` passed deterministic synthetic BPSK blocks through
two independent trial instances, verified source indices across consecutive
blocks, cancellation and reset on a new generation. A deliberately blocked
provider exercised the bounded two-block input queue and its drop counter; a
provider exception did not stop the other trial. Further fixtures checked gap
reset, duplicate-block rejection, suppression of in-flight old-generation
results, and rejection of an old generation. The assisted, coarse-carrier,
timing and off-bin provider tests passed alongside these checks. This is a
focused software regression, not live-stream integration, deadline enforcement,
end-to-end recorder impact testing, or hardware qualification.

## Planning, deadlines, tracking and 8-PSK continuation

Focused synthetic tests passed for eight Gray-coded 8-PSK states; BPSK and
QPSK with a 2 Hz residual carrier offset over 65,536 samples using supplied
symbol timing (after 512-symbol settling, compared up to the relevant phase
ambiguity); same-window candidate planning; and a deliberately uncooperative
provider timing out while another trial proceeds. The timeout test also checks
that a new trial is refused while the timed-out provider remains alive. These
fixtures are not full BER sweeps, lock qualification or a test of automatic
live Inspector processing. Existing runner and assisted/coarse PSK tests were
included in the focused regression. Real captures, tracking under fading and
drift, more demodulators, live integration and resource qualification remain.

`mvn -pl analysis -am verify` passed with 249 analysis JUnit tests before the
final timeout-resource guard; the affected provider and runner tests were then
rerun successfully. The guard prevents repeatedly creating replacement threads
while a timed-out provider remains uncooperative. The planner and streaming
runner are not yet wired to live Inspector trials. This continuation does not
complete the Phase 3 implementation or qualification gates.
