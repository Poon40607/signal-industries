package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A client asks to remove a missing device from the terminal whose screen is open.
 *
 * @param device its position. The server accepts it only if this terminal misses it.
 */
public record ForgetDevicePayload(int containerId, long device) implements CustomPacketPayload {
    public static final Type<ForgetDevicePayload> TYPE = new Type<>(SignalIndustries.id("forget_device"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ForgetDevicePayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, ForgetDevicePayload::containerId,
        ByteBufCodecs.VAR_LONG, ForgetDevicePayload::device,
        ForgetDevicePayload::new);

    @Override
    public Type<ForgetDevicePayload> type() {
        return TYPE;
    }
}
