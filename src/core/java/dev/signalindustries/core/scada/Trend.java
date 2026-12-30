package dev.signalindustries.core.scada;

import java.util.Arrays;

/** The most recent samples of one signal, for a graph. */
public final class Trend {
    /** Two minutes, with a sample every 10 ticks. */
    public static final int LENGTH = 240;
    /** Stands for a moment in which the device was not connected. */
    public static final int GAP = -1;

    private final int[] samples = new int[LENGTH];
    private int next;
    private int size;

    public void add(int sample) {
        samples[next] = sample;
        next = (next + 1) % LENGTH;
        size = Math.min(size + 1, LENGTH);
    }

    /** A copy. The oldest sample comes first. */
    public int[] samples() {
        if (size < LENGTH) {
            return Arrays.copyOf(samples, size);
        }
        int[] ordered = new int[LENGTH];
        System.arraycopy(samples, next, ordered, 0, LENGTH - next);
        System.arraycopy(samples, 0, ordered, LENGTH - next, next);
        return ordered;
    }
}
