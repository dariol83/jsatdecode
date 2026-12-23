package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import javax.swing.table.AbstractTableModel;
import java.util.List;

/** EDT-owned table of immutable relative-frequency observations. */
final class DiscoveryTableModel extends AbstractTableModel {
    private static final String[] COLUMNS = {"ID", "Offset Hz", "Width Hz", "State", "Excess power", "Flags", "Detected / observed windows", "Observed fraction", "Sampled activity", "Peak / local median dB", "Excess / local median dB", "Gaussian-assumed SNR dB"};
    private List<SignalScannerFactory.Candidate> rows = List.of();
    private List<String> overlaps = List.of();
    private List<String> symmetry = List.of();
    private List<String> parents = List.of();
    private boolean gaussianNoiseAssumed;

    void setGaussianNoiseAssumed(boolean enabled) { gaussianNoiseAssumed = enabled; fireTableDataChanged(); }

    void setCandidates(List<SignalScannerFactory.Candidate> candidates) {
        rows = List.copyOf(candidates);
        overlaps = rows.stream().map(this::overlapping).toList();
        double tolerance = rows.stream().mapToDouble(SignalScannerFactory.Candidate::thresholdWidthHz).min().orElse(0);
        var groups = eu.dariolucia.jsatdecode.api.analysis.SpectralSymmetry.find(rows, tolerance, 64);
        symmetry = rows.stream().map(candidate -> symmetry(candidate, groups)).toList();
        var links = eu.dariolucia.jsatdecode.api.analysis.CandidateRelations.parents(rows, 256);
        parents = rows.stream().map(candidate -> parentLinks(candidate, links)).toList();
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
        return switch (column) { case 0 -> Long.class; case 1, 2, 4, 7, 9, 10, 11 -> Double.class; default -> String.class; };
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
                    + (candidate.suspectMasks().isEmpty() ? "" : " suspect: " + String.join(", ", candidate.suspectMasks()))
                    + (candidate.qualityFlags().isEmpty() ? "" : " " + String.join(", ", candidate.qualityFlags()))
                    + overlaps.get(row) + symmetry.get(row) + parents.get(row);
            case 6 -> candidate.evidence() == null ? "unavailable"
                    : candidate.evidence().detectedWindows() + " / " + candidate.evidence().observedWindows();
            case 7 -> candidate.evidence() == null ? null : candidate.evidence().observedDetectionFraction();
            case 8 -> candidate.evidence() == null ? "unavailable" : switch (candidate.evidence().sampledActivity()) {
                case INSUFFICIENT -> "insufficient";
                case DETECTED_EVERY_WINDOW -> "detected in every window";
                case INTERMITTENT -> "intermittent detections";
            };
            case 9 -> candidate.peakToLocalMedianDb();
            case 10 -> candidate.excessToLocalMedianDb();
            case 11 -> gaussianNoiseAssumed ? candidate.estimatedSnrAssumingGaussianNoiseDb() : null;
            default -> throw new IndexOutOfBoundsException(column);
        };
    }

    private static String parentLinks(SignalScannerFactory.Candidate candidate,
                                      eu.dariolucia.jsatdecode.api.analysis.CandidateRelations.Result result) {
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (var link : result.links()) {
            if (link.parentId() != candidate.id() && link.childId() != candidate.id()) continue;
            if (count < 4) text.append(count == 0 ? " possible parent/child: " : ", ")
                    .append(link.parentId()).append('/').append(link.childId());
            count++;
        }
        if (count > 4) text.append(" (+").append(count - 4).append(" more)");
        if (result.truncated()) text.append(" [parent links truncated]");
        return text.toString();
    }

    private String overlapping(SignalScannerFactory.Candidate candidate) {
        if ("LOST".equals(candidate.status())) return "";
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (var other : rows) {
            if (other.id() == candidate.id() || "LOST".equals(other.status())
                    || candidate.lowerOffsetHz() >= other.upperOffsetHz()
                    || other.lowerOffsetHz() >= candidate.upperOffsetHz()) continue;
            if (count < 4) text.append(count == 0 ? " overlap: " : ", ").append(other.id());
            count++;
        }
        if (count > 4) text.append(" (+").append(count - 4).append(" more)");
        return text.toString();
    }

    private static String symmetry(SignalScannerFactory.Candidate candidate,
                                   eu.dariolucia.jsatdecode.api.analysis.SpectralSymmetry.Result result) {
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (var group : result.groups()) {
            if (group.leftId() != candidate.id() && group.middleId() != candidate.id() && group.rightId() != candidate.id()) continue;
            if (count < 4) text.append(count == 0 ? " possible symmetry: " : ", ")
                    .append(group.leftId()).append('/').append(group.middleId()).append('/').append(group.rightId());
            count++;
        }
        if (count > 4) text.append(" (+").append(count - 4).append(" more)");
        if (result.truncated()) text.append(" [symmetry results truncated]");
        return text.toString();
    }
}
