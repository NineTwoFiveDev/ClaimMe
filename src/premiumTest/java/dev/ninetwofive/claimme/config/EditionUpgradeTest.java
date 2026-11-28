package dev.ninetwofive.claimme.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * A server that swaps the Lite jar for Premium keeps its config.yml, which has the same config-version but
 * none of the Premium options. Loading it must add them without touching the owner's values.
 */
class EditionUpgradeTest {

    @Test
    void premiumOptionsAreAddedToALiteConfig() throws Exception {
        String lite = "config-version: 4\n"
                + "claims:\n"
                + "  # my own comment\n"
                + "  starting-chunks: 9\n"
                + "visuals:\n"
                + "  render-distance: 32\n";
        YamlDocument document = load(lite);
        assertTrue(YamlConfigFile.addMissingDefaults(document), "options were added");
        assertEquals(9, document.getInt("claims.starting-chunks"), "the owner's value is kept");
        assertEquals(32, document.getInt("visuals.render-distance"));
        assertTrue(document.dump().contains("# my own comment"), "the owner's comment is kept");
        String dumped = document.dump();
        assertTrue(dumped.contains("\neconomy:"), "economy section written to the file");
        assertTrue(dumped.contains("border-mode: display"), "border mode written to the file");
    }

    @Test
    void aCompleteConfigIsLeftAlone() throws Exception {
        String bundled;
        try (InputStream in = resource()) {
            bundled = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        YamlDocument document = load(bundled);
        assertFalse(YamlConfigFile.addMissingDefaults(document), "nothing to add, so the file is not rewritten");
    }

    private static YamlDocument load(String text) throws Exception {
        try (InputStream defaults = resource()) {
            return YamlDocument.create(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), defaults,
                    GeneralSettings.builder().setUseDefaults(true).build(),
                    LoaderSettings.builder().setAutoUpdate(true).build(),
                    DumperSettings.DEFAULT,
                    YamlConfigFile.updaterSettings("config.yml"));
        }
    }

    private static InputStream resource() {
        InputStream in = EditionUpgradeTest.class.getClassLoader().getResourceAsStream("config.yml");
        assertNotNull(in, "bundled config.yml");
        return in;
    }
}
