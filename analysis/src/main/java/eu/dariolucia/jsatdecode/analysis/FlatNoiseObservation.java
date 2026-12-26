package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Measurement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A conditional, uncalibrated periodogram estimate; never verifies the noise model. */
final class FlatNoiseObservation {
    private FlatNoiseObservation() { }

    static List<Measurement> measure(PowerSpectrum.Result spectrum, double bandwidthHz) {
        double spacing=spectrum.sampleRate()/spectrum.size();
        double half=Math.min(bandwidthHz,spectrum.sampleRate())/2;
        double[] density=new double[spectrum.size()]; int count=0; double total=0;
        for(int i=0;i<spectrum.size();i++) if(Math.abs(spectrum.frequencyOffset(i))<half) {
            double value=spectrum.density(i); density[count++]=value;total+=value*spacing;
        }
        if(count<32 || !Double.isFinite(total)) return List.of();
        Arrays.sort(density,0,count);
        double median=count%2==0?(density[count/2-1]+density[count/2])/2:density[count/2];
        // A complex Gaussian noise periodogram bin is exponentially distributed;
        // its median is ln(2) times its mean. Occupied bins bias this estimate.
        double noiseDensity=median/Math.log(2), noisePower=noiseDensity*count*spacing;
        if(!(noisePower>0) || !Double.isFinite(noisePower))return List.of();
        String method="conditional on flat complex Gaussian noise and a noise-dominated median in the selected channel band; model not verified, filtering/interference/occupancy can bias it";
        var out=new ArrayList<Measurement>();
        out.add(new Measurement("noise.flat_gaussian.density",noiseDensity,"relative power/Hz",null,method));
        out.add(new Measurement("noise.flat_gaussian.band_power",noisePower,"relative power",null,method));
        out.add(new Measurement("noise.flat_gaussian.observed_band_power",total,"relative power",null,
                "integrated Hann periodogram within requested passband; relative units, including noise and interference"));
        double excess=total-noisePower;
        // Positive excess is only a model-dependent observation; no noise-only
        // false-alarm guarantee or calibrated confidence is implied.
        if(excess>0 && Double.isFinite(excess)) {
            out.add(new Measurement("noise.flat_gaussian.excess_power",excess,"relative power",null,method));
            out.add(new Measurement("snr.if_flat_gaussian",10*Math.log10(excess/noisePower),"dB",null,
                    method+"; positive excess divided by model noise, not validated SNR or calibrated hardware measurement"));
        }
        return List.copyOf(out);
    }
}
