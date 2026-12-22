# Qualification test record

## 2026-12-22: source provider discovery baseline

- Baseline: `01bd496eae1df74f535ba53e947f2cf8c6e12e04`, branch `analyser`; Windows 11 amd64, OpenJDK 25.0.2, Maven 3.10.0.
- Before the fix, `mvn clean verify` and `mvn -pl inspector -am verify` both exited 1 in `FileSourceTest.discovery`: its exact provider set omitted the HackRF provider added to the core test dependencies. Neither command reached Inspector.
- After updating the expected set, `mvn clean verify` and `mvn -pl inspector -am verify` both exited 0. The reactor included provider integration and deployment checks. The HackRF hardware-dependent test was skipped; no live hardware qualification is claimed.
- This verifies the existing build and discovery contract; it does not qualify or implement the proposed signal-analysis framework.
