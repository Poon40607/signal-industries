package dev.signalindustries.core.network;

import java.util.Objects;

/** Describes one port of a device: whether it reads or drives the network, and on which channel. */
public record PortSpec(Direction direction, int channel) {
    public enum Direction { INPUT, OUTPUT }

    public PortSpec {
        Objects.requireNonNull(direction);
        Objects.checkIndex(channel, SignalEngine.CHANNELS);
    }

    public static PortSpec input(int channel) {
        return new PortSpec(Direction.INPUT, channel);
    }

    public static PortSpec output(int channel) {
        return new PortSpec(Direction.OUTPUT, channel);
    }
}
