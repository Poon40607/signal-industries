package dev.signalindustries.gametest;

import dev.signalindustries.core.network.DeviceLogic;
import dev.signalindustries.core.network.PortSpec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.DevicePart;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalBlock;
import dev.signalindustries.signal.SignalPart;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/** Stands for a mistake in this mod. It sends the full signal on white, until a manual signal makes it fail. */
public final class FaultyBlock extends Block implements SignalBlock {
    static final FaultyBlock INSTANCE = new FaultyBlock();

    private FaultyBlock() {
        super(BlockBehaviour.Properties.of());
    }

    /** Minecraft allows new blocks only while it starts. */
    public static final class Registration implements ModInitializer {
        @Override
        public void onInitialize() {
            Registry.register(BuiltInRegistries.BLOCK,
                ResourceLocation.fromNamespaceAndPath("signal_industries_gametest", "faulty_block"), INSTANCE);
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        LevelSignals.blockPlaced(level, pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        LevelSignals.blockRemoved(level, pos);
    }

    @Override
    public SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        return new DevicePart(engine, pos, PortSpec.output(DyeColor.WHITE.getId())) {
            @Override
            protected void evaluate(DeviceLogic.Ports ports) {
                if (isManual()) {
                    throw new IllegalStateException("This failure is part of a test");
                }
                writeAll(ports, AnalogSignal.FULL);
            }

            @Override
            public AnalogSignal automaticSignal() {
                return AnalogSignal.FULL;
            }

            @Override
            protected Status workingStatus() {
                return Status.NORMAL;
            }

            @Override
            public BlockState type() {
                return state;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public boolean update(BlockState newState) {
                return newState.is(INSTANCE);
            }
        };
    }
}
