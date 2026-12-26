package eu.dariolucia.jsatdecode.ui.swing;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Verifies relative-frequency overlay coordinates and clipping. */
class SpectrumOverlayTest {
    @Test void requestedFrequencySpanChangesAxisWithoutChangingFftMetadata() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            var settings = new SpectrumSettings(1024, eu.dariolucia.jsatdecode.dsp.fft.WindowFunction.HANN,
                    4, 4, 1, -160, 20, 1024, Double.NaN);
            var frame = new SpectrumFrame("test", SpectrumFrame.State.READY, settings, 64000, 1_000_000, true, 0, new double[1024]);
            var panel = new SpectrumPanel("test", settings, ignored -> { });
            panel.setSize(400, 200); panel.apply(frame);
            int right = 400 - SpectrumPanel.RIGHT;
            var event = new java.awt.event.MouseEvent(panel, java.awt.event.MouseEvent.MOUSE_MOVED, 0, 0, right, 50, 0, false);
            assertTrue(panel.getToolTipText(event).contains("+32.000 kHz"));
            panel.setFrequencySpan(20000);
            assertTrue(panel.getToolTipText(event).contains("+10.000 kHz"));
            assertEquals(64000, frame.sampleRate());
            assertEquals(1024, frame.fftSize());
            panel.setFrequencySpan(Double.NaN);
            assertTrue(panel.getToolTipText(event).contains("+32.000 kHz"));
        });
    }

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
