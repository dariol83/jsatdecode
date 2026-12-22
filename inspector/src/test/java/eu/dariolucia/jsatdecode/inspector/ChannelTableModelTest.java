package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks numeric channel columns and stable identity lookup. */
class ChannelTableModelTest {
    @Test void exposesChannelValuesAndIdentity() {
        var model = new ChannelTableModel();
        var request = new SignalScannerFactory.ChannelRequest(-1000, 600, 4, 127, 128);
        model.setChannels(List.of(new SignalScannerFactory.ChannelStatus(8, request, 2000, 128, 128, 1, 0.25)));
        assertEquals(Long.class, model.getColumnClass(0));
        assertEquals(Double.class, model.getColumnClass(1));
        assertEquals(-1000.0, model.getValueAt(0, 1));
        assertEquals(8, model.idAt(0));
        assertEquals(0, model.rowForId(8));
    }

    @Test void silentSamplesRemainWaitingForEvidence() {
        var model = new ChannelTableModel();
        var request = new SignalScannerFactory.ChannelRequest(0, 600, 4, 127, 128);
        model.setChannels(List.of(new SignalScannerFactory.ChannelStatus(8, request, 2000, 128, 128, 1, 0)));
        assertEquals("WAITING_FOR_EVIDENCE", model.getValueAt(0, 6));
    }
}
