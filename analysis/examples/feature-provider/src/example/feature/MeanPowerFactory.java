package example.feature;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;

/** Independent API-only example, deliberately providing no classification. */
public final class MeanPowerFactory implements SignalFeatureFactory {
    public Descriptor descriptor() { return new Descriptor("example.mean-power", "Mean power example", "1", SPI_VERSION,
            128,8192,"Relative power only; no modulation identification"); }
    public Analyser create() { return input -> {
        var x=input.samples(); double power=0; int start=x.transientSamples(), n=x.size()-start;
        if(n<128)return new Result("example.mean-power","INSUFFICIENT","Need 128 valid samples",List.of(),List.of());
        for(int i=start;i<x.size();i++)power+=(double)x.i(i)*x.i(i)+(double)x.q(i)*x.q(i);
        return new Result("example.mean-power","OBSERVED","No calibration implied",
                List.of(new Measurement("power",power/n,"relative power",null,"mean complex power")),List.of());
    }; }
}
