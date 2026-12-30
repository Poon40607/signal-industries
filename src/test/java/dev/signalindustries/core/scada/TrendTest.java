package dev.signalindustries.core.scada;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class TrendTest {
    private final Trend trend = new Trend();

    @Test
    void keepsTheNewestSamplesInOrder() {
        assertArrayEquals(new int[0], trend.samples());
        IntStream.range(0, 3).forEach(trend::add);
        assertArrayEquals(new int[] {0, 1, 2}, trend.samples());
        IntStream.range(3, Trend.LENGTH).forEach(trend::add);
        assertArrayEquals(IntStream.range(0, Trend.LENGTH).toArray(), trend.samples());
        IntStream.range(Trend.LENGTH, Trend.LENGTH + 5).forEach(trend::add);
        assertArrayEquals(IntStream.range(5, Trend.LENGTH + 5).toArray(), trend.samples());
    }
}
