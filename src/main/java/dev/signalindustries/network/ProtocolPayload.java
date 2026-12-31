package dev.signalindustries.network;

import dev.signalindustries.SignalIndustries;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Nobody sends this. A client that can receive it has this mod, with the same {@link #VERSION} of its packets, and
 * Fabric tells the server so before the player joins. See docs/adr/0014-several-players.md.
 */
public record ProtocolPayload() implements CustomPacketPayload {
    /** Has to change whenever a packet, a menu or the list of blocks and items changes. */
    private static final int VERSION = 1;

    public static final Type<ProtocolPayload> TYPE = new Type<>(SignalIndustries.id("protocol_" + VERSION));

    static void initialize() {
        PayloadTypeRegistry.configurationS2C().register(TYPE, StreamCodec.<FriendlyByteBuf, ProtocolPayload>unit(new ProtocolPayload()));
        // Before Fabric compares the blocks and items. Its message does not say which mod is missing.
        ServerConfigurationConnectionEvents.BEFORE_CONFIGURE.register((handler, server) -> {
            if (!ServerConfigurationNetworking.canSend(handler, TYPE)) {
                handler.disconnect(refusal());
            }
        });
    }

    /** A client without the mod does not have its translations either. */
    static Component refusal() {
        String version = FabricLoader.getInstance().getModContainer(SignalIndustries.MOD_ID).orElseThrow()
            .getMetadata().getVersion().getFriendlyString();
        return Component.literal("This server needs the mod Signal Industries " + version + ".");
    }

    @Override
    public Type<ProtocolPayload> type() {
        return TYPE;
    }
}
