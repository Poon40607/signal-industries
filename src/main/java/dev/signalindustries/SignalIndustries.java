package dev.signalindustries;

import dev.signalindustries.network.ModNetworking;
import dev.signalindustries.registry.ModBlockEntities;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModComponents;
import dev.signalindustries.registry.ModMenus;
import dev.signalindustries.signal.LevelSignals;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.ResourceLocation;

/** Common entrypoint. Runs on both the client and the dedicated server. */
public final class SignalIndustries implements ModInitializer {
    public static final String MOD_ID = "signal_industries";

    @Override
    public void onInitialize() {
        ModBlocks.initialize();
        ModBlockEntities.initialize();
        ModComponents.initialize();
        ModMenus.initialize();
        ModNetworking.initialize();
        LevelSignals.initialize();
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
