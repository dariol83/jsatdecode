package eu.dariolucia.jsatdecode.source.hackrf;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class HackrfSourceTest {
    @Test void configurationAndDiscovery() { HackrfChecks.configuration(); }
    @Test void nativeAbiMock() throws Exception {
        String library = System.getProperty("hackrf.test.library");
        Assumptions.assumeTrue(library != null, "Build the POSIX test double and set -Dhackrf.test.library");
        HackrfChecks.nativeChecks(library);
    }
}
