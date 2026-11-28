package dev.ninetwofive.claimme.claim;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class ClaimLimitsTest {

    private static final long HOUR = ClaimLimits.TICKS_PER_HOUR;

    @Test
    void startingPlusEarnedCappedAtMax() {
        assertEquals(4, ClaimLimits.maxChunks(4, 1, 0, 64, OptionalInt.empty()));
        assertEquals(4, ClaimLimits.maxChunks(4, 1, HOUR - 1, 64, OptionalInt.empty()), "only full hours count");
        assertEquals(14, ClaimLimits.maxChunks(4, 1, 10 * HOUR, 64, OptionalInt.empty()));
        assertEquals(64, ClaimLimits.maxChunks(4, 1, 1_000 * HOUR, 64, OptionalInt.empty()));
        assertEquals(1_004, ClaimLimits.maxChunks(4, 1, 1_000 * HOUR, 0, OptionalInt.empty()), "0 means no cap");
    }

    @Test
    void permissionOverridesEverything() {
        assertEquals(200, ClaimLimits.maxChunks(4, 1, 0, 64, OptionalInt.of(200)));
        assertEquals(ClaimLimits.UNLIMITED, ClaimLimits.maxChunks(4, 1, 0, 64, OptionalInt.of(0)));
        assertEquals(10, ClaimLimits.maxClaims(5, OptionalInt.of(10)));
        assertEquals(5, ClaimLimits.maxClaims(5, OptionalInt.empty()));
        assertEquals(ClaimLimits.UNLIMITED, ClaimLimits.maxClaims(0, OptionalInt.empty()));
    }

    @Test
    void hugePlayTimeDoesNotOverflow() {
        assertEquals(Integer.MAX_VALUE - 1, ClaimLimits.maxChunks(4, 1_000_000, Long.MAX_VALUE, 0, OptionalInt.empty()));
    }

    @Test
    void formatsUnlimited() {
        assertEquals("∞", ClaimLimits.format(ClaimLimits.UNLIMITED));
        assertEquals("7", ClaimLimits.format(7));
    }
}
