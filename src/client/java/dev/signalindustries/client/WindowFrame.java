package dev.signalindustries.client;

import net.minecraft.client.gui.GuiGraphics;

/** Draws a window like those of vanilla containers, but in any size. */
final class WindowFrame {
    static final int TEXT_COLOR = 0xFF404040;
    static final int GOOD_COLOR = 0xFF1F6B2A;
    static final int BAD_COLOR = 0xFFA00000;
    /** For something unusual that a player has to know, but that is not an error. */
    static final int NOTICE_COLOR = 0xFF8A4B00;

    private WindowFrame() {
    }

    static void draw(GuiGraphics graphics, int left, int top, int width, int height) {
        int right = left + width;
        int bottom = top + height;
        graphics.fill(left - 1, top - 1, right + 1, bottom + 1, 0xFF000000);
        graphics.fill(left, top, right, bottom, 0xFFFFFFFF);
        graphics.fill(left + 2, top + 2, right, bottom, 0xFF555555);
        graphics.fill(left + 2, top + 2, right - 2, bottom - 2, 0xFFC6C6C6);
    }

    /** A small square in the color of a channel. */
    static void drawChannel(GuiGraphics graphics, int left, int top, int color) {
        graphics.fill(left, top, left + 7, top + 7, 0xFF373737);
        graphics.fill(left + 1, top + 1, left + 6, top + 6, color);
    }
}
