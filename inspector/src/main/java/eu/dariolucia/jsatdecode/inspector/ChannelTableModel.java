package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import javax.swing.table.AbstractTableModel;
import java.util.List;

/** EDT-owned channel status table. */
final class ChannelTableModel extends AbstractTableModel {
    private static final String[] COLUMNS = {"ID", "Offset Hz", "Passband Hz", "Rate Hz", "Samples", "Power", "State", "Sampled occupancy", "Candidate", "Hold windows"};
    private List<SignalScannerFactory.ChannelStatus> rows = List.of();
    void setChannels(List<SignalScannerFactory.ChannelStatus> channels) { rows = List.copyOf(channels); fireTableDataChanged(); }
    long idAt(int row) { return rows.get(row).id(); }
    int rowForId(long id) { for (int i = 0; i < rows.size(); i++) if (rows.get(i).id() == id) return i; return -1; }
    @Override public int getRowCount() { return rows.size(); }
    @Override public int getColumnCount() { return COLUMNS.length; }
    @Override public String getColumnName(int column) { return COLUMNS[column]; }
    @Override public Class<?> getColumnClass(int column) {
        return switch (column) { case 0, 8 -> Long.class; case 4, 9 -> Integer.class; case 6 -> String.class; default -> Double.class; };
    }
    @Override public Object getValueAt(int row, int column) {
        var channel = rows.get(row);
        return switch (column) {
            case 0 -> channel.id(); case 1 -> channel.request().offsetHz(); case 2 -> channel.request().bandwidthHz();
            case 3 -> channel.sampleRate(); case 4 -> channel.retainedSamples(); case 5 -> channel.latestMeanPower();
            case 6 -> channel.validSamples() == 0 || channel.latestMeanPower() == 0 ? "WAITING_FOR_EVIDENCE" : "MONITORING";
            case 7 -> channel.sampledOccupancy();
            case 8 -> channel.candidateId() == 0 ? null : channel.candidateId();
            case 9 -> channel.candidateId() == 0 ? null : channel.holdWindows();
            default -> throw new IndexOutOfBoundsException(column);
        };
    }
}
