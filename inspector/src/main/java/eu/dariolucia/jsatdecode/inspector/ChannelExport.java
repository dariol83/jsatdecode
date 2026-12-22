package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Explicit CF32 channel export with a separate reproducibility sidecar. */
final class ChannelExport {
    private ChannelExport() { }

    static void write(Path file, SignalScannerFactory.ChannelData data,
                      SignalScannerFactory.ChannelStatus channel, String sourceId) throws IOException {
        if (data.size() == 0) throw new IllegalStateException("No channel samples available");
        Path metadata = file.resolveSibling(file.getFileName() + ".json");
        boolean createdData = false, createdMetadata = false;
        try {
            try (var output = new BufferedOutputStream(Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE))) {
                createdData = true;
                var buffer = ByteBuffer.allocate(65536).order(ByteOrder.LITTLE_ENDIAN);
                for (int n = 0; n < data.size(); n++) {
                    if (buffer.remaining() < 8) { output.write(buffer.array(), 0, buffer.position()); buffer.clear(); }
                    buffer.putFloat(data.i(n)).putFloat(data.q(n));
                }
                output.write(buffer.array(), 0, buffer.position());
            }
            var request = channel.request();
            String json = "{\n"
                    + "  \"schema\": \"jsatdecode.channel-iq.v1\",\n"
                    + "  \"format\": \"CF32_LE_IQ\",\n"
                    + "  \"source_id\": \"" + escape(sourceId) + "\",\n"
                    + "  \"reference_frequency_status\": \"unknown\",\n"
                    + "  \"channel_offset_hz\": " + request.offsetHz() + ",\n"
                    + "  \"passband_hz\": " + request.bandwidthHz() + ",\n"
                    + "  \"sample_rate_hz\": " + data.sampleRate() + ",\n"
                    + "  \"sample_count\": " + data.size() + ",\n"
                    + "  \"first_input_sample\": " + data.firstInputIndex() + ",\n"
                    + "  \"first_emission_timestamp_ns\": " + data.timestampNanos() + ",\n"
                    + "  \"timestamp_status\": \"source_derived_unverified\",\n"
                    + "  \"input_samples_per_output\": " + data.decimation() + ",\n"
                    + "  \"fir_taps\": " + request.taps() + ",\n"
                    + "  \"fir_delay_input_samples\": " + data.delayInputSamples() + ",\n"
                    + "  \"startup_transient_samples\": " + data.transientSamples() + ",\n"
                    + "  \"continuity_generation\": " + data.generation() + ",\n"
                    + "  \"amplitude_units\": \"relative_input_scaling\"\n}\n";
            try (var output = Files.newOutputStream(metadata, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                createdMetadata = true;
                output.write(json.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException e) {
            if (createdMetadata) try { Files.deleteIfExists(metadata); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            if (createdData) try { Files.deleteIfExists(file); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
            else out.append(c);
        }
        return out.toString();
    }
}
