package dev.ninetwofive.claimme.config;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.ninetwofive.claimme.gui.ClaimHomeMenu;
import dev.ninetwofive.claimme.model.ClaimFlag;
import dev.ninetwofive.claimme.model.ClaimRole;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every message key the code uses must exist in the bundled messages.yml, or players would see raw keys.
 * Runs once per edition: Lite checks src/main against the Lite messages.yml, Premium checks src/main and
 * src/premium against the Premium one.
 */
public class MessageKeysTest {

    private static final Pattern KEY_LITERAL = Pattern.compile(
            "\"((?:general|claim|protection|notifications|trust|flags|visuals|economy|admin|anchor|gui)\\.[a-z0-9.\\-]+)\"");

    /**
     * Loads the bundled messages.yml of the edition under test.
     *
     * @return the document
     * @throws Exception if it cannot be read
     */
    public static YamlDocument bundledMessages() throws Exception {
        try (InputStream in = MessageKeysTest.class.getResourceAsStream("/messages.yml")) {
            return YamlDocument.create(in);
        }
    }

    @Test
    void everyReferencedKeyExists() throws Exception {
        YamlDocument messages = bundledMessages();
        Set<String> referenced = new TreeSet<>();
        for (String root : System.getProperty("claimme.sources", "src/main/java").split(File.pathSeparator)) {
            collectKeys(Path.of(root), referenced);
        }
        // Keys built at runtime.
        for (String state : ClaimHomeMenu.CHUNK_STATES) {
            referenced.add("gui.home." + state + ".name");
            referenced.add("gui.home." + state + ".lore");
        }
        for (ClaimFlag flag : ClaimFlag.values()) {
            referenced.add(flag.messageKey());
            referenced.add("flags.descriptions." + flag.key());
        }
        for (ClaimRole role : ClaimRole.values()) {
            referenced.add("trust.roles." + role.key());
        }
        List<String> missing = new ArrayList<>();
        for (String key : referenced) {
            if (!messages.contains(key) || messages.isSection(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(), "messages.yml is missing: " + missing);
        assertTrue(referenced.size() > 60, "expected many keys, found " + referenced.size());
    }

    private static void collectKeys(Path root, Set<String> referenced) throws Exception {
        try (Stream<Path> files = Files.walk(root)) {
            // PluginSettings reads config.yml keys, which share some section names with messages.yml.
            for (Path file : files.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !path.getFileName().toString().equals("PluginSettings.java")).toList()) {
                Matcher matcher = KEY_LITERAL.matcher(Files.readString(file));
                while (matcher.find()) {
                    String key = matcher.group(1);
                    if (!key.endsWith(".")) {
                        referenced.add(key);
                    }
                }
            }
        }
    }
}
