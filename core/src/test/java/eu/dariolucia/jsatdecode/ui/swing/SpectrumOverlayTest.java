package eu.dariolucia.jsatdecode.ui.swing;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Verifies relative-frequency overlay coordinates and clipping. */
class SpectrumOverlayTest {
    @Test void mapsAndClipsRegionsToTheSpectrumAxis() {
        var region = new SpectrumPanel.Region(-250, -150, -210, "#1", false);
        var bounds = SpectrumPanel.regionBounds(region, 1000, 1000, 100);
        assertEquals(SpectrumPanel.LEFT + 250, bounds.x);
        assertEquals(100, bounds.width);
        var edge = SpectrumPanel.regionBounds(new SpectrumPanel.Region(-600, -450, -500, "edge", true), 1000, 1000, 100);
        assertEquals(SpectrumPanel.LEFT, edge.x);
        assertEquals(50, edge.width);
        assertNull(SpectrumPanel.regionBounds(new SpectrumPanel.Region(600, 700, 650, "out", false), 1000, 1000, 100));
        assertNull(SpectrumPanel.regionBounds(region, Double.NaN, 1000, 100));
        assertThrows(IllegalArgumentException.class, () -> new SpectrumPanel.Region(0, 1, 2, "bad", false));
    }
}
