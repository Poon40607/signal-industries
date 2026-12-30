package dev.signalindustries;

import dev.signalindustries.registry.ModBlocks;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.ResourceLocation;

/** Common entrypoint. Runs on both the client and the dedicated server. */
public final class SignalIndustries implements ModInitializer {
    public static final String MOD_ID = "signal_industries";

    @Override
    public void onInitialize() {
        ModBlocks.initialize();
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
