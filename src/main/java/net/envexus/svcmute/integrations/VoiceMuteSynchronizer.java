package net.envexus.svcmute.integrations;

import net.envexus.svcmute.storage.PostgresVoiceMuteStore;
import net.envexus.svcmute.storage.VoiceMute;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Periodically projects SVCMute's PostgreSQL state into the packet-thread cache. */
public final class VoiceMuteSynchronizer {
    private static final long ERROR_LOG_INTERVAL_MILLIS = 30_000L;

    private final JavaPlugin plugin;
    private final PostgresVoiceMuteStore store;
    private final IntegrationManager integrationManager;
    private boolean initialRefreshLogged;
    private int lastEntryCount = -1;
    private final AtomicLong lastErrorLog = new AtomicLong();

    public VoiceMuteSynchronizer(
            JavaPlugin plugin,
            PostgresVoiceMuteStore store,
            IntegrationManager integrationManager
    ) {
        this.plugin = plugin;
        this.store = store;
        this.integrationManager = integrationManager;
    }

    public synchronized boolean refresh() {
        try {
            long now = System.currentTimeMillis();
            List<VoiceMute> mutes = store.loadActiveMutes(now);
            boolean recovering = integrationManager.isInitialized()
                    && now - integrationManager.lastSuccessfulRefresh() > ERROR_LOG_INTERVAL_MILLIS;
            integrationManager.replaceSnapshot(mutes, now);
            if (!initialRefreshLogged) {
                initialRefreshLogged = true;
                lastEntryCount = mutes.size();
                plugin.getLogger().info(
                        "SVCMute voice authority initialized with " + mutes.size() + " active entries."
                );
            } else if (lastEntryCount != mutes.size()) {
                plugin.getLogger().info(
                        "SVCMute voice authority changed from " + lastEntryCount
                                + " to " + mutes.size() + " active entries."
                );
                lastEntryCount = mutes.size();
            } else if (recovering) {
                plugin.getLogger().info(
                        "SVCMute voice authority refresh recovered with " + mutes.size() + " active entries."
                );
            }
            return true;
        } catch (Exception exception) {
            logRefreshFailure(exception);
            return false;
        }
    }

    private void logRefreshFailure(Exception exception) {
        long now = System.currentTimeMillis();
        long previous = lastErrorLog.get();
        if (now - previous >= ERROR_LOG_INTERVAL_MILLIS && lastErrorLog.compareAndSet(previous, now)) {
            plugin.getLogger().severe(
                    "Unable to refresh SVCMute voice authority; packet policy will follow cache settings: "
                            + exception.getClass().getSimpleName() + ": " + exception.getMessage()
            );
        }
    }
}
