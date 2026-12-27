package eu.dariolucia.jsatdecode.analysis;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StreamingRatePartitionTest {
    @Test void extractorPartitionPreservesFinalRateEvidence() {
        int samples=18432,rate=16384,n=8192;float[] input=new float[2*samples];
        var random=new Random(35021);int bit=1;
        for(int i=0;i<samples;i++) {
            if(i%32==0)bit=random.nextBoolean()?1:-1;
            double p=2*Math.PI*2000*i/rate;
            input[2*i]=(float)(bit*Math.cos(p)+.01*random.nextGaussian());
            input[2*i+1]=(float)(bit*Math.sin(p)+.01*random.nextGaussian());
        }
        var whole=new ChannelExtractor(rate,2000,2,1500,127).process(new ComplexSampleBlock(input,samples,0,0,rate));
        var extractor=new ChannelExtractor(rate,2000,2,1500,127);
        float[] fragments=new float[whole.size()*2];int produced=0,index=0;
        int[] sizes={37,7,333,64};
        for(int start=0;start<samples;) {
            int count=Math.min(sizes[index++%sizes.length],samples-start);
            float[] chunk=java.util.Arrays.copyOfRange(input,2*start,2*(start+count));
            var output=extractor.process(new ComplexSampleBlock(chunk,count,start,0,rate));
            for(int j=0;j<output.size();j++) {fragments[2*produced]=output.i(j);fragments[2*produced+1]=output.q(j);produced++;}
            start+=count;
        }
        assertEquals(whole.size(),produced);
        float[] direct=new float[2*n],partitioned=new float[2*n];
        int first=whole.size()-n;
        for(int i=0;i<n;i++) {direct[2*i]=whole.i(first+i);direct[2*i+1]=whole.q(first+i);
            partitioned[2*i]=fragments[2*(first+i)];partitioned[2*i+1]=fragments[2*(first+i)+1];}
        assertArrayEquals(direct,partitioned,0);
        var request=new SignalScannerFactory.ChannelRequest(2000,3000,2,127,n);
        var config=new SignalFeatureFactory.RateSearch(100,1500);
        long inputIndex=whole.firstInputIndex()+2L*first;
        var a=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(direct,inputIndex,0,0,8192,2,63,0),config,0);
        var b=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(partitioned,inputIndex,0,0,8192,2,63,0),config,0);
        var engine=new RateFeatureFactory();var left=engine.create().analyse(a);var right=engine.create().analyse(b);
        assertEquals(left,right);
        var transition=new FrequencyTransitionRateFactory();
        assertEquals(transition.create().analyse(a),transition.create().analyse(b));
        assertTrue(left.measurements().stream().anyMatch(m->m.id().matches(".*_(spectrum|autocorrelation)\\.candidate\\.[123]")
                && Math.abs(m.value()-512)<=5.12),left.toString());
    }
}
