package net.envexus.svcmute;

import co.aikar.commands.BukkitCommandManager;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.envexus.svcmute.commands.SVCHistoryCommand;
import net.envexus.svcmute.commands.SVCMuteCommand;
import net.envexus.svcmute.commands.SVCMuteListCommand;
import net.envexus.svcmute.commands.SVCReloadCommand;
import net.envexus.svcmute.commands.SVCUnmuteCommand;
import net.envexus.svcmute.configuration.ConfigurationManager;
import net.envexus.svcmute.integrations.IntegrationManager;
import net.envexus.svcmute.integrations.VoiceMuteSynchronizer;
import net.envexus.svcmute.listeners.PlayerIdentityListener;
import net.envexus.svcmute.placeholders.SVCMutePlaceholderExpansion;
import net.envexus.svcmute.storage.PlayerIdentity;
import net.envexus.svcmute.storage.PostgresVoiceMuteStore;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class SVCMute extends JavaPlugin {
    private MuteCheckPlugin voicechatPlugin;
    private PostgresVoiceMuteStore store;
    private ExecutorService databaseExecutor;
    private ScheduledTask refreshTask;
    private final AtomicBoolean schemaReady = new AtomicBoolean();
    private final AtomicBoolean startupIdentitiesRecorded = new AtomicBoolean();

    @Override
    public void onEnable() {
        ConfigurationManager configManager = new ConfigurationManager(this);
        BukkitVoicechatService voicechatService =
                getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (voicechatService == null) {
            getLogger().severe("Simple Voice Chat API service is unavailable; disabling SVCMute.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        FileConfiguration config = configManager.getConfig();
        store = new PostgresVoiceMuteStore(
                config.getString("database.jdbc-url", "jdbc:postgresql://127.0.0.1:5432/svcmute"),
                config.getString("database.username", "svcmute"),
                config.getString("database.password", ""),
                config.getInt("database.maximum-pool-size", 4),
                config.getLong("database.connection-timeout-millis", 3_000L)
        );
        databaseExecutor = Executors.newVirtualThreadPerTaskExecutor();

        IntegrationManager integrationManager = new IntegrationManager(
                Duration.ofSeconds(config.getLong("cache.max-stale-seconds", 15L)),
                config.getBoolean("cache.fail-closed", true)
        );
        VoiceMuteSynchronizer synchronizer =
                new VoiceMuteSynchronizer(this, store, integrationManager);

        PlayerIdentityListener identityListener =
                new PlayerIdentityListener(this, store, databaseExecutor);
        getServer().getPluginManager().registerEvents(identityListener, this);
        List<PlayerIdentity> onlineAtStartup = Bukkit.getOnlinePlayers().stream()
                .map(player -> new PlayerIdentity(player.getUniqueId(), player.getName()))
                .toList();

        BukkitCommandManager commandManager = new BukkitCommandManager(this);
        commandManager.getCommandCompletions().registerAsyncCompletion(
                "mutedplayers",
                context -> integrationManager.activeMutes(System.currentTimeMillis()).stream()
                        .map(mute -> mute.playerName())
                        .toList()
        );
        commandManager.registerCommand(
                new SVCMuteCommand(store, this, synchronizer, configManager));
        commandManager.registerCommand(
                new SVCUnmuteCommand(store, this, synchronizer, configManager));
        commandManager.registerCommand(
                new SVCMuteListCommand(this, integrationManager, configManager));
        commandManager.registerCommand(
                new SVCHistoryCommand(store, this, configManager));
        commandManager.registerCommand(new SVCReloadCommand(this, configManager));
        List<String> commandNames =
                List.of("svcmute", "svcunmute", "svcmutelist", "svchistory", "svcreload");
        for (String commandName : commandNames) {
            if (getServer().getCommandMap().getCommand(commandName) == null) {
                throw new IllegalStateException(
                        "ACF failed to register SVCMute command /" + commandName);
            }
        }
        getLogger().info(
                "Registered WindSMP fork ACF commands: /" + String.join(", /", commandNames));

        voicechatPlugin = new MuteCheckPlugin(this, integrationManager, configManager);
        voicechatService.registerPlugin(voicechatPlugin);

        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new SVCMutePlaceholderExpansion(integrationManager).register();
        }

        long refreshMillis = Math.max(
                500L,
                config.getLong("cache.refresh-interval-millis", 1_000L)
        );
        databaseExecutor.execute(() -> initializeAuthority(
                synchronizer,
                onlineAtStartup,
                refreshMillis
        ));
        getLogger().info(
                "SVCMute voice-only sanctions are independent from text moderation; "
                        + "PostgreSQL is the shared SVCMute authority."
        );
    }

    private void initializeAuthority(
            VoiceMuteSynchronizer synchronizer,
            List<PlayerIdentity> onlineAtStartup,
            long refreshMillis
    ) {
        try {
            refreshAuthority(synchronizer, onlineAtStartup);
        } catch (SQLException exception) {
            getLogger().severe(
                    "Unable to initialize SVCMute PostgreSQL authority; voice follows cache failure policy: "
                            + exception.getMessage()
            );
        }
        refreshTask = Bukkit.getAsyncScheduler().runAtFixedRate(
                this,
                ignored -> {
                    try {
                        refreshAuthority(synchronizer, onlineAtStartup);
                    } catch (SQLException exception) {
                        getLogger().warning(
                                "Unable to prepare SVCMute PostgreSQL schema: " + exception.getMessage()
                        );
                    }
                },
                refreshMillis,
                refreshMillis,
                TimeUnit.MILLISECONDS
        );
    }

    private void refreshAuthority(
            VoiceMuteSynchronizer synchronizer,
            List<PlayerIdentity> onlineAtStartup
    ) throws SQLException {
        if (!schemaReady.get()) {
            store.initializeSchema();
            schemaReady.set(true);
        }
        if (!startupIdentitiesRecorded.get()) {
            long now = System.currentTimeMillis();
            for (PlayerIdentity identity : onlineAtStartup) {
                store.recordPlayer(identity, now);
            }
            startupIdentitiesRecorded.set(true);
        }
        synchronizer.refresh();
    }

    @Override
    public void onDisable() {
        if (refreshTask != null) {
            refreshTask.cancel();
        }
        if (voicechatPlugin != null) {
            getServer().getServicesManager().unregister(voicechatPlugin);
        }
        if (databaseExecutor != null) {
            databaseExecutor.shutdownNow();
        }
        if (store != null) {
            store.close();
        }
    }
}
