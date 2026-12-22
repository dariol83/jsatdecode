package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask;
import java.util.ArrayList;
import java.util.List;

/** Parses the user-visible, bounded list of relative-frequency quality masks. */
final class ScannerMaskText {
    private ScannerMaskText() { }

    static List<FrequencyMask> parse(String text) {
        var masks = new ArrayList<FrequencyMask>();
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            String[] fields = line.split(",", 3);
            if (fields.length != 3) throw new IllegalArgumentException("Use one lower Hz, upper Hz, label mask per line");
            masks.add(new FrequencyMask(Double.parseDouble(fields[0].strip()), Double.parseDouble(fields[1].strip()), fields[2]));
            if (masks.size() > 16) throw new IllegalArgumentException("At most 16 suspect-frequency masks are allowed");
        }
        return List.copyOf(masks);
    }

    static String format(List<FrequencyMask> masks) {
        return masks.stream().map(mask -> mask.lowerHz() + ", " + mask.upperHz() + ", " + mask.label())
                .collect(java.util.stream.Collectors.joining("\n"));
    }
}
