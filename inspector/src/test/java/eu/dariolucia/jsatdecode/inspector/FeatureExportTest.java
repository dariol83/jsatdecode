package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FeatureExportTest {
    @Test void exportsProvenanceAndPreservesExistingFiles(@TempDir Path directory) throws Exception {
        var request=new SignalScannerFactory.ChannelRequest(1000,600,4,127,1024);
        var status=new SignalScannerFactory.ChannelStatus(8,request,2000,1024,1024,3,.25);
        var measurement=new SignalFeatureFactory.Measurement("frequency",125,"Hz",2.0,"FFT \"peak\"");
        var result=new SignalFeatureFactory.Result("test","1.0","CANDIDATE","uncertain",List.of(measurement),
                List.of(new SignalFeatureFactory.Hypothesis("PSK","CANDIDATE","not validated")));
        var snapshot=new SignalFeatureFactory.Snapshot(8,3,2000,123,2000,1024,0,63,
                new SignalFeatureFactory.RateSearch(100,300),2,new SignalFeatureFactory.ProviderBudget(1200),List.of(result));
        Path output=directory.resolve("evidence.json");
        FeatureExport.write(output,snapshot,status,"file\"source");
        String json=Files.readString(output);
        assertTrue(json.contains("\"source_id\": \"file\\\"source\""));
        assertTrue(json.contains("\"first_input_sample\": 2000"));
        assertTrue(json.contains("\"sample_count\": 1024"));
        assertTrue(json.contains("\"configuration_revision\": 2"));
        assertTrue(json.contains("\"provider_budget_ms\": 1200"));
        assertTrue(json.contains("\"rate_search_min_hz\": 100.0"));
        assertTrue(json.contains("\"rate_search_max_hz\": 300.0"));
        assertTrue(json.contains("\"version\": \"1.0\""));
        assertTrue(json.contains("FFT \\\"peak\\\""));
        assertThrows(java.nio.file.FileAlreadyExistsException.class,()->FeatureExport.write(output,snapshot,status,"other"));
        assertEquals(json,Files.readString(output));
        var stale=new SignalFeatureFactory.Snapshot(8,2,2000,123,2000,1024,0,63,List.of(result));
        Path rejected=directory.resolve("stale.json");
        assertThrows(IllegalStateException.class,()->FeatureExport.write(rejected,stale,status,"file"));
        assertFalse(Files.exists(rejected));
    }
}
