package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.ui.swing.SpectrumPanel;
import java.util.ArrayList;
import java.util.List;

/** Frequency overlays from the selected feature snapshot; not a synchronous FFT frame. */
final class ChannelEvidenceRegions {
    private ChannelEvidenceRegions() { }
    static List<SpectrumPanel.Region> of(SignalFeatureFactory.Snapshot snapshot) {
        if(snapshot==null)return List.of();
        var out=new ArrayList<SpectrumPanel.Region>();
        for(var result:snapshot.results()) {
            if(!result.providerId().equals("jsatdecode.rf.spectrum") || result.status().equals("SKIPPED") || result.status().equals("UNAVAILABLE"))continue;
            Double peak=value(result,"peak.offset");
            int n=Math.min(8192,Integer.highestOneBit(snapshot.sampleCount()-snapshot.transientSamples()));
            double res=n>0?snapshot.sampleRate()/n:0;
            if(peak!=null && res>0)out.add(new SpectrumPanel.Region(peak-res/2,peak+res/2,peak,"Peak s"+snapshot.firstInputIndex(),false));
            int peakSides=sideCount(result,"peak"),centerSides=sideCount(result,"center");
            String anchor=value(result,"wide_sideband.peak.pair.carrier_to_sidebands")!=null || peakSides>centerSides?"peak":"center";
            String prefix="wide_sideband."+anchor+".";Double reference=value(result,prefix+"reference_offset");
            if(reference==null)break;
            for(String side:new String[]{"left","right"}) {
                Double inner=value(result,prefix+side+".inner_offset"),outer=value(result,prefix+side+".outer_offset"),centroid=value(result,prefix+side+".centroid_offset");
                if(inner==null || outer==null || centroid==null)continue;
                double low=reference+Math.min(inner,outer),high=reference+Math.max(inner,outer),center=reference+centroid;
                if(low<high && center>=low && center<=high)
                    out.add(new SpectrumPanel.Region(low,high,center,side+" s"+snapshot.firstInputIndex(),Double.valueOf(1).equals(value(result,prefix+side+".edge_truncated"))));
            }
            break;
        }
        return List.copyOf(out);
    }
    private static Double value(SignalFeatureFactory.Result r,String id){for(var m:r.measurements())if(m.id().equals(id))return m.value();return null;}
    private static int sideCount(SignalFeatureFactory.Result r,String anchor) {
        int count=0;for(String side:new String[]{"left","right"})if(Double.valueOf(1).equals(value(r,"wide_sideband."+anchor+"."+side+".detected")))count++;return count;
    }

}
