package net.envexus.svcmute;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SanctionSeparationTest {
    @Test
    void pluginDependsOnlyOnVoiceChatForModeration() throws IOException {
        try (var stream = getClass().getResourceAsStream("/plugin.yml")) {
            assertTrue(stream != null);
            String pluginYaml = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(pluginYaml.contains("LiteBans"));
            assertTrue(pluginYaml.contains("- voicechat"));
            assertFalse(pluginYaml.contains("commands:"));
        }
    }
}
