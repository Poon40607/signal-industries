package dev.signalindustries.registry;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.block.SignalTestBlock;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/** Block registrations. Registry ids are stored in saved worlds, so do not rename them. */
public final class ModBlocks {
    public static final Block SIGNAL_TEST_BLOCK = register("signal_test_block",
        new SignalTestBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL)
            .strength(3.0F, 6.0F)
            .sound(SoundType.METAL)
            .requiresCorrectToolForDrops()
            // A conducting block would relay power received from its neighbours, which would
            // corrupt the test signal. Vanilla's redstone block opts out for the same reason.
            .isRedstoneConductor((state, level, pos) -> false)));

    private ModBlocks() {
    }

    /** Loads this class, which registers the blocks above, and adds them to the creative menu. */
    public static void initialize() {
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.REDSTONE_BLOCKS)
            .register(entries -> entries.accept(SIGNAL_TEST_BLOCK));
    }

    private static Block register(String name, Block block) {
        ResourceLocation id = SignalIndustries.id(name);
        Registry.register(BuiltInRegistries.BLOCK, id, block);
        Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties()));
        return block;
    }
}
