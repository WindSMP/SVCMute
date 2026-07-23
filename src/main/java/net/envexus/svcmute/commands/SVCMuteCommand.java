package net.envexus.svcmute.commands;

import co.aikar.commands.BaseCommand;
import co.aikar.commands.annotation.CommandAlias;
import co.aikar.commands.annotation.CommandCompletion;
import co.aikar.commands.annotation.CommandPermission;
import co.aikar.commands.annotation.Default;
import co.aikar.commands.annotation.Optional;
import co.aikar.commands.annotation.Syntax;
import com.github.Anon8281.universalScheduler.UniversalScheduler;
import net.envexus.svcmute.SVCMute;
import net.envexus.svcmute.configuration.ConfigurationManager;
import net.envexus.svcmute.integrations.VoiceMuteSynchronizer;
import net.envexus.svcmute.storage.PlayerIdentity;
import net.envexus.svcmute.storage.PostgresVoiceMuteStore;
import org.bukkit.command.CommandSender;

import java.sql.SQLException;

@CommandAlias("svcmute")
@CommandPermission("svcmute.mute")
public class SVCMuteCommand extends BaseCommand {
    private final PostgresVoiceMuteStore db;
    private final SVCMute plugin;
    private final VoiceMuteSynchronizer synchronizer;
    private final ConfigurationManager config;

    public SVCMuteCommand(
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
    @Syntax("<player> <time> [reason]")
    @CommandCompletion("@players perm|1h|1d|30d [reason]")
    public void onMute(
            CommandSender sender,
            String playerName,
            String timeStr,
            @Optional String[] reasonArgs
    ) {
        PlayerIdentity localIdentity = CommandSupport.localIdentity(playerName);
        UniversalScheduler.getScheduler(plugin).runTaskAsynchronously(() -> {
            try {
                var target = CommandSupport.resolveIdentity(db, playerName, localIdentity);
                if (target.isEmpty()) {
                    CommandSupport.send(plugin, sender,
                            config.getMessage("messages.unknown_player", "player", playerName));
                    return;
                }

                var duration = DurationParser.parse(timeStr);
                if (duration.isEmpty()) {
                    CommandSupport.send(plugin, sender,
                            config.getMessage("messages.invalid_time_format"));
                    return;
                }

                long now = System.currentTimeMillis();
                String reason = reasonArgs == null || reasonArgs.length == 0
                        ? "No reason"
                        : String.join(" ", reasonArgs);
                long unmuteTime = duration.get().unmuteTime(now);
                db.mute(
                        target.get(),
                        unmuteTime,
                        duration.get().display(),
                        reason,
                        sender.getName(),
                        now
                );
                synchronizer.refresh();

                CommandSupport.send(plugin, sender, config.getMessage(
                        "messages.mute_success",
                        "player", target.get().name(),
                        "remaining_time", duration.get().display(),
                        "reason", reason
                ));
            } catch (ArithmeticException exception) {
                CommandSupport.send(plugin, sender,
                        config.getMessage("messages.invalid_time_format"));
            } catch (SQLException exception) {
                plugin.getLogger().severe("Unable to create voice mute: " + exception.getMessage());
                CommandSupport.send(plugin, sender,
                        config.getMessage("messages.storage_unavailable"));
            }
        });
    }
}
