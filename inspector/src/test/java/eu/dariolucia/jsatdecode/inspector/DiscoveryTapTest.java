package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqBufferPool;
import eu.dariolucia.jsatdecode.api.source.LeasedSampleBlock;
import eu.dariolucia.jsatdecode.api.source.IqSampleView;
import eu.dariolucia.jsatdecode.dsp.fft.WindowFunction;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Verifies the optional effective-rate acquisition tap and failure isolation. */
class DiscoveryTapTest {
    private static InspectorSettings settings(int factor) {
        return new InspectorSettings("127.0.0.1:30431", 137100000, 2000000, 4000000, factor, 42, 16384,
                -140, 0, WindowFunction.HANN, 15, 4096, 2, Path.of("."), false, 1280, 850);
    }

    @Test void legacyTapSeesEffectiveSamplesAndCanBeDisabled() {
        var display = new ArrayList<ComplexSampleBlock>();
        var captured = new ArrayList<ComplexSampleBlock>();
        try (var receiver = new InspectorReceiver(settings(2), display::add)) {
            receiver.setDiscoveryTap(new InspectorReceiver.DiscoveryTap() {
                public void offer(ComplexSampleBlock block) { captured.add(block); }
                public void offer(LeasedSampleBlock block) { fail("Unexpected leased block"); }
            });
            receiver.accept(new ComplexSampleBlock(new float[2048], 1024, 0, 0, 4000000));
            assertEquals(1, captured.size());
            assertSame(display.getFirst(), captured.getFirst());
            assertEquals(2000000, captured.getFirst().sampleRate());
            receiver.setDiscoveryTap(null);
            receiver.accept(new ComplexSampleBlock(new float[2048], 1024, 1024, 256000, 4000000));
            assertEquals(1, captured.size());
            assertEquals(2, display.size());
        }
    }

    @Test void leasedTapRetainsIndependentClaimInBypassAndDecimatedModes() {
        for (int factor : new int[]{1, 2}) {
            List<LeasedSampleBlock> retained = new ArrayList<>();
            try (var pool = new IqBufferPool(8192);
                 var receiver = InspectorReceiver.withBorrowedAnalysis(settings(factor), view -> { })) {
                receiver.setDiscoveryTap(new InspectorReceiver.DiscoveryTap() {
                    public void offer(ComplexSampleBlock block) { fail("Unexpected legacy block"); }
                    public void offer(LeasedSampleBlock block) { retained.add(block.retain()); }
                });
                try (var lease = pool.tryAcquire(1024).orElseThrow()) {
                    lease.publish(0, 1024);
                    try (var block = LeasedSampleBlock.from(lease, 0, 0, 4000000)) {
                        receiver.acceptLeased(block);
                    }
                }
                assertEquals(1, retained.size());
                assertEquals(4000000.0 / factor, retained.getFirst().sampleRate());
                assertEquals(1024 / factor, retained.getFirst().complexSamples());
                retained.getFirst().close();
                assertEquals(0, pool.statistics().outstandingLeases());
            }
        }
    }

    @Test void tapFailureDoesNotStopDisplayOrReceiver() {
        var display = new ArrayList<ComplexSampleBlock>();
        var error = new IllegalStateException("tap failure");
        try (var receiver = new InspectorReceiver(settings(1), display::add)) {
            receiver.setDiscoveryTap(new InspectorReceiver.DiscoveryTap() {
                public void offer(ComplexSampleBlock block) { throw error; }
                public void offer(LeasedSampleBlock block) { throw error; }
            });
            receiver.accept(new ComplexSampleBlock(new float[16], 8, 0, 0, 4000000));
            receiver.accept(new ComplexSampleBlock(new float[16], 8, 8, 2000, 4000000));
            assertSame(error, receiver.discoveryFailure());
            assertNull(receiver.failure());
            assertEquals(2, display.size());
        }
    }

    @Test void tapReceivesOnlyAValidScopedViewForEitherDecimationMode() {
        for (int factor : new int[]{1, 2}) {
            List<IqSampleView> seen = new ArrayList<>();
            try (var pool = new IqBufferPool(8192);
                 var receiver = InspectorReceiver.withBorrowedAnalysis(settings(factor), view -> { })) {
                receiver.setDiscoveryTap(new InspectorReceiver.DiscoveryTap() {
                    public void offer(ComplexSampleBlock block) { fail("Unexpected legacy block"); }
                    public void offer(LeasedSampleBlock block) { fail("Scoped view was not provided"); }
                    public void offer(IqSampleView view, LeasedSampleBlock block) {
                        assertEquals(1024 / factor, view.complexSamples());
                        seen.add(view);
                    }
                });
                try (var lease = pool.tryAcquire(1024).orElseThrow()) {
                    lease.publish(0, 1024);
                    try (var block = LeasedSampleBlock.from(lease, 0, 0, 4000000)) { receiver.acceptLeased(block); }
                }
                assertEquals(1, seen.size());
                assertThrows(IllegalStateException.class, () -> seen.getFirst().i(0));
                assertEquals(0, pool.statistics().outstandingLeases());
            }
        }
    }

    @Test void scannerReceivesDecimatedLeasedSamplesWithoutRetainingSourceLease() {
        var scanner = DiscoveryProviders.discover().providers().stream()
                .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
        try (var pool = new IqBufferPool(65536); var ingress = scanner.open(2000000);
             var receiver = InspectorReceiver.withBorrowedAnalysis(settings(2), view -> { })) {
            receiver.setDiscoveryTap(new InspectorReceiver.DiscoveryTap() {
                public void offer(ComplexSampleBlock block) { assertTrue(ingress.offer(block)); }
                public void offer(LeasedSampleBlock block) { assertTrue(ingress.offer(block)); }
            });
            try (var lease = pool.tryAcquire(8192).orElseThrow()) {
                lease.publish(0, 8192);
                try (var block = LeasedSampleBlock.from(lease, 0, 0, 4000000)) {
                    receiver.acceptLeased(block);
                }
            }
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                while (ingress.latest() == null && ingress.failure() == null) Thread.sleep(5);
            });
            assertNull(ingress.failure());
            assertEquals(0, ingress.latest().firstSample());
            assertEquals(4096, ingress.latest().unreliableBins());
            receiver.setDiscoveryTap(null);
            ingress.close();
            assertEquals(0, pool.statistics().outstandingLeases());
        }
    }
}
