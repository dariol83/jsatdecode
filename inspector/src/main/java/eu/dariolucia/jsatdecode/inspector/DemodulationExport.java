package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Configuration;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Output;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Explicit non-overwriting export of tentative symbols and raw soft decisions. */
final class DemodulationExport {
    private DemodulationExport() { }
    static void write(Path path,long channelId,Configuration cfg,Output output) throws IOException {
        write(path,channelId,cfg,output,true,null);
    }
    static void write(Path path,long channelId,Configuration cfg,Output output,boolean assisted) throws IOException {
        write(path,channelId,cfg,output,assisted,null);
    }
    static void write(Path path,long channelId,Configuration cfg,Output output,boolean assisted,Long trialId) throws IOException {
        write(path,channelId,cfg,output,assisted,trialId,java.util.Map.of());
    }
    static void write(Path path,long channelId,Configuration cfg,Output output,boolean assisted,Long trialId,java.util.Map<String,Double> parameters) throws IOException {
        parameters=java.util.Map.copyOf(parameters);
        if(parameters.size()>16 || parameters.entrySet().stream().anyMatch(e->!e.getKey().matches("[a-z][a-z0-9_]{0,47}") || !Double.isFinite(e.getValue())))
            throw new IllegalArgumentException("Invalid provider parameters");
        if(channelId<1 || cfg.family()!=output.family())throw new IllegalArgumentException("Trial metadata mismatch");
        var b=new StringBuilder("{\n\"schema\":\"jsatdecode.demodulation.v1\",\n\"assisted\":").append(assisted).append(",\n\"provider\":").append(q(output.providerId()))
                .append(",\n\"trial_id\":").append(trialId==null?"null":trialId).append(",\n\"parameter_origin\":").append(q(assisted?"user_supplied":"automatic_proposal")).append(",\n\"family\":").append(q(cfg.family().name())).append(",\n\"status\":").append(q(output.status()))
                .append(",\n\"channel_id\":").append(channelId).append(",\n\"generation\":").append(output.generation())
                .append(",\n\"sample_rate_hz\":").append(cfg.sampleRate()).append(",\n\"symbol_rate_hz\":").append(cfg.symbolRate())
                .append(",\n\"carrier_offset_hz\":").append(cfg.carrierOffsetHz()).append(",\n\"phase_radians\":").append(cfg.phaseRadians())
                .append(",\n\"timing_offset_samples\":").append(cfg.timingOffsetSamples()).append(",\n\"amplitude\":").append(cfg.amplitude())
                .append(",\n\"ook_threshold\":").append(cfg.ookThreshold()).append(",\n\"filter_delay_input_samples\":").append(output.filterDelayInputSamples())
                .append(",\n\"input_samples_per_channel_sample\":").append(output.inputSamplesPerChannelSample())
                .append(",\n\"explanation\":").append(q(output.explanation()))
                .append(",\n\"provider_parameters\":{");
        boolean firstParameter=true;
        for(var entry:new java.util.TreeMap<>(parameters).entrySet()){
            if(!firstParameter)b.append(',');firstParameter=false;b.append(q(entry.getKey())).append(':').append(entry.getValue());
        }
        b.append("}")
                .append(",\n\"soft_convention\":\"uncalibrated signed metric; positive favours bit 0; mapping is provider-specific, see explanation\",\n\"symbol_count\":").append(output.symbols().size())
                .append(",\n\"bit_count\":").append(output.symbols().stream().mapToInt(s->s.softMetrics().size()).sum())
                .append(",\n\"symbols\":[");
        boolean first=true;
        for(var s:output.symbols()) {
            if(!first)b.append(',');first=false;
            b.append("{\"input_index\":").append(s.inputSampleIndex()).append(",\"fractional_input_samples\":").append(s.fractionalInputSamples())
                    .append(",\"i\":").append(s.i()).append(",\"q\":").append(s.q()).append(",\"soft0\":").append(s.soft0())
                    .append(",\"bit0\":").append(s.soft0()>=0?0:1).append(",\"soft1\":").append(s.soft1()==null?"null":s.soft1())
                    .append(",\"bit1\":").append(s.soft1()==null?"null":s.soft1()>=0?"0":"1")
                    .append(",\"soft2\":").append(s.soft2()==null?"null":s.soft2()).append(",\"bit2\":").append(s.soft2()==null?"null":s.soft2()>=0?"0":"1")
                    .append(",\"soft3\":").append(s.soft3()==null?"null":s.soft3()).append(",\"bit3\":").append(s.soft3()==null?"null":s.soft3()>=0?"0":"1")
                    .append(",\"soft_metrics\":[");
            for(int i=0;i<s.softMetrics().size();i++){if(i>0)b.append(',');b.append(s.softMetrics().get(i));}
            b.append("],\"hard_bits\":[");
            for(int i=0;i<s.softMetrics().size();i++){if(i>0)b.append(',');b.append(s.softMetrics().get(i)>=0?0:1);}b.append("]}");
        }
        b.append("]\n}\n");boolean created=false;
        try(var stream=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){created=true;stream.write(b.toString().getBytes(StandardCharsets.UTF_8));}
        catch(IOException | RuntimeException e){if(created)try{Files.deleteIfExists(path);}catch(IOException cleanup){e.addSuppressed(cleanup);}throw e;}
    }
    private static String q(String v){var b=new StringBuilder("\"");for(int i=0;i<v.length();i++){char c=v.charAt(i);if(c=='"'||c=='\\')b.append('\\').append(c);else if(c<32)b.append(String.format(java.util.Locale.ROOT,"\\u%04x",(int)c));else b.append(c);}return b.append('"').toString();}
}
