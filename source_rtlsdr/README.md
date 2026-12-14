# RTL-SDR `rtl_tcp` source

Independent JSatDecode source provider (`source.type=rtlsdr`), written in Java
with only the JDK and JSatDecode `api` dependency. Supports RTL2832U-compatible
USB receivers exposed through a standard `rtl_tcp` server, including Nooelec
NESDR SMArt, SMArTee, SMArt XTR and SMArTee XTR. JSatDecode loads no JNI, JNA or
native USB library. The optional `server.mode=auto` can
launch a separately installed `rtl_tcp` executable on the **local** computer
when no server is listening. That executable uses native USB libraries/drivers.
This remains a pure-Java *TCP client*, not a pure-Java direct USB driver.

## Build and package

The artifact is `eu.dariolucia.jsatdecode:jsatdecode-source-rtlsdr`; its JPMS
module is `eu.dariolucia.jsatdecode.source.rtlsdr`. It registers `rtlsdr` through
both `module-info.java` and `META-INF/services` for module-path and classpath use.
With JDK 25 or later and Maven, run from the repository root:

```text
mvn -pl source_rtlsdr -am verify
```

The full reactor and both [application deployments](../deployment/README.md)
include this provider. The `release` profile attaches source/Javadoc JARs and
uses the same signing/publication configuration as the other source modules.
The server executable and USB drivers must be installed separately.

