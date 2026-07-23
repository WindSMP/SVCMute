package net.envexus.svcmute.storage;

import java.util.UUID;

public record VoiceMute(
        long id,
        UUID uuid,
        String playerName,
        long unmuteTime,
        String reason,
        String executor,
        long createdAt
) {
    public boolean isPermanent() {
        return unmuteTime <= 0L;
    }

    public boolean isActive(long now) {
        return isPermanent() || unmuteTime > now;
    }
}

