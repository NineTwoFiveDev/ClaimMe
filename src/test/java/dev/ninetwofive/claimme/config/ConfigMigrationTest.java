package dev.ninetwofive.claimme.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ConfigMigrationTest {

    @Test
    void hourlyChunkEarningMovesToTheIntervalKey() throws Exception {
        String old = "config-version: 3\nclaims:\n  starting-chunks: 4\n  chunks-per-hour-played: 3\n";
        try (InputStream defaults = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            assertNotNull(defaults, "bundled config.yml");
            YamlDocument document = YamlDocument.create(
                    new ByteArrayInputStream(old.getBytes(StandardCharsets.UTF_8)), defaults,
                    GeneralSettings.builder().setUseDefaults(true).build(),
                    LoaderSettings.builder().setAutoUpdate(true).build(),
                    DumperSettings.DEFAULT,
                    YamlConfigFile.updaterSettings("config.yml"));
            assertEquals(3, document.getInt("claims.chunks-per-interval"), "the owner's value is kept");
            assertEquals(60, document.getInt("claims.earn-interval-minutes"), "the new key gets its default");
            assertFalse(document.contains("claims.chunks-per-hour-played"), "the old key is gone");
            assertEquals(4, document.getInt("config-version"));
        }
    }
}
