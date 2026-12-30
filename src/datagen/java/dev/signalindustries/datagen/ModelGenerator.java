package dev.signalindustries.datagen;

import dev.signalindustries.block.SignalTestBlock;
import dev.signalindustries.registry.ModBlocks;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricModelProvider;
import net.minecraft.data.models.BlockModelGenerators;
import net.minecraft.data.models.ItemModelGenerators;
import net.minecraft.data.models.blockstates.MultiVariantGenerator;
import net.minecraft.data.models.blockstates.PropertyDispatch;
import net.minecraft.data.models.blockstates.Variant;
import net.minecraft.data.models.blockstates.VariantProperties;
import net.minecraft.data.models.model.ModelTemplates;
import net.minecraft.data.models.model.TextureMapping;
import net.minecraft.data.models.model.TextureSlot;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

final class ModelGenerator extends FabricModelProvider {
    ModelGenerator(FabricDataOutput output) {
        super(output);
    }

    @Override
    public void generateBlockStateModels(BlockModelGenerators generators) {
        Block block = ModBlocks.SIGNAL_TEST_BLOCK;
        generators.blockStateOutput.accept(MultiVariantGenerator.multiVariant(block)
            .with(PropertyDispatch.property(SignalTestBlock.POWER).generate(power -> Variant.variant()
                .with(VariantProperties.MODEL, createLevelModel(generators, block, power)))));
        generators.delegateItemModel(block, levelModel(block, 0));
    }

    private static ResourceLocation createLevelModel(BlockModelGenerators generators, Block block, int power) {
        TextureMapping textures = new TextureMapping()
            .put(TextureSlot.SIDE, TextureMapping.getBlockTexture(block, "_side_" + power))
            .put(TextureSlot.END, TextureMapping.getBlockTexture(block, "_end"));
        return ModelTemplates.CUBE_COLUMN.create(levelModel(block, power), textures, generators.modelOutput);
    }

    private static ResourceLocation levelModel(Block block, int power) {
        return TextureMapping.getBlockTexture(block, "_" + power);
    }

    @Override
    public void generateItemModels(ItemModelGenerators generators) {
    }
}
