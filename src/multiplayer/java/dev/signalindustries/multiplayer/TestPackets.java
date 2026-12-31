package dev.signalindustries.multiplayer;

import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** How the server tells a client what its player does, and what the client answers. */
final class TestPackets {
    private TestPackets() {
    }

    static void register() {
        PayloadTypeRegistry.playS2C().register(Command.TYPE, Command.CODEC);
        PayloadTypeRegistry.playC2S().register(Answer.TYPE, Answer.CODEC);
    }

    /** @param words the name of the command and its arguments, see {@link RemoteControl} */
    record Command(int id, List<String> words) implements CustomPacketPayload {
        static final Type<Command> TYPE = new Type<>(location("command"));
        static final StreamCodec<RegistryFriendlyByteBuf, Command> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Command::id,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Command::words,
            Command::new);

        @Override
        public Type<Command> type() {
            return TYPE;
        }
    }

    /** @param done false if the player could not do it; the text then says why */
    record Answer(int id, boolean done, String text) implements CustomPacketPayload {
        static final Type<Answer> TYPE = new Type<>(location("answer"));
        static final StreamCodec<RegistryFriendlyByteBuf, Answer> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Answer::id,
            ByteBufCodecs.BOOL, Answer::done,
            ByteBufCodecs.STRING_UTF8, Answer::text,
            Answer::new);

        @Override
        public Type<Answer> type() {
            return TYPE;
        }
    }

    private static ResourceLocation location(String path) {
        return ResourceLocation.fromNamespaceAndPath("signal_industries_multiplayer", path);
    }
}
