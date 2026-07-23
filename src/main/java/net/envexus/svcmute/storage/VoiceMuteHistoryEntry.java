package net.envexus.svcmute.storage;

import java.util.UUID;

public record VoiceMuteHistoryEntry(
        long id,
        UUID uuid,
        String playerName,
        String action,
        long timestamp,
        long unmuteTime,
        String duration,
        String reason,
        String executor
) {
}
