package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OqpskTrackingTest {
    @Test void tracksIndependentlyStaggeredIqAcrossBlocks() {
        int count=7200,sps=16,fs=8192; int[] ibits=new int[count],qbits=new int[count];var random=new Random(731);
        for(int i=0;i<count;i++){ibits[i]=random.nextBoolean()?1:-1;qbits[i]=random.nextBoolean()?1:-1;}
        float[] iq=new float[count*sps*2];
        for(int n=0;n<count*sps;n++) {
            double i=ibits[n/sps],q=qbits[Math.max(0,(n-sps/2)/sps)];
            double a=.25+2*Math.PI*.3*n/fs;
            iq[2*n]=(float)((i*Math.cos(a)-q*Math.sin(a))/Math.sqrt(2));
            iq[2*n+1]=(float)((i*Math.sin(a)+q*Math.cos(a))/Math.sqrt(2));
        }
        var cfg=new Configuration(Family.OQPSK,fs,fs/(double)sps,0,0,7,1,.5);
        var symbols=new ArrayList<Symbol>();
        try(var trial=new GardnerCostasPskDemodulatorFactory().create(cfg)) {
            for(int start=0;start<count*sps;start+=4096) {
                int len=Math.min(4096,count*sps-start);float[] part=java.util.Arrays.copyOfRange(iq,start*2,(start+len)*2);
                var out=trial.accept(new ChannelData(part,start,Math.round(start*1e9/fs),1,fs,1,0,0));
                assertFalse(out.status().equals("INVALID"));symbols.addAll(out.symbols());
            }
        }
        int wrong=0,scored=0;
        for(var symbol:symbols) {
            int index=(int)(symbol.inputSampleIndex()/sps);if(index<1000 || index>=count-1)continue;
            if((symbol.soft0()>=0?1:-1)!=ibits[index])wrong++;
            if((symbol.soft1()>=0?1:-1)!=qbits[index])wrong++;scored+=2;
        }
        assertTrue(scored>=10000,"scored "+scored);assertEquals(0,wrong,"OQPSK bit errors");
    }
}
