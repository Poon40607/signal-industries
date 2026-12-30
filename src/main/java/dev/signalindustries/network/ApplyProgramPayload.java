package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.core.plc.Program;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * A client asks to change the program of the controller whose screen is open.
 *
 * @param containerId of the open screen; there is no position, so a client cannot name another block
 * @param revision of the program that the player has edited
 */
public record ApplyProgramPayload(int containerId, int revision, String source) implements CustomPacketPayload {
    public static final Type<ApplyProgramPayload> TYPE = new Type<>(SignalIndustries.id("apply_program"));

    /** Refuses a text that is too long while reading it. */
    public static final StreamCodec<RegistryFriendlyByteBuf, ApplyProgramPayload> CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_INT, ApplyProgramPayload::containerId,
        ByteBufCodecs.VAR_INT, ApplyProgramPayload::revision,
        ByteBufCodecs.stringUtf8(Program.MAX_LENGTH), ApplyProgramPayload::source,
        ApplyProgramPayload::new);

    @Override
    public Type<ApplyProgramPayload> type() {
        return TYPE;
    }
}
