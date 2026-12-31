package dev.signalindustries.network;

/**
 * How often a player may send requests: a few at once, and after that one per {@link #INTERVAL}. A slow connection
 * can hold requests back and then deliver several together, although the player sent them with pauses.
 *
 * <p>Measures time and not ticks. On an overloaded server a tick takes longer, but players do not click more slowly.
 * See docs/adr/0014-several-players.md.
 */
public final class RequestLimit {
    public static final int MAX_AT_ONCE = 3;
    /** In milliseconds. */
    public static final int INTERVAL = 500;

    /** When all requests so far are paid for, if each one costs an interval. */
    private long paidAt = Long.MIN_VALUE;

    /**
     * Counts the request if it is allowed. The others do not count, so that waiting always helps.
     *
     * @param now in milliseconds, from a clock that never goes back
     */
    boolean allows(long now) {
        long start = Math.max(now, paidAt);
        if (start - now > (MAX_AT_ONCE - 1) * INTERVAL) {
            return false;
        }
        paidAt = start + INTERVAL;
        return true;
    }
}
