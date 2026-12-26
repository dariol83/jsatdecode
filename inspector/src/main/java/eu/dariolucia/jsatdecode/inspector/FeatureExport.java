package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Deterministic, non-overwriting export of one bounded feature observation. */
final class FeatureExport {
    private FeatureExport() { }
    static void write(Path file, SignalFeatureFactory.Snapshot snapshot,
                      SignalScannerFactory.ChannelStatus channel, String sourceId) throws IOException {
        if(snapshot.channelId()!=channel.id() || snapshot.generation()!=channel.generation())
            throw new IllegalStateException("Feature window no longer matches channel generation");
        var c=channel.request(); var b=new StringBuilder();
        b.append("{\n  \"schema\": \"jsatdecode.rf-evidence.v1\",\n  \"source_id\": ").append(q(sourceId))
                .append(",\n  \"reference_frequency_status\": \"unknown\",\n  \"channel_id\": ").append(snapshot.channelId())
                .append(",\n  \"generation\": ").append(snapshot.generation())
                .append(",\n  \"configuration_revision\": ").append(snapshot.configurationRevision())
                .append(",\n  \"provider_budget_ms\": ").append(snapshot.providerBudget().milliseconds())
                .append(",\n  \"rate_search_min_hz\": ").append(snapshot.rateSearch().minimumHz())
                .append(",\n  \"rate_search_max_hz\": ").append(snapshot.rateSearch().maximumHz())
                .append(",\n  \"first_input_sample\": ").append(snapshot.firstInputIndex())
                .append(",\n  \"first_timestamp_ns\": ").append(snapshot.timestampNanos()).append(",\n  \"sample_rate_hz\": ").append(snapshot.sampleRate())
                .append(",\n  \"sample_count\": ").append(snapshot.sampleCount())
                .append(",\n  \"transient_samples\": ").append(snapshot.transientSamples())
                .append(",\n  \"fir_delay_input_samples\": ").append(snapshot.delayInputSamples())
                .append(",\n  \"channel_offset_hz\": ").append(c.offsetHz())
                .append(",\n  \"passband_hz\": ").append(c.bandwidthHz()).append(",\n  \"decimation\": ").append(c.decimation())
                .append(",\n  \"filter_taps\": ").append(c.taps()).append(",\n  \"results\": [");
        boolean first=true;
        for(var r:snapshot.results()) {
            if(!first)b.append(',');first=false;
            b.append("\n    {\"provider\": ").append(q(r.providerId())).append(", \"version\": ").append(q(r.providerVersion()))
                    .append(", \"status\": ").append(q(r.status())).append(", \"explanation\": ").append(q(r.explanation())).append(", \"measurements\": [");
            boolean fm=true;
            for(var m:r.measurements()) { if(!fm)b.append(',');fm=false;
                b.append("{\"id\": ").append(q(m.id())).append(", \"value\": ").append(m.value()).append(", \"unit\": ").append(q(m.unit()))
                        .append(", \"uncertainty\": ").append(m.uncertainty()==null?"null":m.uncertainty()).append(", \"method\": ").append(q(m.method())).append('}'); }
            b.append("], \"hypotheses\": ["); boolean fh=true;
            for(var h:r.hypotheses()){if(!fh)b.append(',');fh=false;b.append("{\"family\": ").append(q(h.family())).append(", \"status\": ").append(q(h.status())).append(", \"explanation\": ").append(q(h.explanation())).append('}');}
            b.append("]}");
        }
        b.append("\n  ]\n}\n");
        boolean created = false;
        try (var output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            created = true;
            output.write(b.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            if (created) try { Files.deleteIfExists(file); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }
    private static String q(String value) {
        var b=new StringBuilder("\"");
        for(int i=0;i<value.length();i++){char c=value.charAt(i);if(c=='"'||c=='\\')b.append('\\').append(c);
            else if(c<0x20)b.append(String.format(java.util.Locale.ROOT,"\\u%04x",(int)c));else b.append(c);}
        return b.append('"').toString();
    }
}
