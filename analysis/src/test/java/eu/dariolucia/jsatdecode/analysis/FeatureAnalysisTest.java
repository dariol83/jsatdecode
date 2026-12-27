package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FeatureAnalysisTest {
    @Test void scheduledProviderSkipsWithoutReusingOldEvidenceAndRestartsAfterGeneration() {
        var calls=new AtomicInteger();
        var scheduled=new SignalFeatureFactory() {
            public Descriptor descriptor() {return new Descriptor("scheduled","scheduled","1",SPI_VERSION,1,8192,"test");}
            public int windowStride() {return 2;}
            public Analyser create() {return in->{calls.incrementAndGet();return ok("scheduled");};}
        };
        try(var engine=new FeatureAnalysis(List.of(scheduled))) {
            for(int i=0;i<4;i++) {
                long first=i*256L,gen=i==3?1:0;engine.offer(input(first,gen));
                assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null || engine.latest().firstInputIndex()!=first)Thread.sleep(5);});
                var result=engine.latest().results().getFirst();
                assertEquals(i==1?"SKIPPED":"OBSERVED",result.status());
                if(i==1)assertTrue(result.measurements().isEmpty());
            }
            assertEquals(3,calls.get());
        }
    }
    @Test void invalidScheduleIsReportedAsUnavailable() {
        var invalid=new SignalFeatureFactory() {
            public Descriptor descriptor() {return new Descriptor("invalid","invalid","1",SPI_VERSION,1,8192,"test");}
            public int windowStride() {return 0;}
            public Analyser create() {throw new AssertionError("must not create invalid provider");}
        };
        try(var engine=new FeatureAnalysis(List.of(invalid))) {
            engine.offer(input(0,0));
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null)Thread.sleep(5);});
            assertTrue(engine.latest().results().stream().anyMatch(r->r.providerId().equals("invalid")&&r.status().equals("UNAVAILABLE")));
        }
    }
    @Test void skippedFusionProviderDoesNotCombineOtherWindows() {
        var combinations=new AtomicInteger();
        var factory=new SignalFeatureFactory() {
            public Descriptor descriptor() {return new Descriptor("fusion","fusion","1",SPI_VERSION,1,8192,"test");}
            public int windowStride() {return 2;}
            public Analyser create() {return new FusionAnalyser() {
                public Result analyse(Input input) {return ok("fusion");}
                public Result combine(List<Result> results) {combinations.incrementAndGet();return ok("fusion");}
            };}
        };
        try(var engine=new FeatureAnalysis(List.of(factory))) {
            engine.offer(input(0,0));
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null)Thread.sleep(5);});
            assertEquals(1,combinations.get());
            engine.offer(input(256,0));
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest().firstInputIndex()!=256)Thread.sleep(5);});
            assertEquals(1,combinations.get());
            assertEquals("SKIPPED",engine.latest().results().getFirst().status());
        }
    }
    @Test void registeredRateProvidersFuseOnlySameWindow() {
        int n=2048;float[] iq=new float[n*2];var rng=new java.util.Random(51231);int bit=1;
        for(int i=0;i<n;i++){if(i%16==0)bit=rng.nextBoolean()?1:-1;double p=2*Math.PI*73*i/8192;
            iq[2*i]=(float)(bit*Math.cos(p));iq[2*i+1]=(float)(bit*Math.sin(p));}
        var request=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        try(var engine=new FeatureAnalysis()) {
            for(int i=0;i<3;i++) {
                long index=(long)i*n;
                var in=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,index,index,0,8192,1,63,0));
                engine.offer(in);
                assertTimeoutPreemptively(Duration.ofSeconds(10),()->{while(engine.latest()==null || engine.latest().firstInputIndex()!=index)Thread.sleep(5);});
                var snapshot=engine.latest();
                if(i==0) {
                    assertTrue(snapshot.results().stream().anyMatch(r->r.providerId().equals("jsatdecode.rf.frequency_transition_rate") && r.measurements().stream().anyMatch(m->m.id().matches("combined_rate\\.[123]\\.frequency"))));
                    assertTrue(snapshot.results().stream().anyMatch(r->r.providerId().equals("jsatdecode.rf.conjugate_cyclic_rate") && !r.status().equals("UNAVAILABLE")));
                }
                else if(i==1)assertTrue(snapshot.results().stream().filter(r->r.providerId().equals("jsatdecode.rf.frequency_transition_rate"))
                        .allMatch(r->r.status().equals("SKIPPED") && r.measurements().isEmpty()));
                else assertTrue(snapshot.results().stream().anyMatch(r->r.providerId().equals("jsatdecode.rf.frequency_transition_rate")
                        && r.measurements().stream().anyMatch(m->m.id().equals("combined_rate.1.repeat_windows") && m.value()==2)));

            }
        }
    }
    @Test void concurrentWorkersKeepSignalAndProvenanceSeparate() {
        int n=2048;float[] a=new float[2*n],b=new float[2*n];
        for(int i=0;i<n;i++) {
            double p=2*Math.PI*512*i/8192,q=2*Math.PI*256*i/4096;
            a[2*i]=(float)Math.cos(p);a[2*i+1]=(float)Math.sin(p);
            b[2*i]=(float)(.5*Math.cos(q));b[2*i+1]=(float)(.5*Math.sin(q));
        }
        var ca=new SignalScannerFactory.ChannelRequest(0,2000,1,127,n);
        var ia=new SignalFeatureFactory.Input(1,ca,new SignalScannerFactory.ChannelData(a,0,100,2,8192,1,63,0));
        var ib=new SignalFeatureFactory.Input(2,ca,new SignalScannerFactory.ChannelData(b,0,200,3,4096,1,63,0));
        try(var first=new FeatureAnalysis(List.of(new QualityFeatureFactory()));
            var second=new FeatureAnalysis(List.of(new QualityFeatureFactory()))) {
            first.offer(ia);second.offer(ib);
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(first.latest()==null || second.latest()==null)Thread.sleep(5);});
            var x=first.latest();var y=second.latest();
            assertEquals(1,x.channelId());assertEquals(2,y.channelId());
            assertEquals(2,x.generation());assertEquals(3,y.generation());
            assertEquals(8192,x.sampleRate());assertEquals(4096,y.sampleRate());
            assertEquals(1,x.results().getFirst().measurements().stream().filter(m->m.id().equals("power.mean")).findFirst().orElseThrow().value(),1e-6);
            assertEquals(.25,y.results().getFirst().measurements().stream().filter(m->m.id().equals("power.mean")).findFirst().orElseThrow().value(),1e-6);
        }
    }
    private static SignalFeatureFactory.Input input(long first, long generation) {
        return new SignalFeatureFactory.Input(1, new SignalScannerFactory.ChannelRequest(0,600,4,127,256),
                new SignalScannerFactory.ChannelData(new float[512],first,0,generation,2000,4,63,0));
    }
    private static SignalFeatureFactory factory(String id, SignalFeatureFactory.Analyser analyser) {
        return new SignalFeatureFactory() {
            public Descriptor descriptor() { return new Descriptor(id,id,"1",SPI_VERSION,1,8192,"test"); }
            public Analyser create() { return analyser; }
        };
    }
    private static SignalFeatureFactory.Result ok(String id) { return new SignalFeatureFactory.Result(id,"OBSERVED","",List.of(),List.of()); }
    @Test void failingProviderIsIsolatedAndDuplicateIdsAreReported() {
        var bad=factory("bad",in->{throw new IllegalStateException("injected");});
        var good=factory("good",in->ok("good"));
        try(var engine=new FeatureAnalysis(List.of(bad,good,factory("dup",in->ok("dup")),factory("dup",in->ok("dup"))))) {
            engine.offer(input(0,0));
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null)Thread.sleep(5);});
            var results=engine.latest().results();
            assertTrue(results.stream().anyMatch(r->r.providerId().equals("good")&&r.status().equals("OBSERVED")));
            assertTrue(results.stream().anyMatch(r->r.providerId().equals("bad")&&r.status().equals("UNAVAILABLE")));
            assertTrue(results.stream().anyMatch(r->r.providerId().equals("dup")&&r.explanation().contains("Duplicate")));
        }
    }
    @Test void independentFusionProviderReceivesPrimaryEvidence() {
        var primary=factory("a.primary",in->ok("a.primary"));
        var fusion=new SignalFeatureFactory() {
            public Descriptor descriptor() { return new Descriptor("z.fusion","fusion","1",SPI_VERSION,1,8192,"test"); }
            public Analyser create() { return new FusionAnalyser() {
                public Result analyse(Input input) { return ok("z.fusion"); }
                public Result combine(List<Result> results) {
                    return new Result("z.fusion", results.stream().anyMatch(r->r.providerId().equals("a.primary")) ? "COMBINED" : "MISSING", "", List.of(), List.of());
                }
            }; }
        };
        try(var engine=new FeatureAnalysis(List.of(primary,fusion))) {
            engine.offer(input(0,0));
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null)Thread.sleep(5);});
            assertTrue(engine.latest().results().stream().anyMatch(r->r.providerId().equals("z.fusion") && r.status().equals("COMBINED")));
        }
    }

    @Test void timedOutProviderDoesNotPreventIndependentEvidence() {
        var slow=factory("a.slow",in->{try { Thread.sleep(10000); } catch(InterruptedException e){Thread.currentThread().interrupt();} return ok("a.slow");});
        var good=factory("b.good",in->ok("b.good"));
        try(var engine=new FeatureAnalysis(List.of(slow,good))) {
            engine.offer(input(0,0));
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null)Thread.sleep(5);});
            var results=engine.latest().results();
            assertTrue(results.stream().anyMatch(r->r.providerId().equals("a.slow") && r.explanation().contains("budget")));
            assertTrue(results.stream().anyMatch(r->r.providerId().equals("b.good") && r.status().equals("OBSERVED")));
        }
    }

    @Test void configuredDeadlineIsAppliedAndRecorded() {
        var slow=factory("a.slow",in->{try { Thread.sleep(10000); } catch(InterruptedException e){Thread.currentThread().interrupt();} return ok("a.slow");});
        var good=factory("b.good",in->ok("b.good"));
        var base=input(0,0);
        var configured=new SignalFeatureFactory.Input(base.channelId(),base.channel(),base.samples(),base.rateSearch(),7,new SignalFeatureFactory.ProviderBudget(50));
        try(var engine=new FeatureAnalysis(List.of(slow,good))) {
            engine.offer(configured);
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null)Thread.sleep(5);});
            var snapshot=engine.latest();
            assertEquals(50,snapshot.providerBudget().milliseconds());assertEquals(7,snapshot.configurationRevision());
            assertTrue(snapshot.results().stream().anyMatch(r->r.providerId().equals("a.slow") && r.explanation().contains("50 ms")));
            assertTrue(snapshot.results().stream().anyMatch(r->r.providerId().equals("b.good") && r.status().equals("OBSERVED")));
        }
        assertThrows(IllegalArgumentException.class,()->new SignalFeatureFactory.ProviderBudget(49));
        assertThrows(IllegalArgumentException.class,()->new SignalFeatureFactory.ProviderBudget(5001));
    }

    @Test void slowProviderCannotBlockOffersAndPendingWindowsCoalesce() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var calls=new AtomicInteger();
        var slow=factory("slow",in->{if(calls.getAndIncrement()==0){entered.countDown();try { if(!release.await(5,TimeUnit.SECONDS))throw new IllegalStateException("timeout"); }
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}return ok("slow");});
        try(var engine=new FeatureAnalysis(List.of(slow))) {
            engine.offer(input(0,0));assertTrue(entered.await(5,TimeUnit.SECONDS));
            assertTimeoutPreemptively(Duration.ofSeconds(1),()->{engine.offer(input(256,0));engine.offer(input(512,1));});
            release.countDown();
            assertTimeoutPreemptively(Duration.ofSeconds(5),()->{while(engine.latest()==null || engine.latest().firstInputIndex()!=512)Thread.sleep(5);});
            assertEquals(2,calls.get());assertEquals(1,engine.latest().generation());
        } finally {release.countDown();}
    }
}
