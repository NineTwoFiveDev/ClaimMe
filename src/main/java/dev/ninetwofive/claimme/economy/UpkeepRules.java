package dev.ninetwofive.claimme.economy;

/**
 * The timing rules behind upkeep and inactivity expiry, kept pure so they can be unit-tested.
 * All times are epoch milliseconds.
 */
public final class UpkeepRules {

    private UpkeepRules() {
    }

    /**
     * Returns whether a claim's upkeep is due.
     *
     * @param paidAt     when upkeep was last settled, or {@code 0} for never
     * @param createdAt  when the claim was created
     * @param now        the current time
     * @param intervalMs the upkeep interval
     * @return {@code true} if an interval has passed since the last settlement (or since creation)
     */
    public static boolean isDue(long paidAt, long createdAt, long now, long intervalMs) {
        long since = paidAt > 0 ? paidAt : createdAt;
        return now - since >= intervalMs;
    }

    /**
     * Returns whether unpaid upkeep has run past the grace period.
     *
     * @param unpaidSince since when upkeep has been unpaid, or {@code 0} if paid
     * @param now         the current time
     * @param graceMs     the grace period
     * @return {@code true} if the claim should be released
     */
    public static boolean isPastGrace(long unpaidSince, long now, long graceMs) {
        return unpaidSince > 0 && now - unpaidSince >= graceMs;
    }

    /**
     * Returns the whole days left before a claim with unpaid upkeep is released, rounded up.
     *
     * @param unpaidSince since when upkeep has been unpaid
     * @param now         the current time
     * @param graceMs     the grace period
     * @return days left, at least {@code 0}
     */
    public static long daysLeft(long unpaidSince, long now, long graceMs) {
        long left = unpaidSince + graceMs - now;
        if (left <= 0) {
            return 0;
        }
        long day = 86_400_000L;
        return (left + day - 1) / day;
    }

    /**
     * Returns whether an owner has been away long enough for their claims to expire.
     *
     * @param lastSeen     when the owner was last online, or {@code 0} if never on this server
     * @param createdAt    when the claim was created; counts as activity, so new or imported claims of
     *                     players who never joined are not released straight away
     * @param now          the current time
     * @param inactiveDays days of absence before expiry; {@code 0} or less never expires
     * @return {@code true} if the claim should be released
     */
    public static boolean isInactive(long lastSeen, long createdAt, long now, int inactiveDays) {
        if (inactiveDays <= 0) {
            return false;
        }
        long reference = Math.max(lastSeen, createdAt);
        return now - reference >= inactiveDays * 86_400_000L;
    }
}
