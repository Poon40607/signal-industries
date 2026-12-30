package dev.signalindustries.datagen;

import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModTags;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricTagProvider;
import net.minecraft.core.HolderLookup;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;

final class BlockTagGenerator extends FabricTagProvider.BlockTagProvider {
    BlockTagGenerator(FabricDataOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries);
    }

    @Override
    protected void addTags(HolderLookup.Provider registries) {
        getOrCreateTagBuilder(BlockTags.MINEABLE_WITH_PICKAXE)
            .add(ModBlocks.SIGNAL_TEST_BLOCK, ModBlocks.REDSTONE_OUTPUT, ModBlocks.LIGHT_SENSOR,
                ModBlocks.SOIL_MOISTURE_SENSOR, ModBlocks.TEMPERATURE_SENSOR, ModBlocks.FLUID_TANK, ModBlocks.WATER_PUMP,
                ModBlocks.PROGRAMMABLE_CONTROLLER, ModBlocks.SCADA_TERMINAL);
        // "Force" only skips the check that this mod defines the vanilla tags itself.
        getOrCreateTagBuilder(ModTags.HEAT_SOURCES)
            .add(Blocks.LAVA, Blocks.MAGMA_BLOCK, Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER)
            .forceAddTag(BlockTags.FIRE)
            .forceAddTag(BlockTags.CAMPFIRES);
        getOrCreateTagBuilder(ModTags.COLD_SOURCES)
            .add(Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW)
            .forceAddTag(BlockTags.ICE);
    }
}
