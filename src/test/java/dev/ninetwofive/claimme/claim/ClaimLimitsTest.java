package dev.ninetwofive.claimme.claim;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class ClaimLimitsTest {

    private static final long HOUR = 60 * ClaimLimits.TICKS_PER_MINUTE;

    @Test
    void startingPlusEarnedCappedAtMax() {
        assertEquals(4, ClaimLimits.maxChunks(4, 1, 60, 0, 64, OptionalInt.empty()));
        assertEquals(4, ClaimLimits.maxChunks(4, 1, 60, HOUR - 1, 64, OptionalInt.empty()), "only full hours count");
        assertEquals(14, ClaimLimits.maxChunks(4, 1, 60, 10 * HOUR, 64, OptionalInt.empty()));
        assertEquals(64, ClaimLimits.maxChunks(4, 1, 60, 1_000 * HOUR, 64, OptionalInt.empty()));
        assertEquals(1_004, ClaimLimits.maxChunks(4, 1, 60, 1_000 * HOUR, 0, OptionalInt.empty()), "0 means no cap");
    }

    @Test
    void permissionOverridesEverything() {
        assertEquals(200, ClaimLimits.maxChunks(4, 1, 60, 0, 64, OptionalInt.of(200)));
        assertEquals(ClaimLimits.UNLIMITED, ClaimLimits.maxChunks(4, 1, 60, 0, 64, OptionalInt.of(0)));
        assertEquals(10, ClaimLimits.maxClaims(5, OptionalInt.of(10)));
        assertEquals(5, ClaimLimits.maxClaims(5, OptionalInt.empty()));
        assertEquals(ClaimLimits.UNLIMITED, ClaimLimits.maxClaims(0, OptionalInt.empty()));
    }

    @Test
    void hugePlayTimeDoesNotOverflow() {
        assertEquals(Integer.MAX_VALUE - 1, ClaimLimits.maxChunks(4, 1_000_000, 60, Long.MAX_VALUE, 0, OptionalInt.empty()));
    }

    @Test
    void formatsUnlimited() {
        assertEquals("∞", ClaimLimits.format(ClaimLimits.UNLIMITED));
        assertEquals("7", ClaimLimits.format(7));
    }

    @Test
    void intervalIsConfigurableInMinutes() {
        long minute = ClaimLimits.TICKS_PER_MINUTE;
        assertEquals(4, ClaimLimits.maxChunks(4, 1, 15, 14 * minute, 0, OptionalInt.empty()));
        assertEquals(5, ClaimLimits.maxChunks(4, 1, 15, 15 * minute, 0, OptionalInt.empty()));
        assertEquals(12, ClaimLimits.maxChunks(4, 2, 15, 60 * minute, 0, OptionalInt.empty()), "2 chunks every 15 minutes");
        assertEquals(5, ClaimLimits.maxChunks(4, 1, 0, minute, 0, OptionalInt.empty()), "0 minutes is treated as 1");
    }
}
