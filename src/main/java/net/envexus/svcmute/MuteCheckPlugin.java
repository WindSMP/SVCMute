package net.envexus.svcmute;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import net.envexus.svcmute.configuration.ConfigurationManager;
import net.envexus.svcmute.integrations.IntegrationManager;
import net.envexus.svcmute.storage.VoiceMute;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class MuteCheckPlugin implements VoicechatPlugin {
    private final JavaPlugin plugin;
    private final IntegrationManager integrationManager;
    private final ConfigurationManager configManager;
    private final Map<UUID, AtomicLong> lastNotifications = new ConcurrentHashMap<>();
    private final long notificationIntervalMillis;

    public MuteCheckPlugin(
            JavaPlugin plugin,
            IntegrationManager integrationManager,
            ConfigurationManager configManager
    ) {
        this.plugin = plugin;
        this.integrationManager = integrationManager;
        this.configManager = configManager;
        this.notificationIntervalMillis = Math.max(1_000L,
                configManager.getConfig().getLong("notifications.interval-millis", 3_000L));
    }

    @Override
    public String getPluginId() {
        return "windsmp_svcmute";
    }

    @Override
    public void initialize(VoicechatApi api) {
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophone, 0);
    }

    void onMicrophone(MicrophonePacketEvent event) {
        if (event.getSenderConnection() == null) {
            return;
        }

        UUID uuid = event.getSenderConnection().getPlayer().getUuid();
        long now = System.currentTimeMillis();
        IntegrationManager.Lookup lookup = integrationManager.lookup(uuid, now);
        if (lookup.decision() == IntegrationManager.Decision.ALLOW) {
            lastNotifications.remove(uuid);
            return;
        }

        event.cancel();
        if (!shouldNotify(uuid, now)) {
            return;
        }

        Object platformPlayer = event.getSenderConnection().getPlayer().getPlayer();
        if (!(platformPlayer instanceof Player player)) {
            return;
        }
        player.getScheduler().run(plugin, ignored -> notifyPlayer(player, lookup, now), null);
    }

    private boolean shouldNotify(UUID uuid, long now) {
        AtomicLong last = lastNotifications.computeIfAbsent(uuid, ignored -> new AtomicLong());
        while (true) {
            long previous = last.get();
            if (now - previous < notificationIntervalMillis) {
                return false;
            }
            if (last.compareAndSet(previous, now)) {
                return true;
            }
        }
    }

    private void notifyPlayer(Player player, IntegrationManager.Lookup lookup, long now) {
        if (lookup.decision() == IntegrationManager.Decision.AUTHORITY_UNAVAILABLE) {
            player.sendActionBar(configManager.getAdvancedMessage("actionbar.authority_unavailable"));
            return;
        }

        VoiceMute mute = lookup.mute();
        if (mute == null) {
            return;
        }
        String remaining = mute.isPermanent()
                ? "Permanent"
                : IntegrationManager.formatTime(mute.unmuteTime() - now);
        String reason = mute.reason() == null || mute.reason().isBlank()
                ? "No reason provided"
                : mute.reason();

        if (configManager.getConfig().getBoolean("notifications.actionbar", true)) {
            player.sendActionBar(configManager.getAdvancedMessage("actionbar.muted",
                    Placeholder.unparsed("reason", reason),
                    Placeholder.unparsed("remaining_time", remaining)));
        }
        if (configManager.getConfig().getBoolean("notifications.message", true)) {
            player.sendMessage(configManager.getAdvancedMessage("messages.muted",
                    Placeholder.unparsed("reason", reason),
                    Placeholder.unparsed("remaining_time", remaining)));
        }
    }
}
