package eu.dariolucia.jsatdecode.inspector;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Checks channel planning against the installed provider's filter validation. */
class ChannelRequestPlannerTest {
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
}
