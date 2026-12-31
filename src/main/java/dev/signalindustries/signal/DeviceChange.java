package dev.signalindustries.signal;

import dev.signalindustries.core.signal.LossReaction;
import java.util.Optional;

/**
 * What a player wants to change at a device. The rest is empty and stays as it is, because another player may
 * have changed it meanwhile. See docs/adr/0014-several-players.md.
 *
 * @param low the lower alarm limit
 * @param high the upper alarm limit
 * @param lossReaction what the device does without a signal
 * @param onDashboard whether the terminal shows it on its dashboard
 */
public record DeviceChange(Optional<String> name, Optional<Integer> low, Optional<Integer> high,
                           Optional<LossReaction> lossReaction, Optional<Boolean> onDashboard) {
    public static final DeviceChange NOTHING =
        new DeviceChange(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

    public boolean isEmpty() {
        return equals(NOTHING);
    }

    /** The part of this change that is not in the other one, or has another value there. */
    public DeviceChange without(DeviceChange other) {
        return new DeviceChange(without(name, other.name), without(low, other.low), without(high, other.high),
            without(lossReaction, other.lossReaction), without(onDashboard, other.onDashboard));
    }

    private static <T> Optional<T> without(Optional<T> value, Optional<T> other) {
        return value.equals(other) ? Optional.empty() : value;
    }

    /** False if it is only about the terminal. */
    public boolean changesDevice() {
        return name.isPresent() || low.isPresent() || high.isPresent() || lossReaction.isPresent();
    }
}
