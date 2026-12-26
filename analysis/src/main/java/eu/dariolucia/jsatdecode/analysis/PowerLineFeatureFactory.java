package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.dsp.fft.ComplexFft;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** N-th-power complex spectral lines, with explicit carrier-frequency ambiguity. */
public final class PowerLineFeatureFactory implements SignalFeatureFactory {
    @Override public Descriptor descriptor() { return new Descriptor("jsatdecode.rf.power-lines", "N-th power lines", "1.1", SPI_VERSION,
            1024,8192,"Power-line tests are CFO-ambiguous, signal-dependent, and do not establish symbol timing or modulation order"); }
    @Override public Analyser create() { return this::analyse; }
    private Result analyse(Input input) {
        var x=input.samples(); int n=Math.min(8192,Integer.highestOneBit(x.size()-x.transientSamples()));
        if(n<1024)return new Result(descriptor().id(),"INSUFFICIENT","Need 1024 valid samples",List.of(),List.of());
        int start=x.size()-n;double power=0;
        for(int i=start;i<x.size();i++)power+=(double)x.i(i)*x.i(i)+(double)x.q(i)*x.q(i);
        double rms=Math.sqrt(power/n);if(!(rms>1e-12))return new Result(descriptor().id(),"INCONCLUSIVE","Power too small",List.of(),List.of());
        var out=new ArrayList<Measurement>(); double spacing=x.sampleRate()/n;
        for(int order:new int[]{2,4,8}) {
            double[] re=new double[n],im=new double[n];
            for(int i=0;i<n;i++){double a=x.i(start+i)/rms,b=x.q(start+i)/rms,r=1,q=0;
                for(int j=0;j<order;j++){double t=r*a-q*b;q=r*b+q*a;r=t;} re[i]=r;im[i]=q;}
            new ComplexFft(n).forward(re,im);double[] powers=new double[n];int peak=0;
            for(int i=0;i<n;i++){powers[i]=re[i]*re[i]+im[i]*im[i];if(powers[i]>powers[peak])peak=i;}
            double total=0; for(double value:powers) total+=value;
            double[] sorted=powers.clone();Arrays.sort(sorted);double floor=sorted[n/2];
            if(!(floor>0) || !(powers[peak]>floor*12) || !Double.isFinite(powers[peak]))continue;
            int signed=peak>=n/2?peak-n:peak;double f=signed*spacing;
            out.add(new Measurement("power"+order+".peak",f,"Hz",spacing,"FFT of normalized complex sample raised to "+order));
            out.add(new Measurement("power"+order+".carrier_residue",f/order,"Hz",spacing/order,
                    "ambiguous modulo sample rate / "+order+"; not an unwrapped carrier estimate"));
            out.add(new Measurement("power"+order+".peak_to_median",10*Math.log10(powers[peak]/floor),"dB",null,"relative spectral peak, not calibrated SNR"));
            if(total>0 && Double.isFinite(total))out.add(new Measurement("power"+order+".peak_fraction",powers[peak]/total,"fraction",null,
                    "largest single FFT bin divided by total transformed power; off-bin leakage reduces the fraction"));
        }
        return new Result(descriptor().id(),out.isEmpty()?"INCONCLUSIVE":"OBSERVED","Power spectra are evidence, not proof of PSK order",out,List.of());
    }
}
