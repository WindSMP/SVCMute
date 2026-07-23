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
import net.envexus.svcmute.storage.PlayerIdentity;
import net.envexus.svcmute.storage.PostgresVoiceMuteStore;
import net.envexus.svcmute.storage.VoiceMuteHistoryEntry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

@CommandAlias("svchistory")
@CommandPermission("svcmute.history")
public class SVCHistoryCommand extends BaseCommand {
    private static final int PAGE_SIZE = 5;
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final PostgresVoiceMuteStore db;
    private final SVCMute plugin;
    private final ConfigurationManager config;

    public SVCHistoryCommand(
            PostgresVoiceMuteStore db,
            SVCMute plugin,
            ConfigurationManager config
    ) {
        this.db = db;
        this.plugin = plugin;
        this.config = config;
    }

    @Default
    @Syntax("<player> [page]")
    @CommandCompletion("@players")
    public void onHistory(
            CommandSender sender,
            String playerName,
            @Default("1") int pageInput
    ) {
        PlayerIdentity localIdentity = CommandSupport.localIdentity(playerName);
        UniversalScheduler.getScheduler(plugin).runTaskAsynchronously(() -> {
            try {
                var target = CommandSupport.resolveIdentity(db, playerName, localIdentity);
                if (target.isEmpty()) {
                    CommandSupport.send(plugin, sender,
                            config.getMessage("messages.no_history", "player", playerName));
                    return;
                }

                int count = db.countHistory(target.get().uuid());
                if (count == 0) {
                    CommandSupport.send(plugin, sender,
                            config.getMessage("messages.no_history", "player", target.get().name()));
                    return;
                }

                int maxPages = (count + PAGE_SIZE - 1) / PAGE_SIZE;
                int page = Math.max(1, Math.min(pageInput, maxPages));
                int offset = (page - 1) * PAGE_SIZE;
                List<VoiceMuteHistoryEntry> history =
                        db.loadHistory(target.get().uuid(), PAGE_SIZE, offset);

                CommandSupport.send(plugin, sender, config.getMessage(
                        "messages.history_header",
                        "player", target.get().name(),
                        "current_page", String.valueOf(page),
                        "max_pages", String.valueOf(maxPages)
                ));
                for (int index = 0; index < history.size(); index++) {
                    VoiceMuteHistoryEntry entry = history.get(index);
                    CommandSupport.send(plugin, sender, config.getMessage(
                            "messages.history_entry",
                            "entry_number", String.valueOf(count - offset - index),
                            "date", DATE_FORMAT.format(Instant.ofEpochMilli(entry.timestamp())),
                            "executor", entry.executor(),
                            "duration", entry.duration(),
                            "reason", entry.reason()
                    ));
                    if (index < history.size() - 1) {
                        CommandSupport.send(plugin, sender, Component.empty());
                    }
                }
                sendPaginationFooter(sender, target.get().name(), page, maxPages);
            } catch (Exception exception) {
                plugin.getLogger().severe(
                        "Unable to load voice mute history: " + exception.getMessage());
                CommandSupport.send(plugin, sender,
                        config.getMessage("messages.storage_unavailable"));
            }
        });
    }

    private void sendPaginationFooter(
            CommandSender sender,
            String playerName,
            int page,
            int maxPages
    ) {
        String previousKey = page > 1
                ? "pagination.previous_active"
                : "pagination.previous_inactive";
        String nextKey = page < maxPages
                ? "pagination.next_active"
                : "pagination.next_inactive";
        Component previous = MiniMessage.miniMessage().deserialize(config.getRawString(previousKey));
        Component next = MiniMessage.miniMessage().deserialize(config.getRawString(nextKey));

        if (page > 1) {
            previous = previous
                    .clickEvent(ClickEvent.runCommand(
                            "/svchistory " + playerName + " " + (page - 1)))
                    .hoverEvent(HoverEvent.showText(
                            MiniMessage.miniMessage().deserialize(
                                    "<gray>Click to go to page " + (page - 1))));
        }
        if (page < maxPages) {
            next = next
                    .clickEvent(ClickEvent.runCommand(
                            "/svchistory " + playerName + " " + (page + 1)))
                    .hoverEvent(HoverEvent.showText(
                            MiniMessage.miniMessage().deserialize(
                                    "<gray>Click to go to page " + (page + 1))));
        }

        CommandSupport.send(plugin, sender, config.getAdvancedMessage(
                "messages.history_footer",
                Placeholder.unparsed("player", playerName),
                Placeholder.unparsed("current_page", String.valueOf(page)),
                Placeholder.unparsed("max_pages", String.valueOf(maxPages)),
                Placeholder.component("prev_button", previous),
                Placeholder.component("next_button", next)
        ));
    }
}
