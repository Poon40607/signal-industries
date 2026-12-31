package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.signal.DeviceChange;
import dev.signalindustries.signal.DeviceSettings;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A client asks to change the settings of a device in the terminal whose screen is open.
 *
 * @param device its position. The server accepts it only if this terminal is connected with it.
 */
public record ConfigureDevicePayload(int containerId, long device, DeviceChange change) implements CustomPacketPayload {
    public static final Type<ConfigureDevicePayload> TYPE = new Type<>(SignalIndustries.id("configure_device"));

    private static final StreamCodec<ByteBuf, DeviceChange> CHANGE = StreamCodec.composite(
        ByteBufCodecs.optional(ByteBufCodecs.stringUtf8(DeviceSettings.MAX_NAME_LENGTH)), DeviceChange::name,
        ByteBufCodecs.optional(ByteBufCodecs.VAR_INT), DeviceChange::low,
        ByteBufCodecs.optional(ByteBufCodecs.VAR_INT), DeviceChange::high,
        ByteBufCodecs.optional(TerminalUpdatePayload.LOSS_REACTION), DeviceChange::lossReaction,
        ByteBufCodecs.optional(ByteBufCodecs.BOOL), DeviceChange::onDashboard,
        DeviceChange::new);

    public static final StreamCodec<RegistryFriendlyByteBuf, ConfigureDevicePayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, ConfigureDevicePayload::containerId,
        ByteBufCodecs.VAR_LONG, ConfigureDevicePayload::device,
        CHANGE, ConfigureDevicePayload::change,
        ConfigureDevicePayload::new);

    @Override
    public Type<ConfigureDevicePayload> type() {
        return TYPE;
    }
}
