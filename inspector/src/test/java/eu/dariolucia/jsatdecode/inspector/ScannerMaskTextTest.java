package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Checks mask text parsing, round-trip and invalid ranges. */
class ScannerMaskTextTest {
    @Test void parsesRelativeIntervalsWithoutHidingThem() {
        var masks = List.of(new FrequencyMask(-100, 100, "DC"), new FrequencyMask(400, 500, "spur, suspect"));
        assertEquals(masks, ScannerMaskText.parse(ScannerMaskText.format(masks)));
        assertEquals(List.of(), ScannerMaskText.parse("  \n"));
        assertThrows(IllegalArgumentException.class, () -> ScannerMaskText.parse("10, 5, invalid"));
        assertThrows(IllegalArgumentException.class, () -> ScannerMaskText.parse("NaN, 5, invalid"));
        assertThrows(IllegalArgumentException.class, () -> ScannerMaskText.parse("1, 2"));
    }
}
