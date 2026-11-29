package dev.ninetwofive.claimme.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.ninetwofive.claimme.gui.ChunkMapLayout;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The chunk map builds some message keys at runtime; they must exist in the Premium messages.yml.
 */
class PremiumMessageKeysTest {

    @Test
    void chunkMapKeysExist() throws Exception {
        YamlDocument messages = MessageKeysTest.bundledMessages();
        List<String> keys = new ArrayList<>();
        for (String state : List.of("wilderness", "own", "trusted", "other", "admin")) {
            keys.add("gui.chunk-map." + state + ".name");
            keys.add("gui.chunk-map." + state + ".lore");
        }
        for (ChunkMapLayout.Facing facing : ChunkMapLayout.Facing.values()) {
            keys.add("gui.directions." + facing.key());
        }
        List<String> missing = keys.stream().filter(key -> !messages.contains(key) || messages.isSection(key)).toList();
        assertTrue(missing.isEmpty(), "messages.yml is missing: " + missing);
    }
}
