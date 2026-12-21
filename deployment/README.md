# Application deployments

The `deployment` module creates separate Java 25 applications. Each ZIP or
tar.gz contains its launchers, icon, documentation, license and runtime JARs.
Maven and a native SDR library in the Java process are not needed to run either
application. RTL-SDR acquisition needs a separately installed `rtl_tcp` server
and USB drivers on the receiver's computer; these are not bundled.

| Archive | Runtime contents | Launcher |
| --- | --- | --- |
| `jsatdecode-<version>` | API, core, file/FMComms2/RTL-SDR sources, ZMQ/JTDP providers, decoder-base, Elektro-L GGAK, Hinode and their third-party dependencies | `jsatdecoder.bat` / `jsatdecoder.sh` |
| `jsatinspector-<version>` | API, core, Inspector and file/FMComms2/RTL-SDR sources: six JARs, no mission decoder or transport JARs | `jsatinspector.bat` / `jsatinspector.sh` |

## Build and extract

With JDK 25 or later and Maven, run from the repository root:

```text
mvn clean verify
```

Both deployment profiles are active by default. Select one explicitly to build
and verify its archive and reactor dependencies:

```text
mvn -pl deployment -am -Pjsatdecode verify
mvn -pl deployment -am -Pjsatinspector verify
```

Use `-Pjsatdecode,jsatinspector` to select both explicitly. The deployment
module is `eu.dariolucia.jsatdecode:jsatdecode-deployment`, replacing the former
`distribution` packaging project. It is not published as a Maven library.
Provider modules `distribution_zmq` and `distribution_jtdp` retain their names.

The package phase creates these files in `deployment/target`:

```text
jsatdecode-0.1.0-SNAPSHOT.zip
jsatdecode-0.1.0-SNAPSHOT.tar.gz
jsatinspector-0.1.0-SNAPSHOT.zip
jsatinspector-0.1.0-SNAPSHOT.tar.gz
```

Later project versions use their corresponding version in these names. Each
archive has its own enclosing directory. Extract the application you want;
the two installations can be used independently. Unix executable permissions
are preserved in tar.gz. If a ZIP extractor drops them, use `sh bin/<app>.sh`.

## Run JSatDecode

Install Java 25 or later with `java.desktop` and `java.xml`, including for
headless decoding. The scripts use `JAVA_HOME` when set and otherwise `java`
from `PATH`. A Java runtime is not bundled.

From the extracted **jsatdecode** directory on Windows:

```text
.\bin\jsatdecoder.bat --help
.\bin\jsatdecoder.bat --list-decoders
.\bin\jsatdecoder.bat --list-sources
.\bin\jsatdecoder.bat --config examples/decoder_hinode/hinode-wav.properties --set "source.file=C:/recordings/Hinode_90secs.wav" --headless -v
.\bin\jsatdecoder.bat --config examples/core/rtlsdr-dummy.properties --set source.frequency=145000000 --headless
```

On Linux/macOS use `./bin/jsatdecoder.sh` with the same arguments. Existing
properties and source/distribution IDs remain valid. Adapt the recording path
or hardware address before acquisition. `--ui` opens decoder monitoring;
`--store <folder>` records decoded frames alongside configured outputs.

## Run JSatInspector

From the extracted **jsatinspector** directory on Windows:

```text
.\bin\jsatinspector.bat
.\bin\jsatinspector.bat --help
```

On Linux/macOS use `./bin/jsatinspector.sh`. Inspector provides source selection,
source-specific settings, spectrum/waterfall and CF32/CS16 recording. It retains
existing preferences and starts disconnected. A graphical desktop is required
except for `--help` / `-h`.

Select **RTL-SDR via rtl_tcp** to use an RTL-SDR receiver. The default endpoint
is `127.0.0.1:1234`; configure another host/port for a remote server. In CLI
properties use `source.type=rtlsdr`. `source.server.mode=auto` can reuse or launch
a local server after a refused connection; supply `source.server.executable`
when necessary. Inspector's editor uses these keys without the `source.` prefix.
Both archives include the [RTL-SDR guide](../source_rtlsdr/README.md) and
[configuration reference](../core/docs/configuration-reference.md#rtl-sdr-live-source).

Both archives also include the native [HackRF One/Pro source](../source_hackrf/README.md).
Install libhackrf and compatible USB drivers separately; the launchers enable
Java native access for this module. Use `source.type=hackrf` or select HackRF in
Inspector. Native libraries are not required to list sources or use other providers.

Core's `MainLauncher --inspector` selector remains available when the Inspector
JAR is installed, including in the Inspector deployment. To install both apps
in one module path, combine their `lib` contents while keeping a single version
of each JAR. The default deployments keep the applications separate.

## Paths, modules and verification

All arguments are forwarded unchanged. Quote paths containing spaces as usual
for the shell. Scripts locate `lib/` relative to themselves and preserve the
caller's working directory, so relative configuration/input/output paths keep
their existing meaning. Application failures propagate a nonzero exit code.

Launchers use the Java module path and service binding. No `ALL-MODULE-PATH`
option is needed. Provider discovery works with both JPMS registrations and
classpath service resources. Third-party automatic-module filenames must be
preserved. There are no added native dependencies.

`verify` runs the JUnit deployment checks, extracting each selected archive into
a temporary path with spaces, checking its module/dependency graph and isolated
provider consumers (including RTL-SDR on the module path and classpath), and running its launchers
from a different directory. Windows and available POSIX shells are exercised.
Temporary files are cleaned up after the checks, and `-DskipTests` skips them.
The final migration report is in `docs/regression/step-9-final-migration.md`.
RTL-SDR integration results and coverage limits are in
`docs/regression/rtlsdr-integration.md`.

See `docs/README.md`, `docs/core/docs/runtime.md`,
`docs/inspector/docs/jsatinspector.md` and
`docs/core/docs/java-modules.md` in an extracted package for application details.
The `icons` directory contains the corresponding PNG for desktop shortcuts.
