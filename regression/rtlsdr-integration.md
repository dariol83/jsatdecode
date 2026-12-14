# RTL-SDR build and deployment qualification

Run date: 2026-12-14. Environment: Windows 11 amd64, OpenJDK 25.0.2,
Apache Maven 3.8.6, existing offline Maven cache. All acquisition checks use
local sockets and the repository's Java server fixture; no SDR hardware,
installed rtl_tcp executable or external recordings are required.

## Scope

The root reactor includes `source_rtlsdr`. Core, Inspector and integration
tests include its JAR on their test classpaths. Both deployment profiles include
the provider as a runtime dependency and include its guide in ZIP/tar.gz
archives. The decoder deployment also includes `examples/core/rtlsdr-dummy.properties`.
The provider retains API as its only production dependency; no production
source implementation was changed for this integration.

RTL-SDR conformance checks and packaged deployment checks run through JUnit
and Surefire. JUnit temporary directories clean up managed-process logs and
extracted deployment fixtures. Existing core discovery expectations now include
`rtlsdr`; Inspector checks distinguish live radio properties from file settings.

## Results

Commands below run from the repository root.

| Check | Result |
| --- | --- |
| `mvn -o -B -pl source_rtlsdr -am verify` | Passed; 12 JUnit protocol, IQ, runtime-update, cancellation and managed-process tests. |
| `mvn -o -B verify` | Passed for all 14 reactor projects, including 168 JUnit tests with no failures/errors/skips and the existing executable acceptance suites. |
| Runtime integration | Passed; service discovery selects `rtlsdr`, a local peer supplies CU8 IQ, and the dummy decoder/frame recorder receives the expected samples both with zero offset and with a 512 kHz runtime frequency shift. |
| Inspector configuration | Passed; generic discovery, property parsing, live-change restrictions, rate/frequency metadata and preference round-trip for RTL-SDR. The source-configuration suite contains 8 passing JUnit tests. |
| Packaged deployments | Passed; JSatDecode resolves 10 project modules, Inspector resolves exactly 6 project JARs. RTL-SDR resolves with API alone and is independently discovered on both the module path and classpath. |
| Packaged launchers | Passed; Windows batch and Git POSIX-shell launchers, paths with spaces, caller working directories, source listing including `rtlsdr`, help and error exit codes. |
| Archive inspection | Both ZIPs and tar.gz files include the RTL-SDR JAR, source guide and configuration reference; the decoder archives also include the CLI example. |
| `mvn -o -B -pl deployment -am -Pjsatdecode -DskipTests verify` | Passed; selected decoder profile packages its dependency closure and skips test execution. |
| `mvn -o -B -pl deployment -am -Pjsatinspector -DskipTests verify` | Passed; selected Inspector profile packages its dependency closure and skips test execution. |
| `mvn -o -B -pl source_rtlsdr -am -Prelease -DskipTests package` | Passed; main, source and Javadoc JARs generated. Existing missing Javadoc-tag warnings are nonfatal. |
| Whitespace validation | `git diff --check` passed. |

Build logs are retained under the ignored root `target/` directory, with
`rtlsdr-` prefixes. Surefire reports are in each tested module's
`target/surefire-reports` directory.

## Coverage limits

Release `verify` could not resolve the uncached `maven-gpg-plugin:3.2.8` in
offline mode, even with signing skipped. Release `package` successfully
validated source/Javadoc artifacts. Signing and remote publication were not
performed. The release signing/publication configuration matches the existing
source modules.

No live receiver or native rtl_tcp server was exercised. Tuner-specific gains,
frequency/sample-rate support, bias power and USB-driver behavior require the
hardware qualification described in the [RTL-SDR guide](../source_rtlsdr/README.md).
