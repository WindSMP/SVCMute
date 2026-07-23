package net.envexus.svcmute.commands;

import net.envexus.svcmute.storage.PlayerIdentity;
import net.envexus.svcmute.storage.PostgresVoiceMuteStore;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.SQLException;
import java.util.Optional;

final class CommandSupport {
    private CommandSupport() {
    }

    static PlayerIdentity localIdentity(String name) {
        Player player = Bukkit.getPlayerExact(name);
        return player == null ? null : new PlayerIdentity(player.getUniqueId(), player.getName());
    }

    static Optional<PlayerIdentity> resolveIdentity(
            PostgresVoiceMuteStore store,
            String requestedName,
            PlayerIdentity localIdentity
    ) throws SQLException {
        if (localIdentity != null) {
            store.recordPlayer(localIdentity, System.currentTimeMillis());
            return Optional.of(localIdentity);
        }
        return store.resolvePlayer(requestedName);
    }

    static void send(JavaPlugin plugin, CommandSender sender, Component message) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (sender instanceof Player player) {
            player.getScheduler().run(plugin, ignored -> player.sendMessage(message), null);
            return;
        }
        Bukkit.getGlobalRegionScheduler().execute(plugin, () -> sender.sendMessage(message));
    }
}
