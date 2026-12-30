package dev.signalindustries.registry;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.block.ControllerBlock;
import dev.signalindustries.block.FluidTankBlock;
import dev.signalindustries.block.LightSensorBlock;
import dev.signalindustries.block.RedstoneOutputBlock;
import dev.signalindustries.block.SignalCableBlock;
import dev.signalindustries.block.SignalTestBlock;
import dev.signalindustries.block.SoilMoistureSensorBlock;
import dev.signalindustries.block.TemperatureSensorBlock;
import dev.signalindustries.block.TerminalBlock;
import dev.signalindustries.block.WaterPumpBlock;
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
    public static final Block SIGNAL_CABLE = register("signal_cable",
        new SignalCableBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLACK)
            .strength(0.3F)
            .sound(SoundType.WOOL)
            .noOcclusion()
            // Otherwise flowing water would break the thin cable like redstone dust.
            .forceSolidOn()));
    public static final Block SIGNAL_TEST_BLOCK = register("signal_test_block",
        new SignalTestBlock(deviceProperties()));
    public static final Block REDSTONE_OUTPUT = register("redstone_output",
        new RedstoneOutputBlock(deviceProperties()));

    public static final Block LIGHT_SENSOR = register("light_sensor",
        new LightSensorBlock(deviceProperties()));
    public static final Block SOIL_MOISTURE_SENSOR = register("soil_moisture_sensor",
        new SoilMoistureSensorBlock(deviceProperties()));
    public static final Block TEMPERATURE_SENSOR = register("temperature_sensor",
        new TemperatureSensorBlock(deviceProperties()));
    public static final Block FLUID_TANK = register("fluid_tank",
        new FluidTankBlock(deviceProperties().noOcclusion()));
    public static final Block WATER_PUMP = register("water_pump",
        new WaterPumpBlock(deviceProperties()));
    public static final Block PROGRAMMABLE_CONTROLLER = register("programmable_controller",
        new ControllerBlock(deviceProperties()));
    public static final Block SCADA_TERMINAL = register("scada_terminal",
        new TerminalBlock(deviceProperties()));

    private ModBlocks() {
    }

    /** Loads this class, which registers the blocks above, and adds them to the creative menu. */
    public static void initialize() {
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.REDSTONE_BLOCKS).register(entries -> {
            entries.accept(SIGNAL_CABLE);
            entries.accept(SIGNAL_TEST_BLOCK);
            entries.accept(REDSTONE_OUTPUT);
            entries.accept(LIGHT_SENSOR);
            entries.accept(SOIL_MOISTURE_SENSOR);
            entries.accept(TEMPERATURE_SENSOR);
            entries.accept(FLUID_TANK);
            entries.accept(WATER_PUMP);
            entries.accept(PROGRAMMABLE_CONTROLLER);
            entries.accept(SCADA_TERMINAL);
        });
    }

    private static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of()
            .mapColor(MapColor.METAL)
            .strength(3.0F, 6.0F)
            .sound(SoundType.METAL)
            .requiresCorrectToolForDrops()
            // A conducting block would relay power received from its neighbours, which would
            // corrupt the signal. Vanilla's redstone block opts out for the same reason.
            .isRedstoneConductor((state, level, pos) -> false);
    }

    private static Block register(String name, Block block) {
        ResourceLocation id = SignalIndustries.id(name);
        Registry.register(BuiltInRegistries.BLOCK, id, block);
        Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties()));
        return block;
    }
}
