package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.menu.ControllerMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** The server tells a player who has a controller open that its program has changed. */
public record ProgramPayload(int containerId, ControllerMenu.Version program) implements CustomPacketPayload {
    public static final Type<ProgramPayload> TYPE = new Type<>(SignalIndustries.id("program"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ProgramPayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, ProgramPayload::containerId,
        ControllerMenu.Version.CODEC, ProgramPayload::program,
        ProgramPayload::new);

    @Override
    public Type<ProgramPayload> type() {
        return TYPE;
    }
}
