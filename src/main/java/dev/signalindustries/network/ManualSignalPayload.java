package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A client asks to control a device by hand, in the terminal whose screen is open.
 *
 * @param device its position. The server accepts it only if this terminal is connected with it.
 * @param signal the manual signal, or {@link #AUTOMATIC}
 */
public record ManualSignalPayload(int containerId, long device, int signal) implements CustomPacketPayload {
    public static final int AUTOMATIC = -1;

    public static final Type<ManualSignalPayload> TYPE = new Type<>(SignalIndustries.id("manual_signal"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ManualSignalPayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, ManualSignalPayload::containerId,
        ByteBufCodecs.VAR_LONG, ManualSignalPayload::device,
        ByteBufCodecs.VAR_INT, ManualSignalPayload::signal,
        ManualSignalPayload::new);

    @Override
    public Type<ManualSignalPayload> type() {
        return TYPE;
    }
}
