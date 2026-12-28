package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.Locale;

/** Presents same-window broad-region observations without assuming a common transmitter. */
final class WideSidebandSummary {
    private WideSidebandSummary() { }

    static String format(SignalFeatureFactory.Snapshot snapshot) {
        if(snapshot==null)return "Wide sidebands: waiting for analysis\n";
        for(var result:snapshot.results()) {
            if(!result.providerId().equals("jsatdecode.rf.spectrum") || result.status().equals("SKIPPED") || result.status().equals("UNAVAILABLE"))continue;
            var text=new StringBuilder("Wide sideband regions (relative offsets; sample ").append(snapshot.firstInputIndex()).append(")\n");
            boolean found=appendReference(text,result,"center","Channel centre");
            found=appendReference(text,result,"peak","Strongest peak candidate") || found;
            if(!found)text.append(value(result,"wide_sideband.center.reference_offset")==null
                    ? "Not enough in-band spectrum to characterise broad regions.\n" : "No broad region detected in this window.\n");
            text.append("Relative power; noise and independent signals can affect these observations.\n");
            return text.toString();
        }
        return "Wide sidebands: spectrum observations unavailable\n";
    }
    private static boolean appendReference(StringBuilder text,SignalFeatureFactory.Result result,String reference,String label) {
        String p="wide_sideband."+reference+".";Double offset=value(result,p+"reference_offset");
        if(offset==null)return false;
        var details=new StringBuilder();
        for(String side:new String[]{"left","right"}) {
            if(!Double.valueOf(1).equals(value(result,p+side+".detected")))continue;
            Double centroid=value(result,p+side+".centroid_offset"),width=value(result,p+side+".width_90");
            if(centroid==null || width==null)continue;
            details.append(String.format(Locale.ROOT," %s centroid %+.0f Hz, 90%% width %.0f Hz",side,centroid,width));
            if(Double.valueOf(1).equals(value(result,p+side+".edge_truncated")))details.append(" (passband edge)");
            details.append(';');
        }
        if(details.isEmpty())return false;
        text.append(String.format(Locale.ROOT,"%s (%+.0f Hz):",label,offset)).append(details);
        Double balance=value(result,p+"pair.left_right_power"),ratio=value(result,p+"pair.carrier_to_sidebands");
        if(balance!=null)text.append(String.format(Locale.ROOT," left/right %+.1f dB;",balance));
        if(ratio!=null)text.append(String.format(Locale.ROOT," carrier/sidebands %+.1f dB;",ratio));
        text.append('\n');return true;
    }
    private static Double value(SignalFeatureFactory.Result result,String id) {
        for(var m:result.measurements())if(m.id().equals(id))return m.value();
        return null;
    }
}
