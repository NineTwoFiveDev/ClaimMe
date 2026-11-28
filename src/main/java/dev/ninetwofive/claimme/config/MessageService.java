package dev.ninetwofive.claimme.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.jetbrains.annotations.NotNull;

/**
 * Renders {@code messages.yml} entries to Adventure components with MiniMessage.
 *
 * <p>Every message may use {@code <prefix>}. Callers add their own placeholders as {@link TagResolver}s;
 * anything that a player can type (names, claim names) must be passed with
 * {@link Placeholder#unparsed(String, String)} so it cannot inject formatting or click events.</p>
 *
 * <p>Instances are immutable after construction and safe to use from any thread. A reload builds a new
 * instance.</p>
 */
public final class MessageService {

    private static final String PREFIX_KEY = "prefix";

    private final MiniMessage miniMessage;
    private final Map<String, String> messages;
    private final TagResolver prefixResolver;
    private final Logger logger;
    private final Set<String> reportedMissing = ConcurrentHashMap.newKeySet();

    /**
     * Builds a message service from a loaded {@code messages.yml}.
     *
     * @param document the loaded messages document
     * @param logger   the plugin logger, used to report missing keys once each
     */
    public MessageService(@NotNull YamlDocument document, @NotNull Logger logger) {
        Objects.requireNonNull(document, "document");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.miniMessage = MiniMessage.miniMessage();
        Map<String, String> loaded = new ConcurrentHashMap<>();
        for (String route : document.getRoutesAsStrings(true)) {
            if (document.isString(route)) {
                loaded.put(route, document.getString(route));
            }
        }
        this.messages = Map.copyOf(loaded);
        String prefix = messages.getOrDefault(PREFIX_KEY, "");
        this.prefixResolver = Placeholder.parsed(PREFIX_KEY, prefix);
    }

    /**
     * Returns the shared MiniMessage instance, for item names and lore defined in {@code config.yml}.
     *
     * @return the MiniMessage parser
     */
    public @NotNull MiniMessage miniMessage() {
        return miniMessage;
    }

    /**
     * Renders a message.
     *
     * @param key       the dotted key, for example {@code claim.created}
     * @param resolvers placeholders for this message
     * @return the component, or empty if the server owner blanked the message
     */
    public @NotNull Optional<Component> render(@NotNull String key, @NotNull TagResolver... resolvers) {
        Objects.requireNonNull(key, "key");
        String raw = messages.get(key);
        if (raw == null) {
            if (reportedMissing.add(key)) {
                logger.warning("messages.yml is missing '" + key + "'. Delete the key's parent section to restore it.");
            }
            return Optional.of(Component.text(key));
        }
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(miniMessage.deserialize(raw, TagResolver.resolver(prefixResolver, TagResolver.resolver(resolvers))));
    }

    /**
     * Renders a message, returning an empty component if it is blank. Use for GUI text that must exist.
     *
     * @param key       the dotted key
     * @param resolvers placeholders for this message
     * @return the component
     */
    public @NotNull Component component(@NotNull String key, @NotNull TagResolver... resolvers) {
        return render(key, resolvers).orElse(Component.empty());
    }

    /**
     * Sends a chat message, unless it is blank.
     *
     * <p>On Folia, call this from the recipient's entity thread (or for the console, any thread).</p>
     *
     * @param audience  the recipient
     * @param key       the dotted key
     * @param resolvers placeholders for this message
     */
    public void send(@NotNull Audience audience, @NotNull String key, @NotNull TagResolver... resolvers) {
        Objects.requireNonNull(audience, "audience");
        render(key, resolvers).ifPresent(audience::sendMessage);
    }

    /**
     * Sends an ActionBar message, unless it is blank.
     *
     * @param audience  the recipient
     * @param key       the dotted key
     * @param resolvers placeholders for this message
     */
    public void sendActionBar(@NotNull Audience audience, @NotNull String key, @NotNull TagResolver... resolvers) {
        Objects.requireNonNull(audience, "audience");
        render(key, resolvers).ifPresent(audience::sendActionBar);
    }

    /**
     * Returns whether a key exists in {@code messages.yml}.
     *
     * @param key the dotted key
     * @return {@code true} if present
     */
    public boolean has(@NotNull String key) {
        return messages.containsKey(key);
    }
}
