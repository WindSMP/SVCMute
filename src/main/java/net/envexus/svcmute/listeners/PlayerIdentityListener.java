package net.envexus.svcmute.listeners;

import net.envexus.svcmute.storage.PlayerIdentity;
import net.envexus.svcmute.storage.PostgresVoiceMuteStore;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;
import java.util.Collection;
import java.util.concurrent.ExecutorService;

/** Records forwarded UUID/name pairs so commands can resolve players across shards. */
public final class PlayerIdentityListener implements Listener {
    private final JavaPlugin plugin;
    private final PostgresVoiceMuteStore store;
    private final ExecutorService databaseExecutor;

    public PlayerIdentityListener(
            JavaPlugin plugin,
            PostgresVoiceMuteStore store,
            ExecutorService databaseExecutor
    ) {
        this.plugin = plugin;
        this.store = store;
        this.databaseExecutor = databaseExecutor;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        record(event.getPlayer());
    }

    public void captureOnlinePlayers(Collection<? extends Player> players) {
        for (Player player : players) {
            record(player);
        }
    }

    private void record(Player player) {
        PlayerIdentity identity = new PlayerIdentity(player.getUniqueId(), player.getName());
        databaseExecutor.execute(() -> {
            try {
                store.recordPlayer(identity, System.currentTimeMillis());
            } catch (SQLException exception) {
                try {
                    store.initializeSchema();
                    store.recordPlayer(identity, System.currentTimeMillis());
                } catch (SQLException retryFailure) {
                    plugin.getLogger().warning(
                            "Unable to record SVCMute player identity for " + identity.name() + ": "
                                    + retryFailure.getMessage()
                    );
                }
            }
        });
    }
}
