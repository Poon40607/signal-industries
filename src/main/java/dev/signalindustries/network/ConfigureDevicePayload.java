package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.core.signal.LossReaction;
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
 * @param low the lower alarm limit
 * @param high the upper alarm limit
 * @param lossReaction what it does without a signal
 */
public record ConfigureDevicePayload(int containerId, long device, String name, int low, int high, LossReaction lossReaction,
                                     boolean onDashboard) implements CustomPacketPayload {
    public static final Type<ConfigureDevicePayload> TYPE = new Type<>(SignalIndustries.id("configure_device"));

    private static final StreamCodec<ByteBuf, String> NAME = ByteBufCodecs.stringUtf8(DeviceSettings.MAX_NAME_LENGTH);

    /** Minecraft's shorter way ends at six values. */
    public static final StreamCodec<RegistryFriendlyByteBuf, ConfigureDevicePayload> CODEC =
        CustomPacketPayload.codec(ConfigureDevicePayload::write, ConfigureDevicePayload::read);

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(containerId);
        buffer.writeVarLong(device);
        NAME.encode(buffer, name);
        buffer.writeVarInt(low);
        buffer.writeVarInt(high);
        TerminalUpdatePayload.LOSS_REACTION.encode(buffer, lossReaction);
        buffer.writeBoolean(onDashboard);
    }

    private static ConfigureDevicePayload read(RegistryFriendlyByteBuf buffer) {
        return new ConfigureDevicePayload(buffer.readVarInt(), buffer.readVarLong(), NAME.decode(buffer), buffer.readVarInt(),
            buffer.readVarInt(), TerminalUpdatePayload.LOSS_REACTION.decode(buffer), buffer.readBoolean());
    }

    @Override
    public Type<ConfigureDevicePayload> type() {
        return TYPE;
    }
}
