package example.featureconsumer;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import java.util.ServiceLoader;

/** Exercises an independent feature provider through the standard channel engine. */
public final class Main {
    public static void main(String[] args) throws Exception {
        var factory=ServiceLoader.load(SignalScannerFactory.class).stream().map(ServiceLoader.Provider::get)
                .filter(f->f.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow();
        try(var session=factory.open(8192)) {
            session.setScanning(false);
            long id=session.openChannel(new SignalScannerFactory.ChannelRequest(1000,600,4,127,2048));
            session.monitorChannel(id);int n=4096;float[] iq=new float[n*2];
            for(int i=0;i<n;i++){double p=2*Math.PI*1000*i/8192;iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);}
            if(!session.offer(new ComplexSampleBlock(iq,n,0,0,8192)))throw new AssertionError("Input rejected");
            long deadline=System.nanoTime()+10_000_000_000L;
            while(session.latestFeatures()==null && session.failure()==null && System.nanoTime()<deadline)Thread.sleep(5);
            if(session.failure()!=null || session.latestFeatures()==null || session.latestFeatures().results().stream()
                    .noneMatch(r->r.providerId().equals("example.mean-power") && r.status().equals("OBSERVED")))
                throw new AssertionError("Independent provider did not produce evidence: "+session.failure());
            System.out.println("Independent feature provider delivered channel evidence");
        }
    }
}
