package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.*;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AutomaticDemodulationTrialsTest {
    private SignalFeatureFactory.Snapshot evidence(long index, long revision) {
        var m = List.of(new SignalFeatureFactory.Measurement("combined_rate.1.frequency", 512, "Hz", 1.0, "synthetic"));
        var h = List.of(new SignalFeatureFactory.Hypothesis("BPSK", "CANDIDATE", "synthetic"));
        return new SignalFeatureFactory.Snapshot(1, 1, index, 0, 8192, 4096, 0, 0,
                SignalFeatureFactory.RateSearch.automatic(), revision,
                List.of(new SignalFeatureFactory.Result("fixture", "CANDIDATE", "", m, h)));
    }
    @Test void createsAndStreamsSyntheticTrialAndRejectsStaleEvidence() throws Exception {
        try (var auto = new AutomaticDemodulationTrials(1, List.of(new AssistedDemodulatorFactory()), 500)) {
            auto.update(evidence(0, 0));
            assertEquals(1, auto.trials().size());
            assertThrows(IllegalArgumentException.class, () -> auto.update(evidence(0, 0)));
            float[] iq = new float[8192];
            var bits = new java.util.Random(23);
            for (int symbol = 0; symbol < 256; symbol++) {
                float value = bits.nextBoolean() ? 1 : -1;
                for (int j = 0; j < 16; j++) iq[2*(symbol*16+j)] = value;
            }
            assertTrue(auto.offer(new ChannelData(iq, 0, 0, 1, 8192, 1, 0, 0)));
            DemodulationTrialRunner.Event event = null;
            long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (event == null && System.nanoTime() < limit) { event = auto.poll(); if (event == null) Thread.sleep(2); }
            assertNotNull(event); assertNull(event.failure()); assertEquals(256, event.output().symbols().size());
            long oldId = auto.trials().getFirst().id();
            auto.update(evidence(4096, 1));
            assertNotEquals(oldId, auto.trials().getFirst().id());
            assertThrows(IllegalArgumentException.class, () -> auto.offer(new ChannelData(iq, 0, 0, 2, 8192, 1, 0, 0)));
        }
    }
    @Test void assistedMskRecoversContinuousPhaseAcrossPartitions() {
        int count = 16384, sps = 8; int[] bits = new int[count];
        var random = new java.util.Random(820); float[] iq = new float[count*sps*2]; double phase = .3;
        for (int n = 0; n < count*sps; n++) {
            int symbol = n/sps; if (n%sps == 0) bits[symbol] = random.nextBoolean() ? 1 : 0;
            iq[2*n] = (float)Math.cos(phase); iq[2*n+1] = (float)Math.sin(phase);
            phase += (bits[symbol] == 0 ? -1 : 1) * Math.PI/(2*sps);
        }
        var trial = new AssistedDemodulatorFactory().create(new Configuration(Family.MSK, 8192, 1024, 0, 0, 4, 1, .5));
        int scored = 0, errors = 0;
        for (int first = 0; first < count*sps; first += 32768) {
            float[] block = java.util.Arrays.copyOfRange(iq, 2*first, 2*(first+32768));
            var out = trial.accept(new ChannelData(block, first, 0, 1, 8192, 1, 0, 0));
            for (var symbol : out.symbols()) {
                int expected = bits[(int)symbol.inputSampleIndex()/sps];
                if ((symbol.soft0() >= 0 ? 0 : 1) != expected) errors++;
                scored++;
            }
        }
        assertEquals(count, scored); assertEquals(0, errors);
    }
    @Test void assistedFourFskRecoversGrayMappedTones() {
        int count=16384,sps=8;int[] tone=new int[count];float[] iq=new float[count*sps*2];var rng=new java.util.Random(231);double phase=0;
        for(int n=0;n<count*sps;n++){int k=n/sps;if(n%sps==0)tone[k]=rng.nextInt(4);iq[2*n]=(float)Math.cos(phase);iq[2*n+1]=(float)Math.sin(phase);phase+=(2*tone[k]-3)*Math.PI/(2*sps);}
        var trial=new AssistedDemodulatorFactory().create(new Configuration(Family.FSK4,8192,1024,0,0,4,1,.5));
        int scored=0,errors=0;int[] gray={0,1,3,2};
        for(int first=0;first<count*sps;first+=32768){var block=java.util.Arrays.copyOfRange(iq,2*first,2*(first+32768));var out=trial.accept(new ChannelData(block,first,0,1,8192,1,0,0));
            for(var symbol:out.symbols()){int expected=gray[tone[(int)symbol.inputSampleIndex()/sps]];int actual=(symbol.soft0()>=0?0:2)|(symbol.soft1()>=0?0:1);if(actual!=expected)errors++;scored++;}}
        assertEquals(count,scored);assertEquals(0,errors);
    }
    @Test void sustainedZeroEnergyIsPrunedAsInconclusive() throws Exception {
        try (var auto = new AutomaticDemodulationTrials(1,List.of(new AssistedDemodulatorFactory()),500)) {
            auto.update(evidence(0,0)); assertTrue(auto.offer(new ChannelData(new float[131072],0,0,1,8192,1,0,0)));
            DemodulationTrialRunner.Event event=null;long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            while(event==null && System.nanoTime()<until){event=auto.poll();if(event==null)Thread.sleep(2);}
            assertNotNull(event);assertTrue(event.failure().contains("inconclusive"));assertEquals(0,auto.trials().size());
        }
    }
    @Test void constructionDeadlineBoundsUncooperativeProviderAndClosesLateTrial() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var closed = new CountDownLatch(1);
        SignalDemodulatorFactory factory = new SignalDemodulatorFactory() {
            public Descriptor descriptor() { return new Descriptor("slow", "1", SPI_VERSION, List.of(Family.BPSK), "test"); }
            public Trial create(Configuration c) {
                entered.countDown();
                while (release.getCount() > 0) try { release.await(); } catch (InterruptedException ignored) { }
                return new Trial() { public Output accept(ChannelData d) { throw new AssertionError(); } public void reset() { } public void close() { closed.countDown(); } };
            }
        };
        var c = new Configuration(Family.BPSK, 8192, 512, 0, 0, 8, 1, .5);
        try (var runner = new DemodulationTrialRunner(100)) {
            assertThrows(IllegalStateException.class, () -> runner.add(factory, c));
            assertEquals(0, entered.getCount());
            assertThrows(IllegalStateException.class, () -> runner.add(new AssistedDemodulatorFactory(), c));
            release.countDown(); assertTrue(closed.await(2, TimeUnit.SECONDS));
        } finally { release.countDown(); }
    }
}
