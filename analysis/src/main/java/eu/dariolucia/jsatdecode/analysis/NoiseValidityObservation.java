package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory.Measurement;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Exploratory, bounded noise-model and interference indicators for one window. */
final class NoiseValidityObservation {
    private NoiseValidityObservation() { }

    static List<Measurement> measure(PowerSpectrum.Result spectrum, double bandwidthHz, ChannelData samples, int start, int n) {
        double half=Math.min(bandwidthHz,spectrum.sampleRate())/2;
        int first=-1,last=-1;
        for(int i=0;i<spectrum.size();i++)if(Math.abs(spectrum.frequencyOffset(i))<half) {
            if(first<0)first=i; last=i;
        }
        int count=last-first+1;
        var out=new ArrayList<Measurement>();
        String note="heuristic per-window check; passing does not prove a noise-only reference or rule out co-channel/broadband interference";
        if(first<0 || count<128) {
            out.add(new Measurement("quality.noise.assessed",0,"flag",null,"at least 128 in-band FFT bins required; "+note));
            out.add(new Measurement("quality.snr.assessed",0,"flag",null,"noise model assessment unavailable; "+note));
            return out;
        }
        double[] all=new double[count];double densitySum=0;
        for(int i=0;i<count;i++){all[i]=spectrum.density(first+i);densitySum+=all[i];}
        Arrays.sort(all); double median=(all[(count-1)/2]+all[count/2])/2;
        if(!(median>0) || !Double.isFinite(median)) {
            out.add(new Measurement("quality.noise.assessed",0,"flag",null,"zero or invalid median; "+note));
            out.add(new Measurement("quality.snr.assessed",0,"flag",null,"noise model assessment unavailable; "+note));
            return out;
        }
        double[] sectionMedian=new double[8];
        for(int s=0;s<8;s++) {
            int a=first+s*count/8,b=first+(s+1)*count/8;
            double[] v=new double[b-a];for(int i=a;i<b;i++)v[i-a]=spectrum.density(i);
            Arrays.sort(v);sectionMedian[s]=(v[(v.length-1)/2]+v[v.length/2])/2;
        }
        Arrays.sort(sectionMedian);
        double spread=sectionMedian[1]>0?10*Math.log10(sectionMedian[6]/sectionMedian[1]):100;
        boolean uneven=spread>4;
        String spatial="eight equal in-band sections; 10 log10(second-highest/second-lowest section median), suspect above 4 dB; "+note;
        out.add(new Measurement("quality.noise.assessed",1,"flag",null,spatial));
        out.add(new Measurement("quality.noise.section_spread",spread,"dB",null,spatial));
        out.add(new Measurement("quality.noise.uneven",uneven?1:0,"flag",null,spatial));
        // Independent, separated local peaks; a desired carrier or modulation can make a line.
        double baseline=median/Math.log(2);int lines=0,strongest=-1,second=-1;
        for(int i=first+1;i<last;i++)if(spectrum.density(i)>20*baseline && spectrum.density(i)>spectrum.density(i-1) && spectrum.density(i)>spectrum.density(i+1)) {
            if(strongest<0 || spectrum.density(i)>spectrum.density(strongest)){second=strongest;strongest=i;}
            else if(second<0 || spectrum.density(i)>spectrum.density(second))second=i;
            lines++;
        }
        String lineMethod="local periodogram maxima above 20 times conditional in-band noise density; a desired signal, modulation, leakage or interference can produce lines";
        out.add(new Measurement("quality.interference.strong_lines",lines,"count",null,lineMethod));
        if(strongest>=0)out.add(new Measurement("quality.interference.strongest_offset",spectrum.frequencyOffset(strongest),"Hz",spectrum.sampleRate()/spectrum.size(),lineMethod));
        if(second>=0) {
            out.add(new Measurement("quality.interference.second_offset",spectrum.frequencyOffset(second),"Hz",spectrum.sampleRate()/spectrum.size(),lineMethod));
            out.add(new Measurement("quality.interference.second_to_first",10*Math.log10(spectrum.density(second)/spectrum.density(strongest)),"dB",null,lineMethod));
        }
        int blocks=n/64;double[] blockPower=new double[blocks];
        for(int b=0;b<blocks;b++)for(int j=0;j<64;j++){int k=start+64*b+j;double i=samples.i(k),q=samples.q(k);blockPower[b]+=(i*i+q*q)/64;}
        Arrays.sort(blockPower);double medianPower=blockPower[blocks/2], maxPower=blockPower[blocks-1];
        boolean impulse=blocks>=8 && medianPower>0 && maxPower>8*medianPower;
        String temporal="64-sample mean powers, largest/median above 8; a desired burst, fade or gain change can also trigger it; "+note;
        if(medianPower>0 && maxPower>0)out.add(new Measurement("quality.interference.block_peak_to_median",10*Math.log10(maxPower/medianPower),"dB",null,temporal));
        out.add(new Measurement("quality.interference.possible_impulse",impulse?1:0,"flag",null,temporal));
        double excessRatio=(densitySum-baseline*count)/(baseline*count);
        double contrastThreshold=Math.max(.10,4/Math.sqrt(count));
        boolean resolved=Double.isFinite(excessRatio) && excessRatio>contrastThreshold;
        String contrast="integrated excess/noise greater than max(0.10, 4/sqrt(in-band bins)); empirical low-contrast screen, not a calibrated detection confidence; "+note;
        out.add(new Measurement("quality.snr.assessed",1,"flag",null,note));
        out.add(new Measurement("quality.snr.excess_resolved",resolved?1:0,"flag",null,contrast));
        out.add(new Measurement("quality.snr.suspect",uneven || impulse || !resolved || lines>=2?1:0,"flag",null,
                "flat-noise disagreement, possible impulsive activity, multiple strong lines or low excess contrast; integrated excess also includes any other signals; "+note));
        return out;
    }
}
