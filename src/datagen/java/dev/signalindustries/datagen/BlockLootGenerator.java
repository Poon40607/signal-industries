package dev.signalindustries.datagen;

import dev.signalindustries.registry.ModBlocks;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricBlockLootTableProvider;
import net.minecraft.core.HolderLookup;

final class BlockLootGenerator extends FabricBlockLootTableProvider {
    BlockLootGenerator(FabricDataOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries);
    }

    @Override
    public void generate() {
        dropSelf(ModBlocks.SIGNAL_CABLE);
        dropSelf(ModBlocks.SIGNAL_TEST_BLOCK);
        dropSelf(ModBlocks.REDSTONE_OUTPUT);
        dropSelf(ModBlocks.LIGHT_SENSOR);
        dropSelf(ModBlocks.SOIL_MOISTURE_SENSOR);
        dropSelf(ModBlocks.TEMPERATURE_SENSOR);
        dropSelf(ModBlocks.FLUID_TANK);
        dropSelf(ModBlocks.WATER_PUMP);
    }
}