See the [configuration reference](../core/docs/configuration-reference.md#rtl-sdr-live-source)
for every setting, default and range, and
[rtlsdr-dummy.properties](../core/examples/rtlsdr-dummy.properties) for a complete
CLI example. In the extracted JSatDecode deployment, run:

```text
bin/jsatdecoder.bat --config examples/core/rtlsdr-dummy.properties --headless
```

On Linux/macOS use `./bin/jsatdecoder.sh`. In Inspector select **RTL-SDR via
rtl_tcp** while disconnected; fields use the unprefixed keys below. Inspector's
software decimation, spectrum/waterfall and CF32/CS16 recording work with this
source. Only the advertised live properties can change without reconnecting.

## Start a server

On the computer with the USB dongle and an installed rtl-sdr driver:

```sh
rtl_test -t                 # check that the hardware is accessible
rtl_tcp -a 127.0.0.1 -p 1234 -d 0
```

For remote access, bind `rtl_tcp` to an appropriate interface and use that
hostname in JSatDecode. **The protocol has no authentication or encryption**;
restrict access with a firewall and use a tunnel when crossing untrusted
networks. Standard `rtl_tcp` permits one stream consumer per server. If
another application has the receiver open, release it first.

Example JSatDecode source properties:

```properties
source.type=rtlsdr
source.host=127.0.0.1
source.port=1234
source.frequency=1675800000
source.sample_rate=2048000
source.gain_mode=manual
source.gain_db=32
source.ppm=0
source.rtl_agc=false
source.bias_tee=unchanged
source.block_samples=8192
source.pool_bytes=67108864
source.connect_timeout_ms=5000
source.read_timeout_ms=5000
```

The `source.*` prefix is stripped by JSatDecode before calling the factory.
All properties above are optional except `type` used to select the provider.
Runtime changes are permitted only for `frequency`, `gain_mode`, `gain_db`,
`ppm`, `rtl_agc` and `bias_tee`; they are written on the original connection.
The sample rate and block size remain fixed for one session. Manual gain uses
0.1 dB steps on the wire and the server/tuner may quantize it.

## Managed `rtl_tcp` process (Windows 11 or Linux)

Set `source.server.mode=auto` to reuse an already listening server, or launch a
local subprocess when **connecting to the configured endpoint is refused**.
The existing server is never terminated by JSatDecode; only the subprocess it
launched is stopped on acquisition stop/failure. `server.mode=external` (default)
keeps previous behaviour and never launches anything.

Detection happens by opening the **actual acquisition socket** and reading its
`RTL0` handshake, rather than searching by process name or performing a probe
that temporarily steals a receiver. If an endpoint accepts a connection but
fails the handshake, startup fails; no second server is launched. If the server
is already busy (rtl_tcp normally supports one client), startup can fail. The
manager refuses launching a process for a non-loopback remote host.

| Property (unprefixed) | Default | Description |
| --- | --- | --- |
| `server.mode` | `external` | `auto` to reuse or launch local executable |
| `server.executable` | `rtl_tcp.exe` on Windows, `rtl_tcp` on Linux | Absolute path or executable resolvable via `PATH` |
| `server.arguments` | `-a {host} -p {port} -d 0` | Entire argument list, fully overridable; whitespace and single/double quotes parsed without shell |
| `server.working_directory` | unset | Optional working directory for child process |
| `server.log_file` | unset | Optional file to append merged stdout/stderr (otherwise discarded) |
| `server.startup_timeout_ms` | `10000` | Time to wait for child to listen and supply `RTL0` header |
| `server.shutdown_timeout_ms` | `2000` | Grace period after termination request, then forced kill |

Supported argument placeholders: `{host}`, `{port}`, `{frequency}` and
`{sample_rate}`. All are replaced **per argument** (not through a shell).
Specify `server.executable` directly, without surrounding quotes, even if its
path contains spaces. Quote individual arguments within `server.arguments`.
The server arguments **must include binding to the same host and port**;
JSatDecode does not silently append missing options to a custom argument list.
No shell (`cmd.exe`/`bash`) is involved, so command injection and shell expansion
are avoided. `server.*` fields are startup-only.

**Windows 11 example** (`.properties` syntax: prefer forward slashes in paths):

```properties
source.type=rtlsdr
source.host=127.0.0.1
source.port=1234
source.server.mode=auto
source.server.executable=C:/Program Files/RTL-SDR/rtl_tcp.exe
source.server.arguments=-a {host} -p {port} -d 0 -b 24 -n 150
source.server.working_directory=C:/Program Files/RTL-SDR
source.server.log_file=C:/temp/rtl_tcp.log
```

Install the RTL-SDR drivers and USB access as usual (typically WinUSB on Windows).
Keep the required native DLLs next to `rtl_tcp.exe` in its installation folder.

**Linux example:**

```properties
source.type=rtlsdr
source.host=127.0.0.1
source.port=1234
source.server.mode=auto
source.server.executable=/usr/bin/rtl_tcp
source.server.arguments=-a {host} -p {port} -d 0 -n 150 -f {frequency} -s {sample_rate}
source.server.log_file=/tmp/rtl_tcp.log
```

Ensure the user running Java has permission to access the RTL2832U USB device
(typically via udev rules) and that `rtl_tcp` is installed (for example via
the distribution's `rtl-sdr` package). For custom nonstandard servers, override
`server.executable` and `server.arguments` accordingly.

**Lifecycle/diagnostics:** `source.server.mode`, `source.server.owned`,
`source.server.pid`, `source.server.alive`, and `source.server.exit_code` are
included in monitoring. If startup fails because of an invalid executable,
missing USB permissions or an early process exit, the source reports a failure
and attempts to clean up the child. Stopping acquisition requests child
termination, then waits for a bounded grace period before forcing termination;
this never applies to a server not launched by this source. Callback-safe
`requestStop()` requests termination without joining.

The `rtl_tcp` wire protocol has no authentication/encryption, and **starting a
local process never provides remote USB access**. Use `server.mode=external` for
remote servers and protect network access through a trusted connection.

## Hardware and protocol limitations

- `rtl_tcp` sends a 12-byte `RTL0` header with tuner type and supported gain
  count; then continuous **CU8 I/Q pairs**. JSatDecode converts each component
  to `((unsigned - 127.5) / 127.5)` in interleaved complex float32 blocks.
- Standard commands are 1 byte plus signed/unsigned big-endian 32-bit value.
  The server does **not** acknowledge commands or support readback. The UI
  reports *requested* frequency, rate and gain, not verified hardware values.
- Nooelec **SMArTee and SMArTee XTR** bias tees are **always-on hardware**.
  Software `off` cannot disable them. Use `bias_tee=unchanged` (the default)
  for these models. An optional on/off command is provided only for other
  devices and servers supporting switchable bias power; its success is not
  verifiable. Do not connect DC-sensitive RF equipment to an always-on bias tee.
- The E4000-based XTR series has a different frequency range and tuner gain
  table from the R820T2-based SMArt/SMArTee. The source does not guess the
  hardware model or reject a tuner-specific frequency/gain request beyond the
  generic protocol bounds.
- The server provides no sample-loss reports, sample sequence numbers or
  device timestamps. TCP preserves byte order but cannot tell us whether the
  server/USB stream lost samples **before** transmission. `source.samples` is
  the number delivered, not a continuity guarantee. Host-anchored timestamps
  are estimates. Backpressure/USB overflow can still cause invisible gaps.
- Startup configuration may leave old samples already queued in the server.
  For strict capture synchronization, start `rtl_tcp` with matching `-f` and
  `-s` arguments and do not treat the first incoming block as a settling marker.
- Devices support differing actual sample-rate and frequency ranges. The
  generic validation envelope is 225 ksps–3.2 Msps, but a given tuner/driver
  can reject some rates. A `rtl_tcp` command-write success cannot reveal this.

## Validation

The JUnit loopback/managed-process suite (no hardware needed) is
`eu.dariolucia.jsatdecode.source.rtlsdr.RtlTcpSourceTest`, run by Surefire during
`mvn test` / `mvn verify` and skipped by `-DskipTests`. It checks command
encoding, handshake failures, CU8 conversion, runtime updates, leased-block
lifetime, intentional cancellation, truncated-stream failure, process reuse,
subprocess startup, quoted argument overrides, log capture, early exit, startup
timeout and process cleanup on stop (using a Java mock child executable). A real Nooelec
hardware smoke test remains necessary to confirm supported gains and tuning.
Cross-module JUnit tests cover runtime discovery, frequency translation,
frame storage and Inspector settings. Deployment checks verify both packaged
module graphs, isolated module-path/classpath discovery and CLI source listing.

Protocol reference: https://github.com/steve-m/librtlsdr/blob/master/src/rtl_tcp.c
Nooelec hardware: https://support.nooelec.com/hc/en-us/articles/360005807694-NESDR-SMArt-Series
