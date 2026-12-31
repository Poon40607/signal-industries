package dev.signalindustries.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RequestLimitTest {
    private static final int SCREEN_INTERVAL = ModNetworking.TICKS_BETWEEN_REQUESTS * 50;

    private final RequestLimit limit = new RequestLimit();

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 1_000_000, -5_000, Long.MAX_VALUE / 2, Long.MIN_VALUE / 2})
    void someRequestsAtOnceAreAllowed(long now) {
        for (int i = 0; i < RequestLimit.MAX_AT_ONCE; i++) {
            assertTrue(limit.allows(now), "request " + i);
        }
        assertFalse(limit.allows(now));
        assertFalse(limit.allows(now + RequestLimit.INTERVAL - 1));
        assertTrue(limit.allows(now + RequestLimit.INTERVAL));
        assertFalse(limit.allows(now + RequestLimit.INTERVAL));
    }

    @Test
    void aPauseDoesNotSaveUpMoreRequests() {
        assertTrue(limit.allows(0));
        assertEquals(RequestLimit.MAX_AT_ONCE, IntStream.range(0, 100).filter(i -> limit.allows(1_000_000)).count());
    }

    @Test
    void aFloodGetsNoMoreThanTheAverage() {
        int seconds = 60;
        long allowed = LongStream.range(0, seconds * 1000).filter(limit::allows).count();
        assertEquals(RequestLimit.MAX_AT_ONCE + (seconds * 1000 - 1) / RequestLimit.INTERVAL, allowed);
    }

    /** The screens wait for the answer, and for their own interval. The way there and back takes any time. */
    @ParameterizedTest
    @ValueSource(ints = {1, 100, 1_000, 10_000})
    void screensAreNeverRefused(int longestWay) {
        Random random = new Random(longestWay);
        long sent = 0;
        for (int i = 0; i < 100_000; i++) {
            long arrived = sent + random.nextInt(longestWay);
            assertTrue(limit.allows(arrived), "request " + i);
            sent = Math.max(sent + SCREEN_INTERVAL, arrived + random.nextInt(longestWay));
        }
    }
}
