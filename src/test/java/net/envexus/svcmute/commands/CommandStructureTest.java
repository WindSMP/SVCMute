package net.envexus.svcmute.commands;

import co.aikar.commands.annotation.CommandAlias;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommandStructureTest {
    @Test
    void retainsTheForksSeparateAcfCommandClasses() {
        Map<Class<?>, String> commands = Map.of(
                SVCMuteCommand.class, "svcmute",
                SVCUnmuteCommand.class, "svcunmute",
                SVCMuteListCommand.class, "svcmutelist",
                SVCHistoryCommand.class, "svchistory",
                SVCReloadCommand.class, "svcreload"
        );

        commands.forEach((type, alias) ->
                assertEquals(alias, type.getAnnotation(CommandAlias.class).value()));
    }
}
