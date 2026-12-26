package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Narrow spectral peaks and tentative symmetric relationships, relative to channel centre. */
public final class SpectralFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.spectrum", "Carrier and sideband observations", "1.2", SPI_VERSION,
            512,8192,"A narrow spectral peak or symmetric pair does not establish a common transmitter or PM model"); }
    @Override public Analyser create() { return this::analyse; }
    private Result analyse(Input input) {
        var x=input.samples(); int available=x.size()-x.transientSamples(), n=Integer.highestOneBit(available);
        if(n<512)return new Result(descriptor().id(),"INSUFFICIENT","Need 512 valid samples",List.of(),List.of());
        n=Math.min(n,8192); int start=x.size()-n; float[] iq=new float[n*2];
        for(int i=0;i<n;i++){iq[2*i]=x.i(start+i);iq[2*i+1]=x.q(start+i);}
        var psd=new PowerSpectrum(n,WindowFunction.HANN).analyse(new ComplexSampleBlock(iq,n,0,0,x.sampleRate()));
        double[] sorted=new double[n];for(int i=0;i<n;i++)sorted[i]=psd.density(i);Arrays.sort(sorted);
        double floor=sorted[n/2], spacing=x.sampleRate()/n; var peaks=new ArrayList<Integer>();
        for(int i=1;i<n-1;i++)if(psd.density(i)>psd.density(i-1)&&psd.density(i)>psd.density(i+1)
                && psd.density(i)>floor*10 && psd.density(i)>0)peaks.add(i);
        peaks.sort(Comparator.comparingDouble((Integer i)->psd.density(i)).reversed());
        if(peaks.size()>16)peaks.subList(16,peaks.size()).clear();
        var m=new ArrayList<Measurement>();
        m.addAll(FlatNoiseObservation.measure(psd,input.channel().bandwidthHz()));
        if(peaks.isEmpty() || !(floor>0))return new Result(descriptor().id(),"INCONCLUSIVE","No peak exceeds ten times the median spectral density; any noise estimate is conditional on its stated model",m,List.of());
        int carrier=peaks.getFirst();
        m.add(new Measurement("peak.offset",psd.frequencyOffset(carrier),"Hz",spacing,"strongest local FFT peak relative to channel centre"));
        m.add(new Measurement("peak.to_median",10*Math.log10(psd.density(carrier)/floor),"dB",null,"peak density / median; not calibrated SNR"));
        for(int a=1;a<peaks.size();a++) for(int b=a+1;b<peaks.size();b++) {
            int l=Math.min(peaks.get(a),peaks.get(b)),r=Math.max(peaks.get(a),peaks.get(b));
            if(l<carrier && r>carrier && Math.abs((carrier-l)-(r-carrier))<=2){
                double d=(r-l)*spacing/2; m.add(new Measurement("symmetric_pair.spacing",d,"Hz",spacing,
                        "tentative pair around strongest peak; not a symbol rate or proof of common origin"));
                m.add(new Measurement("symmetric_pair.power_ratio",10*Math.log10(psd.density(l)/psd.density(r)),"dB",null,"left/right peak density"));
                m.add(new Measurement("symmetric_pair.left_offset",psd.frequencyOffset(l),"Hz",spacing,"left peak relative to channel centre"));
                m.add(new Measurement("symmetric_pair.right_offset",psd.frequencyOffset(r),"Hz",spacing,"right peak relative to channel centre"));
                // Avoid double-counting bins when the peaks are not resolved.
                if (carrier-l>2 && r-carrier>2) {
                    double centrePower=integratedPeak(psd,carrier,spacing);
                    double leftPower=integratedPeak(psd,l,spacing), rightPower=integratedPeak(psd,r,spacing);
                    if (centrePower>0 && leftPower>0 && rightPower>0)
                        m.add(new Measurement("symmetric_pair.center_to_pair_power",10*Math.log10(centrePower/(leftPower+rightPower)),"dB",null,
                                "three Hann bins per peak; narrow lines only, no noise subtraction; not proof of common origin"));
                }
                m.addAll(SinusoidalPhaseModel.fit(x,start,n,d,spacing));
                return new Result(descriptor().id(),"OBSERVED","Symmetry is not proof of PM; any phase index is conditional on the displayed single-tone model fit",m,List.of());
            }
        }
        return new Result(descriptor().id(),"OBSERVED","Narrow peak is not proof of a residual carrier; modulation index unavailable",m,List.of());
    }
    private static double integratedPeak(PowerSpectrum.Result spectrum, int bin, double spacing) {
        return (spectrum.density(bin-1)+spectrum.density(bin)+spectrum.density(bin+1))*spacing;
    }
}
