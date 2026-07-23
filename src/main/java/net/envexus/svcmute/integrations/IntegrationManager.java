package net.envexus.svcmute.integrations;

import net.envexus.svcmute.storage.VoiceMute;

import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Lock-free projection of SVCMute's own PostgreSQL authority for voice packet threads. */
public final class IntegrationManager {
    private final AtomicReference<Snapshot> snapshot = new AtomicReference<>(Snapshot.uninitialized());
    private final long maxStaleMillis;
    private final boolean failClosed;

    public IntegrationManager(Duration maxStale, boolean failClosed) {
        this.maxStaleMillis = Math.max(1_000L, maxStale.toMillis());
        this.failClosed = failClosed;
    }

    public void replaceSnapshot(Collection<VoiceMute> mutes, long refreshedAt) {
        Map<UUID, VoiceMute> byUuid = mutes.stream()
                .collect(Collectors.toUnmodifiableMap(
                        VoiceMute::uuid,
                        Function.identity(),
                        (left, right) -> left.id() >= right.id() ? left : right
                ));
        List<VoiceMute> ordered = byUuid.values().stream()
                .sorted(Comparator.comparing(VoiceMute::playerName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        snapshot.set(new Snapshot(byUuid, ordered, refreshedAt, true));
    }

    public Lookup lookup(UUID uuid, long now) {
        Snapshot current = snapshot.get();
        if ((!current.initialized() || now - current.refreshedAt() > maxStaleMillis) && failClosed) {
            return new Lookup(Decision.AUTHORITY_UNAVAILABLE, null);
        }

        VoiceMute mute = current.byUuid().get(uuid);
        if (mute != null && mute.isActive(now)) {
            return new Lookup(Decision.MUTED, mute);
        }
        return new Lookup(Decision.ALLOW, null);
    }

    public boolean isPlayerMuted(UUID uuid) {
        return lookup(uuid, System.currentTimeMillis()).decision() == Decision.MUTED;
    }

    public String getRemainingTime(UUID uuid) {
        Lookup lookup = lookup(uuid, System.currentTimeMillis());
        if (lookup.mute() == null) {
            return "0s";
        }
        if (lookup.mute().isPermanent()) {
            return "Permanent";
        }
        return formatTime(lookup.mute().unmuteTime() - System.currentTimeMillis());
    }

    public long getRemainingMilliseconds(UUID uuid) {
        Lookup lookup = lookup(uuid, System.currentTimeMillis());
        if (lookup.mute() == null || lookup.mute().isPermanent()) {
            return 0L;
        }
        return Math.max(0L, lookup.mute().unmuteTime() - System.currentTimeMillis());
    }

    public List<VoiceMute> activeMutes(long now) {
        return snapshot.get().ordered().stream().filter(mute -> mute.isActive(now)).toList();
    }

    public boolean isInitialized() {
        return snapshot.get().initialized();
    }

    public long lastSuccessfulRefresh() {
        return snapshot.get().refreshedAt();
    }

    public static String formatTime(long remainingTime) {
        if (remainingTime <= 0) {
            return "0s";
        }
        long seconds = remainingTime / 1000;
        long minutes = seconds / 60;
        long hours = minutes / 60;
        long days = hours / 24;

        if (days > 0) {
            return days + "d " + hours % 24 + "h";
        }
        if (hours > 0) {
            return hours + "h " + minutes % 60 + "m";
        }
        if (minutes > 0) {
            return minutes + "m " + seconds % 60 + "s";
        }
        return seconds + "s";
    }

    public enum Decision {
        ALLOW,
        MUTED,
        AUTHORITY_UNAVAILABLE
    }

    public record Lookup(Decision decision, VoiceMute mute) {
    }

    private record Snapshot(
            Map<UUID, VoiceMute> byUuid,
            List<VoiceMute> ordered,
            long refreshedAt,
            boolean initialized
    ) {
        private static Snapshot uninitialized() {
            return new Snapshot(Map.of(), List.of(), 0L, false);
        }
    }
}
