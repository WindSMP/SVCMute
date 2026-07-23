package net.envexus.svcmute.commands;

import co.aikar.commands.BaseCommand;
import co.aikar.commands.annotation.CommandAlias;
import co.aikar.commands.annotation.CommandCompletion;
import co.aikar.commands.annotation.CommandPermission;
import co.aikar.commands.annotation.Default;
import co.aikar.commands.annotation.Syntax;
import com.github.Anon8281.universalScheduler.UniversalScheduler;
import net.envexus.svcmute.SVCMute;
import net.envexus.svcmute.configuration.ConfigurationManager;
import net.envexus.svcmute.integrations.VoiceMuteSynchronizer;
import net.envexus.svcmute.storage.PlayerIdentity;
import net.envexus.svcmute.storage.PostgresVoiceMuteStore;
import org.bukkit.command.CommandSender;

import java.sql.SQLException;

@CommandAlias("svcunmute")
@CommandPermission("svcmute.unmute")
public class SVCUnmuteCommand extends BaseCommand {
    private final PostgresVoiceMuteStore db;
    private final SVCMute plugin;
    private final VoiceMuteSynchronizer synchronizer;
    private final ConfigurationManager config;

    public SVCUnmuteCommand(
            PostgresVoiceMuteStore db,
            SVCMute plugin,
            VoiceMuteSynchronizer synchronizer,
            ConfigurationManager config
    ) {
        this.db = db;
        this.plugin = plugin;
        this.synchronizer = synchronizer;
        this.config = config;
    }

    @Default
    @Syntax("<player>")
    @CommandCompletion("@mutedplayers")
    public void onUnmute(CommandSender sender, String playerName) {
        PlayerIdentity localIdentity = CommandSupport.localIdentity(playerName);
        UniversalScheduler.getScheduler(plugin).runTaskAsynchronously(() -> {
            try {
                var target = CommandSupport.resolveIdentity(db, playerName, localIdentity);
                if (target.isEmpty()) {
                    CommandSupport.send(plugin, sender,
                            config.getMessage("messages.not_muted", "player", playerName));
                    return;
                }
                if (!db.unmute(target.get())) {
                    CommandSupport.send(plugin, sender,
                            config.getMessage("messages.not_muted", "player", target.get().name()));
                    return;
                }
                synchronizer.refresh();
                CommandSupport.send(plugin, sender,
                        config.getMessage("messages.unmute_success", "player", target.get().name()));
            } catch (SQLException exception) {
                plugin.getLogger().severe("Unable to remove voice mute: " + exception.getMessage());
                CommandSupport.send(plugin, sender,
                        config.getMessage("messages.storage_unavailable"));
            }
        });
    }
}
