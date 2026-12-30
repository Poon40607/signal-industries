package dev.signalindustries.signal;

import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.util.StringUtil;
import org.jetbrains.annotations.Nullable;

/**
 * What players have set for one device at a terminal.
 *
 * @param name empty if the device has none
 * @param manualSignal replaces the signal of the device, or null
 */
public record DeviceSettings(String name, AlarmLimits limits, @Nullable AnalogSignal manualSignal) {
    public static final int MAX_NAME_LENGTH = 32;
    public static final DeviceSettings DEFAULT = new DeviceSettings("", AlarmLimits.NONE, null);

    /** Accepts every text and corrects it. */
    public DeviceSettings {
        name = StringUtil.filterText(name).strip();
        if (name.length() > MAX_NAME_LENGTH) {
            name = name.substring(0, MAX_NAME_LENGTH).strip();
        }
    }

    public DeviceSettings withManualSignal(@Nullable AnalogSignal signal) {
        return new DeviceSettings(name, limits, signal);
    }
}
