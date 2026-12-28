package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AssistedSnapshotTrialTest {
    @Test void boundedTailPreservesCoordinatesAndTransientAndClosesTrial() {
        final ChannelData[] seen={null};final boolean[] closed={false};
        SignalDemodulatorFactory factory=new SignalDemodulatorFactory(){
            public Descriptor descriptor(){return new Descriptor("fixture","1",1,List.of(Family.BPSK),"fixture");}
            public Trial create(Configuration c){return new Trial(){
                public Output accept(ChannelData d){seen[0]=d;return new Output("fixture",Family.BPSK,"ACQUIRING","fixture",d.generation(),d.delayInputSamples(),d.decimation(),true,List.of());}
                public void reset(){}public void close(){closed[0]=true;}
            };}
        };
        var cfg=new Configuration(Family.BPSK,10000,500,0,0,10,1,.5);
        var input=new ChannelData(new float[140000],100,1000000000L,7,10000,4,12,5000);
        AssistedSnapshotTrial.run(factory,cfg,input);
        assertEquals(65536,seen[0].size());assertEquals(100+4464*4,seen[0].firstInputIndex());
        assertEquals(1000000000L+4464*100000L,seen[0].timestampNanos());assertEquals(536,seen[0].transientSamples());assertTrue(closed[0]);
        assertThrows(UnsupportedOperationException.class,()->AssistedSnapshotTrial.run(factory,cfg,input,java.util.Map.of("unexpected",1.)));
    }
    @Test void residualPmProviderReceivesExplicitParametersThroughSnapshotPath() {
        var factory=java.util.ServiceLoader.load(SignalDemodulatorFactory.class).stream().map(java.util.ServiceLoader.Provider::get)
                .filter(p->p.descriptor().id().equals("jsatdecode.demod.residual_pm_bpsk")).findFirst().orElseThrow();
        int count=4096,sps=16;int[] bits=new int[count];float[] iq=new float[count*sps*2];var rng=new java.util.Random(742);
        for(int k=0;k<count;k++)bits[k]=rng.nextBoolean()?1:-1;
        for(int n=0;n<count*sps;n++){double phase=.3+.8*bits[n/sps]*Math.cos(2*Math.PI*1024*n/8192+.6);iq[2*n]=(float)Math.cos(phase);iq[2*n+1]=(float)Math.sin(phase);}
        var cfg=new Configuration(Family.RESIDUAL_CARRIER_PM,8192,512,0,0,7.5,1,.5);
        var parameters=java.util.Map.of("subcarrier_hz",1024.,"subcarrier_phase_radians",.6);
        var out=AssistedSnapshotTrial.run(factory,cfg,new ChannelData(iq,1000,0,1,8192,1,0,0),parameters);
        int errors=0,scored=0;for(var symbol:out.symbols()){
            int k=(int)((symbol.inputSampleIndex()-1000)/sps);if(k<512)continue;
            if((symbol.soft0()>=0?1:-1)!=bits[k])errors++;scored++;
        }
        assertEquals("TENTATIVE",out.status());assertTrue(scored>3500);assertEquals(0,errors);
        assertEquals(2,factory.parameters(Family.RESIDUAL_CARRIER_PM).size());
    }
}
