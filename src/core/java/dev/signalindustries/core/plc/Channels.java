package dev.signalindustries.core.plc;

import java.util.List;

/** The names of the 16 channels in programs. They are Minecraft's dye colors in the order of their ids. */
public final class Channels {
    public static final List<String> NAMES = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime",
        "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");

    private Channels() {
    }
}
