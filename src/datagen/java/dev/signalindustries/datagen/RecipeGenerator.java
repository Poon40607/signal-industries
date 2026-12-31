package dev.signalindustries.datagen;

import dev.signalindustries.registry.ModBlocks;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricRecipeProvider;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.ShapedRecipeBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;

/** The item in the middle tells the machines apart. The rest is a frame of metal. */
final class RecipeGenerator extends FabricRecipeProvider {
    private static final int CABLES = 12;

    RecipeGenerator(FabricDataOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries);
    }

    /** Fabric would put the recipes into the namespace of the generator, which is a mod of its own. */
    @Override
    protected ResourceLocation getRecipeIdentifier(ResourceLocation id) {
        return id;
    }

    @Override
    public void buildRecipes(RecipeOutput output) {
        ShapedRecipeBuilder.shaped(RecipeCategory.REDSTONE, ModBlocks.SIGNAL_CABLE, CABLES)
            .pattern("CCC")
            .pattern("RRR")
            .pattern("CCC")
            .define('C', Items.COPPER_INGOT)
            .define('R', Items.REDSTONE)
            .unlockedBy("has_redstone", has(Items.REDSTONE))
            .save(output);

        machine(output, ModBlocks.SIGNAL_TEST_BLOCK, Items.COPPER_INGOT, Items.LEVER);
        machine(output, ModBlocks.REDSTONE_OUTPUT, Items.COPPER_INGOT, Items.REDSTONE_TORCH);
        machine(output, ModBlocks.LIGHT_SENSOR, Items.COPPER_INGOT, Items.DAYLIGHT_DETECTOR);
        machine(output, ModBlocks.SOIL_MOISTURE_SENSOR, Items.COPPER_INGOT, Items.CLAY_BALL);
        machine(output, ModBlocks.TEMPERATURE_SENSOR, Items.COPPER_INGOT, Items.GLASS_BOTTLE);
        machine(output, ModBlocks.WATER_PUMP, Items.COPPER_INGOT, Items.PISTON);
        machine(output, ModBlocks.FLUID_TANK, Items.GLASS, Items.BUCKET);
        machine(output, ModBlocks.PROGRAMMABLE_CONTROLLER, Items.QUARTZ, Items.COMPARATOR);

        ShapedRecipeBuilder.shaped(RecipeCategory.REDSTONE, ModBlocks.SCADA_TERMINAL)
            .pattern("IGI")
            .pattern("CXC")
            .pattern("IRI")
            .define('I', Items.IRON_INGOT)
            .define('G', Items.GLASS_PANE)
            .define('C', Items.COPPER_INGOT)
            .define('X', Items.COMPARATOR)
            .define('R', Items.REDSTONE)
            .unlockedBy("has_comparator", has(Items.COMPARATOR))
            .save(output);
    }

    private static void machine(RecipeOutput output, ItemLike machine, Item sides, Item middle) {
        ShapedRecipeBuilder.shaped(RecipeCategory.REDSTONE, machine)
            .pattern("ISI")
            .pattern("SXS")
            .pattern("ISI")
            .define('I', Items.IRON_INGOT)
            .define('S', sides)
            .define('X', middle)
            .unlockedBy(getHasName(middle), has(middle))
            .save(output);
    }
}
