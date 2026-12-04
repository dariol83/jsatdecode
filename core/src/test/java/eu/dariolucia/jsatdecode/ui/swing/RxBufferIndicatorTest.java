package eu.dariolucia.jsatdecode.ui.swing;

import eu.dariolucia.jsatdecode.api.monitoring.MonitoringSnapshot;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Tests cached receive-buffer state interpretation and Swing presentation without a display. */
class RxBufferIndicatorTest {
    @Test
    void distinguishesObservedActiveAndUnavailableStates() {
        assertEquals(RxBufferIndicator.State.UNAVAILABLE, state(Map.of()));
        assertEquals(RxBufferIndicator.State.UNAVAILABLE, state(Map.of("source.rx_fifo_overflow.state", "DISABLED")));
        assertEquals(RxBufferIndicator.State.UNAVAILABLE, state(Map.of("source.rx_fifo_overflow.state", "UNAVAILABLE")));
        assertEquals(RxBufferIndicator.State.ACTIVE, state(Map.of("source.rx_fifo_overflow.state", "ACTIVE", "source.rx_fifo_overflow.observations", 0L)));
        assertEquals(RxBufferIndicator.State.ERROR, state(Map.of("source.rx_fifo_overflow.state", "ERROR")));
        assertEquals(RxBufferIndicator.State.OBSERVED, state(Map.of("source.rx_fifo_overflow.state", "ERROR", "source.rx_fifo_overflow.observations", 1L)));
        assertEquals(RxBufferIndicator.State.OBSERVED, state(Map.of("source.reported_overruns", 1L)));
    }

    @Test
    void presentsStateOnEdt() throws Exception {
        AtomicReference<RxBufferIndicator> indicator = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            var label = new RxBufferIndicator();
            indicator.set(label);
            label.setState(RxBufferIndicator.State.OBSERVED);
            assertEquals("RX overflow detected", label.getText());
            assertTrue(label.getToolTipText().contains("unknown"));
            label.setState(RxBufferIndicator.State.ACTIVE);
            assertTrue(label.getToolTipText().contains("miss"));
        });
        assertThrows(IllegalStateException.class, () -> indicator.get().setState(RxBufferIndicator.State.ERROR));
    }

    private static RxBufferIndicator.State state(Map<String, Object> values) {
        return RxBufferIndicator.from(new MonitoringSnapshot(0, values));
    }
}
