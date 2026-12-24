package eu.dariolucia.jsatdecode.inspector;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks channel planning against the installed provider's filter validation. */
class ChannelRequestPlannerTest {
    @Test void reportedPassbandIsEnforcedAndUnknownIsNotInferred() {
        assertFalse(ChannelRequestPlanner.validateUsablePassband(java.util.Map.of("source.bandwidth", 100000), 0, 1000));
        var known = java.util.Map.<String, Object>of("source.usable_lower_offset_hz", -10000, "source.usable_upper_offset_hz", 20000);
        assertTrue(ChannelRequestPlanner.validateUsablePassband(known, 15000, 10000));
        assertThrows(IllegalArgumentException.class, () -> ChannelRequestPlanner.validateUsablePassband(known, 15001, 10000));
        assertThrows(IllegalArgumentException.class, () -> ChannelRequestPlanner.validateUsablePassband(java.util.Map.of("source.usable_lower_offset_hz", -1), 0, 1));
        assertThrows(IllegalArgumentException.class, () -> ChannelRequestPlanner.validateUsablePassband(java.util.Map.of("source.usable_lower_offset_hz", Double.NaN, "source.usable_upper_offset_hz", 1), 0, 1));
    }
    @Test void plansIndependentChannelsAndRejectsOutOfSpan() {
        var factory = DiscoveryProviders.discover().providers().stream()
                .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
        var first = ChannelRequestPlanner.plan(1_000_000, -200_000, 20_000);
        var second = ChannelRequestPlanner.plan(1_000_000, 200_000, 20_000);
        assertEquals(16, first.decimation());
        try (var session = factory.open(1_000_000)) {
            session.setScanning(false);
            long firstId = session.openChannel(first);
            long secondId = session.openChannel(second);
            assertNotEquals(firstId, secondId);
            assertEquals(2, session.channels().size());
            assertTrue(session.closeChannel(firstId));
            assertEquals(secondId, session.channels().getFirst().id());
        }
        assertThrows(IllegalArgumentException.class, () -> ChannelRequestPlanner.plan(1_000_000, 490_000, 20_000));
        assertThrows(IllegalArgumentException.class, () -> ChannelRequestPlanner.plan(1_000_000, 0, Double.NaN));
    }

    @Test void plannedFiltersCoverRatesBandwidthsAndBothNyquistEdges() {
        var factory = DiscoveryProviders.discover().providers().stream()
                .filter(p -> p.descriptor().id().equals("jsatdecode.local-median")).findFirst().orElseThrow().factory();
        int accepted = 0;
        for (double rate : new double[]{8000, 48000, 500000, 2_000_000}) {
            try (var session = factory.open(rate)) {
                session.setScanning(false);
                for (double fraction : new double[]{0.02, 0.05, 0.10, 0.20}) {
                    double bandwidth = rate * fraction;
                    var center = ChannelRequestPlanner.plan(rate, 0, bandwidth);
                    double stop = 0.9 * rate / (2 * center.decimation());
                    double nearEdge = rate / 2 - stop - rate * 0.005;
                    for (int sign : new int[]{-1, 1}) {
                        var request = ChannelRequestPlanner.plan(rate, sign * nearEdge, bandwidth);
                        long id = session.openChannel(request);
                        assertEquals(request, session.channels().getFirst().request());
                        assertTrue(session.closeChannel(id));
                        accepted++;
                        assertThrows(IllegalArgumentException.class,
                                () -> ChannelRequestPlanner.plan(rate, sign * (rate / 2 - stop + rate * 0.001), bandwidth));
                    }
                }
            }
        }
        assertEquals(32, accepted);
    }
}
