package dev.signalindustries.gametest;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.registry.ModBlocks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** What survival players need: they can craft every block, find its recipe, and get the block back. */
public final class RecipeGameTest implements FabricGameTest {
    private static final Item IRON = Items.IRON_INGOT;
    private static final Item COPPER = Items.COPPER_INGOT;
    private static final Item REDSTONE = Items.REDSTONE;

    /** @param unlockedBy the recipe book shows the recipe to a player who has this */
    private record Expected(int count, Item unlockedBy, List<Item> grid) {
    }

    /** Written down again here on purpose, and not read from the generated files. */
    private static final Map<Block, Expected> RECIPES = new LinkedHashMap<>();

    static {
        RECIPES.put(ModBlocks.SIGNAL_CABLE, new Expected(12, REDSTONE,
            List.of(COPPER, COPPER, COPPER, REDSTONE, REDSTONE, REDSTONE, COPPER, COPPER, COPPER)));
        RECIPES.put(ModBlocks.SIGNAL_TEST_BLOCK, machine(COPPER, Items.LEVER));
        RECIPES.put(ModBlocks.REDSTONE_OUTPUT, machine(COPPER, Items.REDSTONE_TORCH));
        RECIPES.put(ModBlocks.LIGHT_SENSOR, machine(COPPER, Items.DAYLIGHT_DETECTOR));
        RECIPES.put(ModBlocks.SOIL_MOISTURE_SENSOR, machine(COPPER, Items.CLAY_BALL));
        RECIPES.put(ModBlocks.TEMPERATURE_SENSOR, machine(COPPER, Items.GLASS_BOTTLE));
        RECIPES.put(ModBlocks.WATER_PUMP, machine(COPPER, Items.PISTON));
        RECIPES.put(ModBlocks.FLUID_TANK, machine(Items.GLASS, Items.BUCKET));
        RECIPES.put(ModBlocks.PROGRAMMABLE_CONTROLLER, machine(Items.QUARTZ, Items.COMPARATOR));
        RECIPES.put(ModBlocks.SCADA_TERMINAL, new Expected(1, Items.COMPARATOR,
            List.of(IRON, Items.GLASS_PANE, IRON, COPPER, Items.COMPARATOR, COPPER, IRON, REDSTONE, IRON)));
    }

    private static Expected machine(Item sides, Item middle) {
        return new Expected(1, middle, List.of(IRON, sides, IRON, sides, middle, sides, IRON, sides, IRON));
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void everyBlockCanBeCrafted(GameTestHelper helper) {
        List<Block> blocks = BuiltInRegistries.BLOCK.stream()
            .filter(block -> BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals(SignalIndustries.MOD_ID)
                && !(block instanceof FaultyBlock)).toList();
        for (Block block : blocks) {
            helper.assertTrue(RECIPES.containsKey(block), block + " has no recipe");
        }
        helper.assertValueEqual(RECIPES.size(), blocks.size(), "recipes");

        RECIPES.forEach((block, expected) -> {
            CraftingInput input = CraftingInput.of(3, 3, expected.grid.stream().map(ItemStack::new).toList());
            // A second one would mean that another recipe takes the same items, and the player gets one of them by chance.
            List<RecipeHolder<CraftingRecipe>> found =
                helper.getLevel().getRecipeManager().getRecipesFor(RecipeType.CRAFTING, input, helper.getLevel());
            helper.assertValueEqual(found.size(), 1, "recipes for the items of " + block);
            ItemStack result = found.getFirst().value().assemble(input, helper.getLevel().registryAccess());
            helper.assertTrue(result.is(block.asItem()), "the items of " + block + " make " + result);
            helper.assertValueEqual(result.getCount(), expected.count, "number of " + block);
        });
        helper.succeed();
    }

    @SuppressWarnings("removal") // There is no other mock player with a recipe book.
    @GameTest(template = EMPTY_STRUCTURE)
    public void theRecipeBookShowsWhatThePlayerCanUse(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        List<Block> unlocked = new ArrayList<>();
        RECIPES.forEach((block, expected) -> {
            if (expected.unlockedBy != Items.COMPARATOR || !unlocked.contains(ModBlocks.PROGRAMMABLE_CONTROLLER)) {
                helper.assertFalse(knows(player, block), block + " is known too early");
            }
            ItemStack stack = new ItemStack(expected.unlockedBy);
            player.getInventory().setItem(0, stack);
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), stack);
            helper.assertTrue(knows(player, block), block + " is not known with " + stack);
            unlocked.add(block);
        });
        player.server.getPlayerList().remove(player);
        helper.succeed();
    }

    private static boolean knows(ServerPlayer player, Block block) {
        return player.getRecipeBook().contains(BuiltInRegistries.BLOCK.getKey(block));
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void everyBlockCanBeMinedAgain(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 1));
        RECIPES.keySet().forEach(block -> {
            BlockState state = block.defaultBlockState();
            helper.getLevel().setBlockAndUpdate(pos, state);
            // Stone is the worst pickaxe that players still use at this point of the game.
            ItemStack pickaxe = new ItemStack(Items.STONE_PICKAXE);
            helper.assertTrue(!state.requiresCorrectToolForDrops() || pickaxe.isCorrectToolForDrops(state), block + " cannot be mined");
            List<ItemStack> drops = Block.getDrops(state, helper.getLevel(), pos, helper.getLevel().getBlockEntity(pos), null, pickaxe);
            helper.assertValueEqual(drops.size(), 1, "drops of " + block);
            helper.assertTrue(drops.getFirst().is(block.asItem()), block + " drops " + drops);
        });
        helper.succeed();
    }
}
