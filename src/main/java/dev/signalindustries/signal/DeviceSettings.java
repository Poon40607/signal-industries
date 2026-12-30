package dev.signalindustries.signal;

import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.core.signal.LossReaction;
import net.minecraft.util.StringUtil;
import org.jetbrains.annotations.Nullable;

/**
 * What players have set for one device at a terminal.
 *
 * @param name empty if the device has none
 * @param lossReaction what the device does without a signal; has no effect on devices that send signals
 * @param manualSignal replaces the signal of the device, or null
 */
public record DeviceSettings(String name, AlarmLimits limits, LossReaction lossReaction, @Nullable AnalogSignal manualSignal) {
    public static final int MAX_NAME_LENGTH = 32;
    public static final DeviceSettings DEFAULT = new DeviceSettings("", AlarmLimits.NONE, LossReaction.OFF, null);

    /** Accepts every name and corrects it. */
    public DeviceSettings {
        name = correctName(name);
    }

    public static String correctName(String text) {
        String name = StringUtil.filterText(text).strip();
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH).strip() : name;
    }

    public DeviceSettings withManualSignal(@Nullable AnalogSignal signal) {
        return new DeviceSettings(name, limits, lossReaction, signal);
    }
}
