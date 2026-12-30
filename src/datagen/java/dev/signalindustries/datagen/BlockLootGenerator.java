package dev.signalindustries.datagen;

import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModComponents;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricBlockLootTableProvider;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.CopyComponentsFunction;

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
        dropSelf(ModBlocks.SCADA_TERMINAL);
        add(ModBlocks.PROGRAMMABLE_CONTROLLER, this::dropWithProgram);
    }

    private LootTable.Builder dropWithProgram(Block block) {
        return LootTable.lootTable().withPool(applyExplosionCondition(block, LootPool.lootPool()
            .add(LootItem.lootTableItem(block)
                .apply(CopyComponentsFunction.copyComponents(CopyComponentsFunction.Source.BLOCK_ENTITY)
                    .include(ModComponents.PROGRAM)))));
    }
}
