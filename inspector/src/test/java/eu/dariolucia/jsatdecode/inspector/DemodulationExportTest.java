package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class DemodulationExportTest {
    @TempDir java.nio.file.Path dir;
    @Test void exportsProvenanceAndSoftSignWithoutOverwriting() throws Exception {
        var cfg=new Configuration(Family.QPSK,8192,512,128,.31,8,1,.5);
        var out=new Output("test\"provider",Family.QPSK,"TENTATIVE","test",3,7,4,true,List.of(new Symbol(123,.5,.7,-.7,.7,-.7)));
        var file=dir.resolve("trial.json");DemodulationExport.write(file,9,cfg,out);String text=Files.readString(file);
        assertTrue(text.contains("test\\\"provider"));assertTrue(text.contains("\"input_index\":123"));
        assertTrue(text.contains("\"fractional_input_samples\":0.5"));assertTrue(text.contains("\"soft1\":-0.7"));
        assertTrue(text.contains("\"bit0\":0"));assertTrue(text.contains("\"bit1\":1"));assertTrue(text.contains("\"bit_count\":2"));
        assertTrue(text.contains("\"input_samples_per_channel_sample\":4"));
        assertThrows(java.nio.file.FileAlreadyExistsException.class,()->DemodulationExport.write(file,9,cfg,out));assertEquals(text,Files.readString(file));
    }
    @Test void exportsAllMetricsForExternalHigherOrderProvider() throws Exception {
        var cfg=new Configuration(Family.QAM64,8192,512,0,0,8,1,.5);
        var symbol=new Symbol(7,.25,1,1,List.of(1.0,-1.0,2.0,-2.0,3.0,-3.0));
        var out=new Output("external",Family.QAM64,"TENTATIVE","six-bit fixture",1,0,1,true,List.of(symbol));
        var file=dir.resolve("external.json");DemodulationExport.write(file,1,cfg,out);String text=Files.readString(file);
        assertTrue(text.contains("\"bit_count\":6"));assertTrue(text.contains("\"hard_bits\":[0,1,0,1,0,1]"));
    }

    @Test void automaticExportIsMarkedAndRetainsRawMetrics() throws Exception {
        var cfg=new Configuration(Family.BPSK,8192,512,0,0,8,1,.5);
        var out=new Output("automatic-test",Family.BPSK,"TENTATIVE","mapping",3,2,4,true,List.of(new Symbol(100,.25,.5,0,.5,null)));
        var file=dir.resolve("automatic.json");DemodulationExport.write(file,9,cfg,out,false,42L);String text=Files.readString(file);
        assertTrue(text.contains("\"assisted\":false"));assertTrue(text.contains("\"trial_id\":42"));assertTrue(text.contains("\"parameter_origin\":\"automatic_proposal\""));assertTrue(text.contains("\"soft_metrics\":[0.5]"));
        assertTrue(text.contains("\"input_index\":100"));assertTrue(text.contains("\"fractional_input_samples\":0.25"));
    }
    @Test void exportPreservesProviderSpecificParameters() throws Exception {
        var cfg=new Configuration(Family.RESIDUAL_CARRIER_PM,8192,512,0,.2,7.5,1,.5);
        var out=new Output("residual",Family.RESIDUAL_CARRIER_PM,"TENTATIVE","fixture",3,7,4,true,List.of(new Symbol(123,.5,.7,0,.7,null)));
        var file=dir.resolve("residual.json");DemodulationExport.write(file,9,cfg,out,true,42L,java.util.Map.of("subcarrier_hz",1024.,"subcarrier_phase_radians",.6));
        String text=Files.readString(file);assertTrue(text.contains("\"provider_parameters\":{\"subcarrier_hz\":1024.0,\"subcarrier_phase_radians\":0.6}"));
        assertTrue(text.contains("\"trial_id\":42"));assertTrue(text.contains("\"parameter_origin\":\"user_supplied\""));
        assertThrows(IllegalArgumentException.class,()->DemodulationExport.write(dir.resolve("invalid.json"),9,cfg,out,true,null,java.util.Map.of("x",Double.NaN)));
    }
}
