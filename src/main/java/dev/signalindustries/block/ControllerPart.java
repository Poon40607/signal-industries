package dev.signalindustries.block;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.plc.ProgramDevice;
import dev.signalindustries.core.plc.ProgramRun;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.ObservedPart;
import dev.signalindustries.signal.SideCables;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Connects one controller with its neighbours and runs its program. The neighbours connect to the cables, so
 * a new program with other channels does not change any connection between blocks.
 */
final class ControllerPart extends SideCables implements ObservedPart {
    private final SignalEngine engine;
    private final ServerLevel level;
    private final BlockPos pos;
    /** Null until it has started for the first time. */
    @Nullable
    private ControllerBlockEntity controller;
    @Nullable
    private ProgramDevice device;

    ControllerPart(SignalEngine engine, ServerLevel level, BlockPos pos) {
        super(engine, pos, ModBlocks.PROGRAMMABLE_CONTROLLER);
        this.engine = engine;
        this.level = level;
        this.pos = pos;
    }

    /** Stops the current program. Starts the one of this controller, if there is one, with fresh variables. */
    void start(ControllerBlockEntity controller) {
        this.controller = controller;
        if (device != null) {
            device.remove();
        }
        device = controller.program() == null ? null
            : new ProgramDevice(engine, LevelSignals.region(pos), cables(), controller.program(), this::updateLamp);
        updateLamp();
    }

    /** The program with its current values, or null if none is running. */
    @Nullable
    ProgramRun run() {
        return device == null ? null : device.run();
    }

    /** The engine must not change blocks, so a block tick does it. */
    private void updateLamp() {
        level.scheduleTick(pos, ModBlocks.PROGRAMMABLE_CONTROLLER, 1);
    }

    @Override
    public BlockState type() {
        return ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState();
    }

    @Override
    public boolean isReady() {
        return true;
    }

    /** Its signals belong to the program, so there is not a single one to show. */
    @Override
    @Nullable
    public AnalogSignal signal() {
        return null;
    }

    @Override
    public Status status() {
        if (controller == null) {
            return Status.NO_PROGRAM;
        }
        return switch (controller.status()) {
            case EMPTY -> Status.NO_PROGRAM;
            case RUNNING -> Status.RUNNING;
            case STOPPED -> Status.STOPPED;
        };
    }

    @Override
    public void loadedFromChunk(LevelChunk chunk) {
        if (chunk.getBlockEntity(pos) instanceof ControllerBlockEntity loaded) {
            start(loaded);
        }
    }

    @Override
    public void remove() {
        if (device != null) {
            device.remove();
        }
        super.remove();
    }
}
