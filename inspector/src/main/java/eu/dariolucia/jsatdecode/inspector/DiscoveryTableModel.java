package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import javax.swing.table.AbstractTableModel;
import java.util.List;

/** EDT-owned table of immutable relative-frequency observations. */
final class DiscoveryTableModel extends AbstractTableModel {
    private static final String[] COLUMNS = {"ID", "Offset Hz", "Width Hz", "State", "Excess power", "Flags", "Detected / observed windows"};
    private List<SignalScannerFactory.Candidate> rows = List.of();

    void setCandidates(List<SignalScannerFactory.Candidate> candidates) {
        rows = List.copyOf(candidates);
        fireTableDataChanged();
    }
    long idAt(int row) { return rows.get(row).id(); }
    double offsetAt(int row) { return rows.get(row).centerOffsetHz(); }
    int rowForId(long id) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id() == id) return i;
        return -1;
    }
    @Override public int getRowCount() { return rows.size(); }
    @Override public int getColumnCount() { return COLUMNS.length; }
    @Override public String getColumnName(int column) { return COLUMNS[column]; }
    @Override public Class<?> getColumnClass(int column) {
        return switch (column) { case 0 -> Long.class; case 1, 2, 4 -> Double.class; default -> String.class; };
    }
    @Override public Object getValueAt(int row, int column) {
        var candidate = rows.get(row);
        return switch (column) {
            case 0 -> candidate.id();
            case 1 -> candidate.centerOffsetHz();
            case 2 -> candidate.thresholdWidthHz();
            case 3 -> candidate.status();
            case 4 -> candidate.excessPower();
            case 5 -> (candidate.edge() ? "edge " : "") + candidate.method()
                    + (candidate.suspectMasks().isEmpty() ? "" : " suspect: " + String.join(", ", candidate.suspectMasks()));
            case 6 -> candidate.evidence() == null ? "unavailable"
                    : candidate.evidence().detectedWindows() + " / " + candidate.evidence().observedWindows();
            default -> throw new IndexOutOfBoundsException(column);
        };
    }
}
