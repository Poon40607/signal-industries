package dev.signalindustries.block;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.plc.ProgramDevice;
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
    private boolean failed;

    ControllerPart(SignalEngine engine, ServerLevel level, BlockPos pos) {
        super(engine, pos, ModBlocks.PROGRAMMABLE_CONTROLLER);
        this.engine = engine;
        this.level = level;
        this.pos = pos;
    }

    /** Stops the current program and runs the one of this controller, if there is one. */
    void start(ControllerBlockEntity controller) {
        this.controller = controller;
        failed = false;
        if (device != null) {
            device.remove();
        }
        device = controller.run() == null ? null : new ProgramDevice(engine, LevelSignals.region(pos), cables(),
            controller.run(), this::updateLamp, this::fail);
        updateLamp();
    }

    private void fail(RuntimeException error) {
        failed = true;
        SignalIndustries.LOGGER.error("The controller at {} has failed and is switched off", pos, error);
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
        if (failed) {
            return Status.FAILED;
        }
        if (controller == null) {
            return Status.NO_PROGRAM;
        }
        return switch (controller.status()) {
            case EMPTY -> Status.NO_PROGRAM;
            case RUNNING -> Status.RUNNING;
            case STOPPED -> Status.STOPPED;
            case WAITING -> Status.WAITING;
        };
    }

    @Override
    public void loadedFromChunk(LevelChunk chunk) {
        if (chunk.getBlockEntity(pos) instanceof ControllerBlockEntity loaded) {
            start(loaded);
        }
    }

    @Override
    public boolean takeChanges() {
        return controller != null && controller.takeChanges();
    }

    @Override
    public void remove() {
        if (device != null) {
            device.remove();
        }
        super.remove();
    }
}
