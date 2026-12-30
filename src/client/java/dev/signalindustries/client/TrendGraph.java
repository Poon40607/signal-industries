package dev.signalindustries.client;

import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.scada.Trend;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.client.gui.GuiGraphics;

/** Draws the last two minutes of a signal. The newest sample is on the right. */
final class TrendGraph {
    private static final int BACKGROUND = 0xFF12161A;
    private static final int LINE = 0xFF3DDC6A;
    private static final int LIMIT = 0xFFB03A30;
    private static final int GRID = 0xFF2B333B;

    private TrendGraph() {
    }

    static void draw(GuiGraphics graphics, int left, int top, int width, int height, int[] samples, AlarmLimits limits) {
        graphics.fill(left, top, left + width, top + height, BACKGROUND);
        graphics.fill(left, top + height / 2, left + width, top + height / 2 + 1, GRID);
        if (limits.low() > AnalogSignal.MIN_VALUE) {
            int y = top + row(limits.low(), height);
            graphics.fill(left, y, left + width, y + 1, LIMIT);
        }
        if (limits.high() < AnalogSignal.MAX_VALUE) {
            int y = top + row(limits.high(), height);
            graphics.fill(left, y, left + width, y + 1, LIMIT);
        }

        // Neighbouring columns with the same height become one rectangle, because each one is a draw call.
        int previous = Trend.GAP;
        int start = 0;
        for (int column = 0; column <= width; column++) {
            int current = column == width ? Trend.GAP : height(samples, column, width, height);
            if (current == previous) {
                continue;
            }
            if (previous != Trend.GAP) {
                graphics.fill(left + start, top + previous, left + column, top + previous + 1, LINE);
                if (current != Trend.GAP) {
                    graphics.fill(left + column, top + Math.min(previous, current), left + column + 1,
                        top + Math.max(previous, current) + 1, LINE);
                }
            }
            previous = current;
            start = column;
        }
    }

    /** The row of the line in this column, or {@link Trend#GAP}. */
    private static int height(int[] samples, int column, int width, int height) {
        int index = samples.length - Trend.LENGTH + column * Trend.LENGTH / width;
        return index < 0 || samples[index] == Trend.GAP ? Trend.GAP : row(samples[index], height);
    }

    private static int row(int signal, int height) {
        return (height - 1) * (AnalogSignal.MAX_VALUE - signal) / AnalogSignal.MAX_VALUE;
    }
}
