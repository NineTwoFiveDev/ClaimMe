package dev.ninetwofive.claimme.economy;

/**
 * Money arithmetic, kept pure so it can be unit-tested. Amounts are rounded to cents so economy plugins
 * never see values like {@code 12.000000000001}.
 */
public final class EconomyMath {

    private EconomyMath() {
    }

    /**
     * Returns the refund for unclaiming chunks.
     *
     * @param pricePerChunk claim price per chunk
     * @param ratio         refund share, clamped to 0..1
     * @param chunks        number of chunks
     * @return the refund, never negative
     */
    public static double refund(double pricePerChunk, double ratio, int chunks) {
        double clamped = Math.max(0.0, Math.min(1.0, ratio));
        return cents(Math.max(0.0, pricePerChunk) * clamped * Math.max(0, chunks));
    }

    /**
     * Returns the upkeep for some chunks for one interval.
     *
     * @param costPerChunk upkeep per chunk
     * @param chunks       number of chunks
     * @return the amount, never negative
     */
    public static double upkeep(double costPerChunk, int chunks) {
        return cents(Math.max(0.0, costPerChunk) * Math.max(0, chunks));
    }

    /**
     * Rounds to two decimals, half up.
     *
     * @param amount the amount
     * @return the rounded amount
     */
    public static double cents(double amount) {
        return Math.round(amount * 100.0) / 100.0;
    }
}
