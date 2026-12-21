# HackRF native RX source

The independent `jsatdecode-source-hackrf` module provides `source.type=hackrf`
for HackRF One and HackRF Pro through the Java 25 Foreign Function & Memory (FFM)
API. No JNA, custom JNI binding, external command process or TCP bridge is used.
The device is configured and streamed via Great Scott Gadgets' native
`libhackrf` and its libusb dependency. The driver supports their common
signed 8-bit IQ receive mode only, not transmission, sweep or Pro extended
precision/half precision.

## Installation

- Linux: install the distribution's HackRF tools/runtime package (on Debian and
  Ubuntu, usually `sudo apt install hackrf`), including libhackrf, libusb and the
  HackRF udev rules. Ensure your user has USB permissions. The loader tries
  `libhackrf.so.0`, then `libhackrf.so`.
- Windows: obtain the official/current compatible HackRF host tools and 64-bit
  DLLs (including libusb), for example via the
  [HackRF installation guide](https://hackrf.readthedocs.io/en/latest/installing_hackrf_software.html).
  Install the compatible device USB driver (normally WinUSB) per that guide.
  Keep all dependent DLLs in a searchable location such as a directory on PATH.
  The loader tries `hackrf.dll` and `libhackrf.dll`; use an absolute
  `source.library=C:/HackRF/hackrf.dll` when needed. Match JVM and library
  architecture. The host software/firmware must support your exact hardware;
  in particular use a version supporting HackRF Pro. Linux and Windows are
  intended targets; macOS dylib lookup is also provided but untested.
- Verify with `hackrf_info` before using JSatDecode, then close other SDR tools
  so they do not hold the receiver. Neither hackrf_info nor hackrf_transfer
  is invoked by this driver.

Both distribution launchers already enable native access for this named module.
For independent module-path use, specify
`--enable-native-access=eu.dariolucia.jsatdecode.source.hackrf`.
For a classpath application, specify `--enable-native-access=ALL-UNNAMED`.
No preview flags are needed on Java 25.

## Configuration

Use the following with the CLI or enter unprefixed provider fields in the
Inspector source editor. The complete dummy-decoder example is
[core/examples/hackrf-dummy.properties](../core/examples/hackrf-dummy.properties).

```properties
source.type=hackrf
source.frequency=1675800000
source.sample_rate=8000000
source.bandwidth=1750000
source.lna_gain=16
source.vga_gain=16
source.amp_enable=false
source.bias_tee=false
```

| Setting (prefix `source.`) | Default | Description | Live update |
| --- | --- | --- | --- |
| `serial` | first device | Optional device serial string | No |
| `library` | OS lookup | Optional absolute shared-library path | No |
| `frequency` | 1675800000 | Requested Hz, 100000–6000000000; use 1 MHz or higher for HackRF One rated performance | Yes |
| `sample_rate` | 8000000 | 2–20 Msps, integer Hz | No |
| `bandwidth` | 0 | 0 = automatic libhackrf filter; otherwise exact setting 1.75, 2.5, 3.5, 5, 5.5, 6, 7, 8, 9, 10, 12, 14, 15, 20 MHz, no greater than sample rate | No |
| `lna_gain` | 16 | IF gain, 0–40 dB, multiples of 8 | Yes |
| `vga_gain` | 16 | Baseband gain, 0–62 dB, multiples of 2 | Yes |
| `amp_enable` | false | RF amplifier on/off | Yes |
| `bias_tee` | false | Antenna port power on/off; 3.3 V, hardware-limited current | Yes |
| `block_samples` | 16384 | 256–262144 complex samples per block | No |
| `queue_blocks` | 64 | 4–1024 preallocated raw blocks; raw queue budget at most 64 MiB | No |
| `pool_bytes` | 67108864 | 8–1073741824 bytes, at least one power-of-two float IQ block | No |
| `read_timeout_ms` | 5000 | 500–120000 ms without a nonempty native callback | No |

Use at least 8 Msps for HackRF One where possible. For the Meteosat DCP band,
8 Msps, 1.75 MHz filter, then an appropriate sharp software low-pass and 4:1
decimation to 2 Msps is a useful starting point. Inspector supports software
decimation; the source itself does not perform decimation. Choose filter and
gain based on actual bandwidth/interference. Both RF amp and bias start off;
only enable bias if equipment is compatible, and use DC blocking/separate bias
supply as required. The driver attempts to switch off bias at shutdown; a
disconnected or malfunctioning device cannot acknowledge this.

## Data flow and lifecycle

```text
HackRF USB -> libusb / libhackrf -> FFM upcall (native callback thread)
                                          |
                                copy valid CS8 pairs
                                          v
                                 bounded raw IQ queue
                                          |
                         Java acquisition/delivery worker
                                          |
                          CS8 / 128 -> interleaved CF32
                                          |
                          leased IQ buffer or immutable block
                                          v
                            JSatDecode / JSatInspector
```

The callback reads only `valid_length` bytes of the native transfer, checks
bounds/pair alignment, and aggregates into fixed preallocated blocks.
It does not call libhackrf from its own event thread, execute DSP, wait for
queue space, or retain native buffers. The worker converts signed I and Q
independently: -128 → -1.0, 0 → 0.0, +127 → 127/128. No conjugation
or DC correction is applied. Complete blocks have increasing complex sample
indices and timestamps estimated from the host wall clock at the first
callback plus the sample count. Partial blocks are discarded on stop.

At the default 8 Msps, the input is 16 MB/s, CF32 output is 64 MB/s, raw
queue storage is 2 MiB (about 131 ms). At 20 Msps input is 40 MB/s and CF32
output is 160 MB/s. Real throughput depends on USB, CPU, GC and consumer
latency. Do not select a raw queue smaller than a typical libhackrf USB
transfer (256 KiB) for normal use; multiple transfers of capacity are preferable.
The source fails upon queue/pool exhaustion, malformed transfer, sink error,
stream inactivity or unexpected native stop rather than silently dropping
samples and presenting them as contiguous. USB/firmware loss invisible to
libhackrf cannot be detected; no hardware time tags or guaranteed lossless
recording are claimed.

A source is single-session; build a new source after stop/error. At most one
native HackRF source may be open in a JVM to prevent races around libhackrf's
global init/exit. Source factory discovery does not load native libraries.
Shutdown stops RX, attempts to disable bias, closes the native device, exits
libhackrf, and releases the shared FFM arena after native callback shutdown.
If native close or exit fails, the driver deliberately retains the native
arena and reserves the process session rather than risk a late upcall to
invalid memory; restart the JVM. A blocking native call or blocking sample
sink can delay shutdown; no hard real-time cancellation promise is made.

Runtime configuration validates the merged update before issuing commands and
checks native return codes. Monitoring reports accepted requested settings,
not RF readback. A failed command fails acquisition because earlier commands
may have been applied; reopen to recover. Runtime tuning/gain changes may
produce buffered old-setting samples and tuning transients, and have no
sample-accurate boundary. For clean measurement segments stop/reopen.
Monitor `source.queue_overruns`, `source.usb_callbacks`, `source.usb_bytes`,
`source.realtime_factor`, `source.samples` and `source.failure`.

## Verification

Run the new module tests with JDK 25 and Maven from the repository root:

```sh
mvn -pl source_hackrf -am test
```

For the additional hardware-free FFM test, compile the POSIX test double
(exporting the libhackrf subset and generating predictable callbacks from a
real pthread) and run the same suite with its absolute path:

```sh
mkdir -p target
cc -std=c11 -Wall -Wextra -Werror -pthread -shared -fPIC \
  source_hackrf/src/test/native/mock_hackrf.c -o target/libhackrf_mock.so
mvn -pl source_hackrf -am test -Dhackrf.test.library="$(pwd)/target/libhackrf_mock.so"
mvn clean verify
```

Never use the test double as a production libhackrf. Test with actual One/Pro:
1. Confirm `hackrf_info` and driver/firmware versions on Linux and Windows.
2. Run `bin/jsatdecoder.sh --config examples/core/hackrf-dummy.properties --headless`
   (or .bat). Observe samples, realtime factor, overrun and failure counters.
3. In Inspector verify known CW signal frequency and I/Q orientation, gain,
   IF filter, runtime retune, recording and 2/8/20 Msps as appropriate.
4. Test USB unplug, stop, reopening and bias-port behavior with compatible load.
5. For sustained acquisition verify sample continuity and CPU/GC/USB throughput
   against a calibrated known signal before relying on recordings.

Native ABI references:
- [libhackrf C declarations](https://github.com/greatscottgadgets/hackrf/blob/main/host/libhackrf/src/hackrf.h)
- [HackRF Pro](https://hackrf.readthedocs.io/en/latest/hackrf_pro.html)
- [Sampling rate and filters](https://hackrf.readthedocs.io/en/latest/sampling_rate.html)
- [RX gain](https://hackrf.readthedocs.io/en/latest/setting_gain.html)
- [Java 25 Linker](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/foreign/Linker.html)
