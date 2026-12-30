package dev.signalindustries.registry;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.block.FluidTankBlockEntity;
import dev.signalindustries.block.TerminalBlockEntity;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** Block entity registrations. The ids are stored in saved worlds, so do not rename them. */
public final class ModBlockEntities {
    public static final BlockEntityType<FluidTankBlockEntity> FLUID_TANK = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE, SignalIndustries.id("fluid_tank"),
        BlockEntityType.Builder.of(FluidTankBlockEntity::new, ModBlocks.FLUID_TANK).build());
    public static final BlockEntityType<ControllerBlockEntity> PROGRAMMABLE_CONTROLLER = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE, SignalIndustries.id("programmable_controller"),
        BlockEntityType.Builder.of(ControllerBlockEntity::new, ModBlocks.PROGRAMMABLE_CONTROLLER).build());
    public static final BlockEntityType<TerminalBlockEntity> SCADA_TERMINAL = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE, SignalIndustries.id("scada_terminal"),
        BlockEntityType.Builder.of(TerminalBlockEntity::new, ModBlocks.SCADA_TERMINAL).build());

    private ModBlockEntities() {
    }

    /** Loads this class, which registers the types above, and opens the tank to pumps and other mods. */
    public static void initialize() {
        FluidStorage.SIDED.registerForBlockEntity((tank, side) -> tank.storage(), FLUID_TANK);
    }
}
