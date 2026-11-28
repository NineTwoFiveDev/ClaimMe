package dev.ninetwofive.claimme.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EconomyMathTest {

    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    @Test
    void refundsAreAShareOfThePrice() {
        assertEquals(150.0, EconomyMath.refund(100.0, 0.5, 3));
        assertEquals(0.0, EconomyMath.refund(100.0, -1.0, 3), "negative ratio is clamped");
        assertEquals(300.0, EconomyMath.refund(100.0, 7.0, 3), "a refund never exceeds the price");
        assertEquals(0.0, EconomyMath.refund(-5.0, 0.5, 3));
    }

    @Test
    void amountsAreRoundedToCents() {
        assertEquals(0.3, EconomyMath.upkeep(0.1, 3));
        assertEquals(12.35, EconomyMath.cents(12.345));
    }

    @Test
    void upkeepIsDueOneIntervalAfterCreationOrLastPayment() {
        long created = 1_000 * DAY;
        assertFalse(UpkeepRules.isDue(0, created, created + 23 * HOUR, DAY));
        assertTrue(UpkeepRules.isDue(0, created, created + DAY, DAY));
        assertFalse(UpkeepRules.isDue(created + DAY, created, created + DAY + HOUR, DAY));
        assertTrue(UpkeepRules.isDue(created + DAY, created, created + 2 * DAY, DAY));
    }

    @Test
    void claimsAreReleasedOnlyAfterTheGracePeriod() {
        long missed = 50 * DAY;
        assertFalse(UpkeepRules.isPastGrace(0, missed + 10 * DAY, 3 * DAY), "paid claims are never released");
        assertFalse(UpkeepRules.isPastGrace(missed, missed + 2 * DAY, 3 * DAY));
        assertTrue(UpkeepRules.isPastGrace(missed, missed + 3 * DAY, 3 * DAY));
        assertEquals(3, UpkeepRules.daysLeft(missed, missed, 3 * DAY));
        assertEquals(1, UpkeepRules.daysLeft(missed, missed + 2 * DAY + HOUR, 3 * DAY));
        assertEquals(0, UpkeepRules.daysLeft(missed, missed + 4 * DAY, 3 * DAY));
    }

    @Test
    void inactivityCountsFromLastSeenOrCreation() {
        long now = 500 * DAY;
        assertTrue(UpkeepRules.isInactive(now - 61 * DAY, now - 100 * DAY, now, 60));
        assertFalse(UpkeepRules.isInactive(now - 59 * DAY, now - 100 * DAY, now, 60));
        assertFalse(UpkeepRules.isInactive(0, now - DAY, now, 60), "a fresh import is not released at once");
        assertFalse(UpkeepRules.isInactive(0, 0, now, 0), "0 days disables expiry");
    }
}
