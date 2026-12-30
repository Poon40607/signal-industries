package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.signal.DeviceSettings;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A client asks to change the settings of a device in the terminal whose screen is open.
 *
 * @param device its position. The server accepts it only if this terminal is connected with it.
 * @param low the lower alarm limit
 * @param high the upper alarm limit
 */
public record ConfigureDevicePayload(int containerId, long device, String name, int low, int high, boolean onDashboard)
        implements CustomPacketPayload {
    public static final Type<ConfigureDevicePayload> TYPE = new Type<>(SignalIndustries.id("configure_device"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ConfigureDevicePayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, ConfigureDevicePayload::containerId,
        ByteBufCodecs.VAR_LONG, ConfigureDevicePayload::device,
        ByteBufCodecs.stringUtf8(DeviceSettings.MAX_NAME_LENGTH), ConfigureDevicePayload::name,
        ByteBufCodecs.VAR_INT, ConfigureDevicePayload::low,
        ByteBufCodecs.VAR_INT, ConfigureDevicePayload::high,
        ByteBufCodecs.BOOL, ConfigureDevicePayload::onDashboard,
        ConfigureDevicePayload::new);

    @Override
    public Type<ConfigureDevicePayload> type() {
        return TYPE;
    }
}
