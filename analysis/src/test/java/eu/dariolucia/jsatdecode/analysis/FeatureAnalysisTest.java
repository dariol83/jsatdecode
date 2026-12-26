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
