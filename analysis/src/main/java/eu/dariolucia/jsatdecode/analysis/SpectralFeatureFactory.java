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
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.spectrum", "Carrier and sideband observations", "1.6", SPI_VERSION,
            512,8192,"A narrow spectral peak or symmetric pair does not establish a common transmitter or PM model"); }
    @Override public Analyser create() { return this::analyse; }
    private Result analyse(Input input) {
        var x=input.samples(); int available=x.size()-x.transientSamples(), n=Integer.highestOneBit(available);
        if(n<512)return new Result(descriptor().id(),"INSUFFICIENT","Need 512 valid samples",List.of(),List.of());
        n=Math.min(n,8192); int start=x.size()-n; float[] iq=new float[n*2];
        for(int i=0;i<n;i++){iq[2*i]=x.i(start+i);iq[2*i+1]=x.q(start+i);}
        var psd=new PowerSpectrum(n,WindowFunction.HANN).analyse(new ComplexSampleBlock(iq,n,0,0,x.sampleRate()));
        double half=Math.min(input.channel().bandwidthHz(),x.sampleRate())/2;
        double[] sorted=new double[n];int bandBins=0;
        for(int i=0;i<n;i++)if(Math.abs(psd.frequencyOffset(i))<half)sorted[bandBins++]=psd.density(i);
        Arrays.sort(sorted,0,bandBins);
        double floor=bandBins==0?0:sorted[bandBins/2], spacing=x.sampleRate()/n; var peaks=new ArrayList<Integer>();
        for(int i=1;i<n-1;i++)if(Math.abs(psd.frequencyOffset(i))<half && psd.density(i)>psd.density(i-1)&&psd.density(i)>psd.density(i+1)
                && psd.density(i)>floor*10 && psd.density(i)>0)peaks.add(i);
        peaks.sort(Comparator.comparingDouble((Integer i)->psd.density(i)).reversed());
        if(peaks.size()>16)peaks.subList(16,peaks.size()).clear();
        var m=new ArrayList<Measurement>();
        m.addAll(FlatNoiseObservation.measure(psd,input.channel().bandwidthHz()));
        m.addAll(NoiseValidityObservation.measure(psd,input.channel().bandwidthHz(),x,start,n));
        addBandEnergyShape(psd,input.channel().bandwidthHz(),m);
        addCentredPair(psd,peaks,spacing,m);
        m.addAll(WideSidebandObservation.measure(psd,input.channel().bandwidthHz(),peaks.isEmpty()?null:peaks.getFirst()));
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
    private static void addCentredPair(PowerSpectrum.Result spectrum,List<Integer> peaks,double spacing,List<Measurement> out) {
        int centre=spectrum.size()/2,left=-1,right=-1;double best=0;
        for(int a=0;a<peaks.size();a++)for(int b=a+1;b<peaks.size();b++) {
            int l=Math.min(peaks.get(a),peaks.get(b)),r=Math.max(peaks.get(a),peaks.get(b));
            if(l>=centre-2 || r<=centre+2 || Math.abs((centre-l)-(r-centre))>2)continue;
            double score=Math.min(spectrum.density(l),spectrum.density(r));
            if(score>best){best=score;left=l;right=r;}
        }
        if(left<0)return;
        String method="symmetric peaks around channel centre; may be unrelated carriers or interference, not proof of suppressed carrier";
        out.add(new Measurement("centred_pair.left_offset",spectrum.frequencyOffset(left),"Hz",spacing,method));
        out.add(new Measurement("centred_pair.right_offset",spectrum.frequencyOffset(right),"Hz",spacing,method));
        out.add(new Measurement("centred_pair.spacing",(spectrum.frequencyOffset(right)-spectrum.frequencyOffset(left))/2,"Hz",spacing,method));
        double pair=integratedPeak(spectrum,left,spacing)+integratedPeak(spectrum,right,spacing);
        double centrePower=integratedPeak(spectrum,centre,spacing);
        if(pair>0 && centrePower>0)out.add(new Measurement("centred_pair.centre_to_pair_power",10*Math.log10(centrePower/pair),"dB",null,
                "three Hann bins per peak and centre; no noise subtraction; "+method));
    }
    private static void addBandEnergyShape(PowerSpectrum.Result spectrum,double bandwidth,List<Measurement> out) {
        double half=Math.min(bandwidth,spectrum.sampleRate())/2, total=0;
        int first=-1,last=-1;
        for(int i=0;i<spectrum.size();i++)if(Math.abs(spectrum.frequencyOffset(i))<half) {
            if(first<0)first=i;last=i;total+=spectrum.density(i);
        }
        if(first<0 || !(total>0) || !Double.isFinite(total))return;
        double sum=0;int low=-1,high=-1;
        for(int i=first;i<=last;i++) {sum+=spectrum.density(i);if(low<0 && sum>=.05*total)low=i;if(sum>=.95*total){high=i;break;}}
        if(low<0 || high<0)return;
        double resolution=spectrum.sampleRate()/spectrum.size();
        String method="5% and 95% cumulative in-band Hann-periodogram power; includes noise and interference, not exact occupied bandwidth or symbol rate";
        out.add(new Measurement("spectral_energy.p05_offset",spectrum.frequencyOffset(low),"Hz",resolution,method));
        out.add(new Measurement("spectral_energy.p95_offset",spectrum.frequencyOffset(high),"Hz",resolution,method));
        out.add(new Measurement("spectral_energy.central_90_width",spectrum.frequencyOffset(high)-spectrum.frequencyOffset(low),"Hz",2*resolution,method));
    }
}
