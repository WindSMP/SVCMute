package net.envexus.svcmute.integrations;

import net.envexus.svcmute.storage.VoiceMute;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class IntegrationManagerTest {
    private static final UUID PLAYER =
            UUID.fromString("d7b3493a-69cc-3a00-8bc8-366dac6da036");

    @Test
    void failsClosedBeforeFirstAuthoritativeSnapshot() {
        IntegrationManager manager = new IntegrationManager(Duration.ofSeconds(15), true);

        assertEquals(
                IntegrationManager.Decision.AUTHORITY_UNAVAILABLE,
                manager.lookup(PLAYER, 1_000L).decision()
        );
    }

    @Test
    void enforcesVoiceMuteWithoutAuthorityCallOnLookup() {
        IntegrationManager manager = new IntegrationManager(Duration.ofSeconds(15), true);
        manager.replaceSnapshot(List.of(mute(12L, PLAYER, "Pharaoh", 20_000L, "Spam")), 10_000L);

        IntegrationManager.Lookup lookup = manager.lookup(PLAYER, 11_000L);
        assertEquals(IntegrationManager.Decision.MUTED, lookup.decision());
        assertNotNull(lookup.mute());
        assertEquals("Spam", lookup.mute().reason());
    }

    @Test
    void expiredMuteAllowsVoiceBeforeNextSnapshot() {
        IntegrationManager manager = new IntegrationManager(Duration.ofSeconds(15), true);
        manager.replaceSnapshot(List.of(
                mute(12L, PLAYER, "Pharaoh", 10_500L, "Temporary")
        ), 10_000L);

        assertEquals(
                IntegrationManager.Decision.ALLOW,
                manager.lookup(PLAYER, 11_000L).decision()
        );
    }

    @Test
    void staleSnapshotFailsClosed() {
        IntegrationManager manager = new IntegrationManager(Duration.ofSeconds(15), true);
        manager.replaceSnapshot(List.of(), 10_000L);

        assertEquals(
                IntegrationManager.Decision.AUTHORITY_UNAVAILABLE,
                manager.lookup(PLAYER, 26_000L).decision()
        );
    }

    @Test
    void failOpenModeRemainsAvailableForEmergencyOverride() {
        IntegrationManager manager = new IntegrationManager(Duration.ofSeconds(15), false);

        assertEquals(
                IntegrationManager.Decision.ALLOW,
                manager.lookup(PLAYER, 26_000L).decision()
        );
    }

    @Test
    void activeMuteListIsImmutableAndSortedForCommands() {
        IntegrationManager manager = new IntegrationManager(Duration.ofSeconds(15), true);
        manager.replaceSnapshot(List.of(
                mute(2L, UUID.randomUUID(), "Zulu", -1L, "Two"),
                mute(1L, PLAYER, "Alpha", -1L, "One")
        ), 10_000L);

        assertEquals(
                List.of("Alpha", "Zulu"),
                manager.activeMutes(11_000L).stream().map(VoiceMute::playerName).toList()
        );
    }

    private static VoiceMute mute(
            long id,
            UUID uuid,
            String name,
            long unmuteTime,
            String reason
    ) {
        return new VoiceMute(id, uuid, name, unmuteTime, reason, "Console", 1_000L);
    }
}
