package eu.dariolucia.jsatdecode.ui.swing;

import eu.dariolucia.jsatdecode.api.monitoring.MonitoringSnapshot;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Color;

/** Compact display of cached receive buffer diagnostics shared by desktop applications. */
public final class RxBufferIndicator extends JLabel {
    /** State derived from a source snapshot; no hardware access is performed. */
    public enum State { UNAVAILABLE, ACTIVE, OBSERVED, ERROR }

    /** Creates an initially unavailable indicator. */
    public RxBufferIndicator() {
        setState(State.UNAVAILABLE);
    }

    /** Derives the indicator state without blocking or accessing Swing. */
    public static State from(MonitoringSnapshot snapshot) {
        var values = snapshot.values();
        if (positive(values.get("source.rx_fifo_overflow.observations")) || positive(values.get("source.reported_overruns")))
            return State.OBSERVED;
        Object state = values.get("source.rx_fifo_overflow.state");
        if ("ACTIVE".equals(state)) return State.ACTIVE;
        if ("ERROR".equals(state)) return State.ERROR;
        return State.UNAVAILABLE;
    }

    private static boolean positive(Object value) {
        return value instanceof Number number && number.longValue() > 0;
    }

    /** Updates this indicator on the Swing event dispatch thread. */
    public void setState(State state) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Swing event dispatch thread required");
        switch (state) {
            case OBSERVED -> {
                setText("RX overflow detected");
                setForeground(new Color(165, 35, 35));
                setToolTipText("A receive FIFO overflow or IIOD overrun was observed in this session; the amount of lost data is unknown.");
            }
            case ACTIVE -> {
                setText("RX overflow: none observed");
                setForeground(new Color(30, 128, 110));
                setToolTipText("Overflow monitoring is active; polling can miss an overflow.");
            }
            case ERROR -> {
                setText("RX overflow: monitor error");
                setForeground(new Color(165, 90, 0));
                setToolTipText("Receive overflow monitoring failed; check the source monitoring details.");
            }
            case UNAVAILABLE -> {
                setText("RX overflow: unavailable");
                setForeground(Color.GRAY);
                setToolTipText("Receive overflow monitoring is disabled or unavailable.");
            }
        }
    }
}
