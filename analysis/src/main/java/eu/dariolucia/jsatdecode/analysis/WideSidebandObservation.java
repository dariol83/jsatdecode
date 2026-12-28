package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Measurement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Bounded block-smoothed periodogram observations around explicit reference bins. */
final class WideSidebandObservation {
    private WideSidebandObservation() { }
    private record Block(int near,int far,double mean,double excess,double strongest) { }
    private record Region(int first,int last,double power,double centroid,double peak,double inner,double outer,
                          double width90,double peakFraction,boolean edge,int regions) { }

    static List<Measurement> measure(PowerSpectrum.Result spectrum,double bandwidth,Integer peakBin) {
        int n=spectrum.size(),first=-1,last=-1;double half=Math.min(bandwidth,spectrum.sampleRate())/2,spacing=spectrum.sampleRate()/n;
        double[] density=new double[n];int count=0;
        for(int i=0;i<n;i++)if(Math.abs(spectrum.frequencyOffset(i))<half){if(first<0)first=i;last=i;density[count++]=spectrum.density(i);}
        if(count<32)return List.of();
        Arrays.sort(density,0,count);double median=count%2==0?(density[count/2-1]+density[count/2])/2:density[count/2];
        if(!Double.isFinite(median) || median<0)return List.of();
        double noise=median/Math.log(2);int blockBins=Math.max(4,n/512),guard=Math.max(4,blockBins);
        var out=new ArrayList<Measurement>();
        String model="conditional flat-Gaussian in-band median/ln(2) baseline; occupied spectrum, filtering and interference can bias the background; no calibrated SNR";
        out.add(new Measurement("wide_sideband.noise_density",noise,"relative power/Hz",null,model));
        out.add(new Measurement("wide_sideband.block_width",blockBins*spacing,"Hz",spacing,"non-overlapping mean-power frequency blocks; Hann periodogram"));
        out.add(new Measurement("wide_sideband.guard_width",guard*spacing,"Hz",spacing,"bins excluded on each side of the reference to limit carrier leakage"));
        int centre=n/2;
        if(centre>=first && centre<=last)measureReference(spectrum,first,last,centre,blockBins,guard,noise,"center",out);
        if(peakBin!=null && peakBin>=first && peakBin<=last)measureReference(spectrum,first,last,peakBin,blockBins,guard,noise,"peak",out);
        return out;
    }
    private static void measureReference(PowerSpectrum.Result s,int first,int last,int anchor,int blockBins,int guard,double noise,String name,List<Measurement> out) {
        double spacing=s.sampleRate()/s.size(),reference=s.frequencyOffset(anchor),anchorDensity=s.density(anchor);
        String prefix="wide_sideband."+name+".",method=(name.equals("center")?"relative to selected channel centre":"relative to strongest narrow-peak candidate")+
                "; smoothed Hann periodogram, threshold 2.5 times conditional noise or 1e-9 of reference density, minimum two adjacent blocks; other signals or leakage may contribute";
        out.add(new Measurement(prefix+"reference_offset",reference,"Hz",spacing,method));
        double threshold=Math.max(noise*2.5,anchorDensity*1e-9);
        var left=blocks(s,first,last,anchor,-1,blockBins,guard,noise);
        var right=blocks(s,first,last,anchor,1,blockBins,guard,noise);
        Region l=region(s,left,anchor,spacing,threshold),r=region(s,right,anchor,spacing,threshold);
        reportSide(prefix+"left.",left,l,blockBins*spacing,method,out);
        reportSide(prefix+"right.",right,r,blockBins*spacing,method,out);
        if(l!=null && r!=null) {
            double spacingMean=(Math.abs(l.centroid())+Math.abs(r.centroid()))/2;
            out.add(new Measurement(prefix+"pair.mean_offset",spacingMean,"Hz",blockBins*spacing,method+"; centroid spacing, not a symbol rate"));
            out.add(new Measurement(prefix+"pair.offset_asymmetry",Math.abs(Math.abs(l.centroid())-Math.abs(r.centroid())),"Hz",2*blockBins*spacing,method));
            if(l.power()>0 && r.power()>0)out.add(new Measurement(prefix+"pair.left_right_power",10*Math.log10(l.power()/r.power()),"dB",null,
                    method+"; integrated excess power in selected regions, conditional noise subtraction"));
            double carrier=0;int samples=0;for(int i=Math.max(first,anchor-2);i<=Math.min(last,anchor+2);i++){carrier+=s.density(i)*spacing;samples++;}
            carrier-=noise*samples*spacing;
            // Ratios require an actual narrow reference peak, not an arbitrary centre or a broad spectral maximum.
            if(anchor>first && anchor<last && s.density(anchor)>s.density(anchor-1) && s.density(anchor)>s.density(anchor+1)
                    && s.density(anchor)>20*noise && carrier>0 && l.power()+r.power()>0)
                out.add(new Measurement(prefix+"pair.carrier_to_sidebands",10*Math.log10(carrier/(l.power()+r.power())),"dB",null,
                        method+"; five-bin carrier power divided by selected sideband excess power; conditional, uncalibrated"));
        }
    }
    private static List<Block> blocks(PowerSpectrum.Result s,int first,int last,int anchor,int sign,int bins,int guard,double noise) {
        var out=new ArrayList<Block>();
        for(int distance=guard+1;;distance+=bins) {
            int near=anchor+sign*distance,far=anchor+sign*(distance+bins-1);
            if(near<first || near>last || far<first || far>last)break;
            double sum=0,strongest=0;
            for(int j=0;j<bins;j++){double p=s.density(anchor+sign*(distance+j));sum+=p;strongest=Math.max(strongest,p);}
            double mean=sum/bins;out.add(new Block(near,far,mean,Math.max(0,mean-noise),strongest));
        }
        return out;
    }
    private static Region region(PowerSpectrum.Result s,List<Block> blocks,int anchor,double spacing,double threshold) {
        int bestStart=-1,bestEnd=-1,regions=0;double bestPower=0;
        for(int i=0;i<blocks.size();) {
            if(!(blocks.get(i).mean()>threshold)){i++;continue;}
            int start=i;double power=0;
            while(i<blocks.size() && blocks.get(i).mean()>threshold){power+=blocks.get(i).excess();i++;}
            int end=i-1;
            if(end-start+1<2)continue;
            regions++;if(power>bestPower){bestPower=power;bestStart=start;bestEnd=end;}
        }
        if(bestStart<0 || !(bestPower>0))return null;
        double weighted=0,max=-1,peak=0,strongest=0;int low=-1,high=-1;double cumulative=0;
        for(int i=bestStart;i<=bestEnd;i++) {
            var b=blocks.get(i);double offset=((b.near()+b.far())/2.0-anchor)*spacing;
            weighted+=offset*b.excess();if(b.excess()>max){max=b.excess();peak=offset;}strongest=Math.max(strongest,b.strongest());
            cumulative+=b.excess();if(low<0 && cumulative>=bestPower*.05)low=i;if(high<0 && cumulative>=bestPower*.95)high=i;
        }
        var near=blocks.get(bestStart);var far=blocks.get(bestEnd);int count=Math.abs(near.far()-near.near())+1;
        double inner=(near.near()-anchor)*spacing,outer=(far.far()-anchor)*spacing;
        double regionPower=bestPower*count*spacing;
        double peakFraction=Math.min(1,strongest*spacing/regionPower);
        return new Region(bestStart,bestEnd,regionPower,weighted/bestPower,peak,inner,outer,
                (high-low+1)*count*spacing,peakFraction,bestEnd==blocks.size()-1,regions);
    }
    private static void reportSide(String prefix,List<Block> blocks,Region region,double resolution,String method,List<Measurement> out) {
        boolean available=blocks.size()>=2;
        out.add(new Measurement(prefix+"available",available?1:0,"flag",null,method+"; at least two complete blocks are required"));
        if(!available)return;
        out.add(new Measurement(prefix+"detected",region!=null?1:0,"flag",null,method));
        if(region==null)return;
        out.add(new Measurement(prefix+"inner_offset",region.inner(),"Hz",resolution,method));
        out.add(new Measurement(prefix+"outer_offset",region.outer(),"Hz",resolution,method));
        out.add(new Measurement(prefix+"centroid_offset",region.centroid(),"Hz",resolution,method));
        out.add(new Measurement(prefix+"peak_offset",region.peak(),"Hz",resolution,method));
        out.add(new Measurement(prefix+"width_90",region.width90(),"Hz",2*resolution,method+"; 5%–95% cumulative excess, block resolution"));
        out.add(new Measurement(prefix+"excess_power",region.power(),"relative power",null,method+"; selected blocks minus conditional background"));
        out.add(new Measurement(prefix+"peak_bin_fraction",region.peakFraction(),"fraction",null,method+"; largest uncorrected FFT bin divided by selected excess power; high values may indicate a tone"));
        out.add(new Measurement(prefix+"edge_truncated",region.edge()?1:0,"flag",null,method+"; region reaches last complete block and may extend outside the passband"));
        out.add(new Measurement(prefix+"regions",region.regions(),"count",null,method+"; only the strongest contiguous region is characterised"));
    }
}
