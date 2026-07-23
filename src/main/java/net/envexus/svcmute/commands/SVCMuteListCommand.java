package net.envexus.svcmute.commands;

import co.aikar.commands.BaseCommand;
import co.aikar.commands.annotation.CommandAlias;
import co.aikar.commands.annotation.CommandPermission;
import co.aikar.commands.annotation.Default;
import co.aikar.commands.annotation.Syntax;
import com.github.Anon8281.universalScheduler.UniversalScheduler;
import net.envexus.svcmute.SVCMute;
import net.envexus.svcmute.configuration.ConfigurationManager;
import net.envexus.svcmute.integrations.IntegrationManager;
import net.envexus.svcmute.storage.VoiceMute;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;

import java.util.List;

@CommandAlias("svcmutelist")
@CommandPermission("svcmute.mutelist")
public class SVCMuteListCommand extends BaseCommand {
    private static final int PAGE_SIZE = 10;

    private final SVCMute plugin;
    private final IntegrationManager integrationManager;
    private final ConfigurationManager config;

    public SVCMuteListCommand(
            SVCMute plugin,
            IntegrationManager integrationManager,
            ConfigurationManager config
    ) {
        this.plugin = plugin;
        this.integrationManager = integrationManager;
        this.config = config;
    }

    @Default
    @Syntax("[page]")
    public void onMuteList(CommandSender sender, String[] args) {
        int pageInput = 1;
        if (args.length > 0) {
            try {
                pageInput = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
            }
        }
        int requestedPage = pageInput;

        UniversalScheduler.getScheduler(plugin).runTaskAsynchronously(() -> {
            List<VoiceMute> activeMutes =
                    integrationManager.activeMutes(System.currentTimeMillis());
            if (activeMutes.isEmpty()) {
                CommandSupport.send(plugin, sender,
                        config.getMessage("messages.no_active_mutes"));
                return;
            }

            int maxPages = (activeMutes.size() + PAGE_SIZE - 1) / PAGE_SIZE;
            int page = Math.max(1, Math.min(requestedPage, maxPages));
            int start = (page - 1) * PAGE_SIZE;
            int end = Math.min(start + PAGE_SIZE, activeMutes.size());

            CommandSupport.send(plugin, sender, config.getMessage(
                    "messages.mute_list_header",
                    "current_page", String.valueOf(page),
                    "max_pages", String.valueOf(maxPages)
            ));
            long now = System.currentTimeMillis();
            for (VoiceMute mute : activeMutes.subList(start, end)) {
                String remaining = mute.isPermanent()
                        ? "Permanent"
                        : IntegrationManager.formatTime(mute.unmuteTime() - now);
                CommandSupport.send(plugin, sender, config.getMessage(
                        "messages.mute_list_entry",
                        "player", mute.playerName(),
                        "remaining_time", remaining,
                        "executor", mute.executor()
                ));
            }
            sendPaginationFooter(sender, page, maxPages);
        });
    }

    private void sendPaginationFooter(CommandSender sender, int page, int maxPages) {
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
                    .clickEvent(ClickEvent.runCommand("/svcmutelist " + (page - 1)))
                    .hoverEvent(HoverEvent.showText(Component.text("Go to page " + (page - 1))));
        }
        if (page < maxPages) {
            next = next
                    .clickEvent(ClickEvent.runCommand("/svcmutelist " + (page + 1)))
                    .hoverEvent(HoverEvent.showText(Component.text("Go to page " + (page + 1))));
        }

        CommandSupport.send(plugin, sender, config.getAdvancedMessage(
                "messages.mute_list_footer",
                Placeholder.unparsed("current_page", String.valueOf(page)),
                Placeholder.unparsed("max_pages", String.valueOf(maxPages)),
                Placeholder.component("prev_button", previous),
                Placeholder.component("next_button", next)
        ));
    }
}
