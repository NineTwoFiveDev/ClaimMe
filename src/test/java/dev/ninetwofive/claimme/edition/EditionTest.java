package dev.ninetwofive.claimme.edition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.route.Route;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Runs in both editions (the build sets {@code claimme.edition}) and checks that the right edition loads and
 * that each bundled file holds only its own edition's options.
 */
class EditionTest {

    private static final String EDITION = System.getProperty("claimme.edition", "lite");
    private static final boolean PREMIUM = EDITION.equals("premium");

    @Test
    void theEditionMatchesTheJar() {
        Edition edition = Edition.load(EditionTest.class.getClassLoader());
        assertEquals(PREMIUM ? "Premium" : "Lite", edition.name());
        assertEquals(PREMIUM, edition != Edition.LITE);
    }

    @Test
    void configHoldsOnlyThisEditionsOptions() throws Exception {
        YamlDocument config = load("config.yml");
        for (String premiumOnly : List.of("economy", "expiration", "visuals.border-mode", "visuals.blocks",
                "gui.chunk-map")) {
            assertEquals(PREMIUM, config.contains(premiumOnly), premiumOnly);
        }
        assertTrue(config.contains("visuals.colors.own"), "both editions colour their borders");
        assertTrue(config.contains("claims.starting-chunks"));
    }

    @Test
    void messagesHoldOnlyThisEditionsText() throws Exception {
        YamlDocument messages = load("messages.yml");
        for (String premiumOnly : List.of("economy", "admin.import-started", "gui.chunk-map", "gui.directions")) {
            assertEquals(PREMIUM, messages.contains(premiumOnly), premiumOnly);
        }
        assertTrue(messages.contains("gui.home.title"));
    }

    @Test
    void pluginYmlMatchesTheEdition() throws Exception {
        YamlDocument plugin = load("plugin.yml");
        assertEquals("ClaimMe", plugin.getString("name"), "same name, so a server can swap one jar for the other");
        assertEquals(PREMIUM, plugin.getStringList("softdepend").contains("NineTwoFiveBanking"));
        assertEquals(PREMIUM, plugin.contains(Route.from("permissions", "claimme.admin.import")));
        assertFalse(plugin.getString("version").contains("${"), "version is filled in");
        assertFalse(plugin.dump().contains("# >>>"), "edition markers are stripped");
    }

    private static YamlDocument load(String name) throws Exception {
        try (InputStream in = EditionTest.class.getClassLoader().getResourceAsStream(name)) {
            assertNotNull(in, name);
            return YamlDocument.create(in);
        }
    }
}
