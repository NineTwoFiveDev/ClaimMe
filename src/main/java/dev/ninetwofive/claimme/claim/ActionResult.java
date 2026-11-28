package dev.ninetwofive.claimme.claim;

import dev.ninetwofive.claimme.model.Claim;
import java.util.Objects;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The outcome of a player's claim action: whether it worked, the message to show them, and the claim it
 * affected.
 *
 * @param success      whether the action happened
 * @param messageKey   the {@code messages.yml} key describing the outcome
 * @param placeholders placeholders for that message
 * @param claim        the claim acted on, if any
 */
public record ActionResult(boolean success, @NotNull String messageKey, @NotNull TagResolver placeholders,
                           @Nullable Claim claim) {

    /**
     * Validates the record.
     */
    public ActionResult {
        Objects.requireNonNull(messageKey, "messageKey");
        Objects.requireNonNull(placeholders, "placeholders");
    }

    /**
     * Creates a successful result.
     *
     * @param messageKey   the message key
     * @param claim        the claim acted on
     * @param placeholders message placeholders
     * @return the result
     */
    public static @NotNull ActionResult ok(@NotNull String messageKey, @Nullable Claim claim,
                                           @NotNull TagResolver... placeholders) {
        return new ActionResult(true, messageKey, TagResolver.resolver(placeholders), claim);
    }

    /**
     * Creates a failed result.
     *
     * @param messageKey   the message key
     * @param placeholders message placeholders
     * @return the result
     */
    public static @NotNull ActionResult fail(@NotNull String messageKey, @NotNull TagResolver... placeholders) {
        return new ActionResult(false, messageKey, TagResolver.resolver(placeholders), null);
    }
}
