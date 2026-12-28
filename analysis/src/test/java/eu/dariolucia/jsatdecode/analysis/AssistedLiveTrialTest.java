package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssistedLiveTrialTest {
    @Test void streamsParameterizedPmWithoutFeatureEvidenceAndResetsAfterGap() throws Exception {
        double fs=8192,rate=512,sub=1024,phase=.6;int count=4096,sps=16;
        int[] bits=new int[count];float[] iq=new float[count*sps*2];var rng=new Random(212);
        for(int i=0;i<count;i++)bits[i]=rng.nextBoolean()?1:-1;
        for(int i=0;i<count*sps;i++){double p=.3+.8*bits[i/sps]*Math.cos(2*Math.PI*sub*i/fs+phase);iq[2*i]=(float)Math.cos(p);iq[2*i+1]=(float)Math.sin(p);}
        var cfg=new Configuration(Family.RESIDUAL_CARRIER_PM,fs,rate,0,0,7.5,1,.5);
        var params=Map.of("subcarrier_hz",sub,"subcarrier_phase_radians",phase);
        try(var session=new StandardAutomaticTrialFactory().createAssisted(7,new ResidualCarrierPmDemodulatorFactory(),cfg,params)){
            assertFalse(session.requiresEvidence());assertTrue(session.assisted());assertEquals(params,session.providerParameters());
            assertTrue(session.offer(new ChannelData(iq,1000,0,2,fs,1,0,0)));
            var observation=await(session);assertNotNull(observation);assertEquals("jsatdecode.demod.residual_pm_bpsk",observation.output().providerId());
            int errors=0,scored=0;for(var symbol:observation.output().symbols()){
                int k=(int)((symbol.inputSampleIndex()-1000)/sps);if(k<512)continue;
                if((symbol.soft0()>=0?1:-1)!=bits[k])errors++;scored++;
            }
            assertTrue(scored>3500);assertEquals(0,errors);
            assertThrows(IllegalArgumentException.class,()->session.offer(new ChannelData(new float[64],1000,0,2,fs,1,0,0)));
            long silence=1000+count*sps;assertTrue(session.offer(new ChannelData(new float[2048],silence,0,2,fs,1,0,0)));
            String event=null;long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(event==null && System.nanoTime()<until){event=session.poll();if(event==null)Thread.sleep(2);}
            assertNotNull(event);assertTrue(event.contains("ACQUIRING"));assertNull(session.latestObservation(),"Provider reset clears the old block");
            long next=silence+1024+100;assertTrue(session.offer(new ChannelData(java.util.Arrays.copyOf(iq,8192),next,0,2,fs,1,0,0)));
            assertNull(session.latestObservation(),"A discontinuity invalidates the previously displayed block");
            var after=await(session);assertNotNull(after);assertTrue(after.output().reset());assertTrue(after.output().symbols().getFirst().inputSampleIndex()>=next);
            assertFalse(session.offer(new ChannelData(new float[64],next+10000,0,1,fs,1,0,0)));
        }
    }
    @Test void inFlightOldBlockCannotReappearAfterGap() throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var provider=new eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory(){
            public Descriptor descriptor(){return new Descriptor("blocked-fixture","1",SPI_VERSION,java.util.List.of(Family.BPSK),"fixture");}
            public Trial create(Configuration c){return new Trial(){
                boolean first=true;
                public Output accept(ChannelData d){
                    if(first){first=false;entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}}
                    return new Output("blocked-fixture",Family.BPSK,"TENTATIVE","fixture",d.generation(),0,1,false,
                            java.util.List.of(new Symbol(d.firstInputIndex(),0,1,0,1,null)));
                }
                public void reset(){} };}
        };
        var cfg=new Configuration(Family.BPSK,8192,512,0,0,8,1,.5);
        try(var session=new StandardAutomaticTrialFactory().createAssisted(7,provider,cfg,Map.of())){
            assertTrue(session.offer(new ChannelData(new float[2048],0,0,1,8192,1,0,0)));assertTrue(entered.await(2,TimeUnit.SECONDS));
            assertTrue(session.offer(new ChannelData(new float[2048],2000,0,1,8192,1,0,0)));release.countDown();
            var latest=await(session);assertNotNull(latest);assertEquals(2000,latest.output().symbols().getFirst().inputSampleIndex());
            assertNull(session.poll(),"Obsolete in-flight output must not enter the result queue");
        }finally{release.countDown();}
    }
    @Test void parameterizedConstructionHonoursDeadlineAndClosesLateTrial() throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);var closed=new java.util.concurrent.CountDownLatch(1);
        var provider=new eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory(){
            public Descriptor descriptor(){return new Descriptor("blocked-construction","1",SPI_VERSION,java.util.List.of(Family.BPSK),"fixture");}
            public Trial create(Configuration c){throw new AssertionError("Parameter overload must be used");}
            public Trial create(Configuration c,Map<String,Double> parameters){
                assertEquals(123.0,parameters.get("frequency_hz").doubleValue());entered.countDown();
                while(release.getCount()>0)try{release.await();}catch(InterruptedException ignored){}
                return new Trial(){public Output accept(ChannelData d){throw new AssertionError();}public void reset(){}public void close(){closed.countDown();}};
            }
        };
        var cfg=new Configuration(Family.BPSK,8192,512,0,0,8,1,.5);
        try(var runner=new DemodulationTrialRunner(100)){
            assertThrows(IllegalStateException.class,()->runner.add(provider,cfg,Map.of("frequency_hz",123.0)));
            assertEquals(0,entered.getCount());
            assertThrows(IllegalStateException.class,()->runner.add(new AssistedDemodulatorFactory(),cfg));
            release.countDown();assertTrue(closed.await(2,TimeUnit.SECONDS));
        }finally{release.countDown();}
    }
    @Test void existingRunnerAddKeepsLegacyFactoryDispatch() {
        var base=new java.util.concurrent.atomic.AtomicInteger();var withParameters=new java.util.concurrent.atomic.AtomicInteger();
        var provider=new eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory(){
            public Descriptor descriptor(){return new Descriptor("dispatch-fixture","1",SPI_VERSION,java.util.List.of(Family.BPSK),"fixture");}
            public Trial create(Configuration c){base.incrementAndGet();return dummy();}
            public Trial create(Configuration c,Map<String,Double> parameters){withParameters.incrementAndGet();return dummy();}
            private Trial dummy(){return new Trial(){public Output accept(ChannelData d){throw new AssertionError();}public void reset(){}};}
        };
        var cfg=new Configuration(Family.BPSK,8192,512,0,0,8,1,.5);
        try(var runner=new DemodulationTrialRunner(500)){
            runner.add(provider,cfg);runner.add(provider,cfg,Map.of());
            assertEquals(1,base.get());assertEquals(1,withParameters.get());
        }
    }
    private static eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Observation await(eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory.Session session)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(System.nanoTime()<deadline){session.poll();var value=session.latestObservation();if(value!=null)return value;Thread.sleep(2);}
        return null;
    }
}
