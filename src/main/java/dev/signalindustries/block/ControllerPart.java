package dev.signalindustries.block;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramDevice;
import dev.signalindustries.core.plc.ProgramRun;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalPart;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Connects one controller with its neighbours and runs its program.
 *
 * <p>Each side has a cable node of its own. The neighbours connect to these, so a new program with other
 * channels does not change any connection between blocks.
 */
final class ControllerPart implements SignalPart {
    private final SignalEngine engine;
    private final ServerLevel level;
    private final BlockPos pos;
    private final List<SignalNode> sides = new ArrayList<>();
    @Nullable
    private ProgramDevice device;

    ControllerPart(SignalEngine engine, ServerLevel level, BlockPos pos) {
        this.engine = engine;
        this.level = level;
        this.pos = pos;
        for (int i = 0; i < Direction.values().length; i++) {
            sides.add(engine.addCable(LevelSignals.region(pos)));
        }
    }

    /** Stops the current program. Starts the new one, if there is one, with fresh variables. */
    void start(@Nullable Program program) {
        if (device != null) {
            device.remove();
        }
        device = program == null ? null
            : new ProgramDevice(engine, LevelSignals.region(pos), sides, program, this::updateLamp);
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
    public SignalNode node(Direction side) {
        return sides.get(side.ordinal());
    }

    @Override
    public boolean update(BlockState state) {
        return state.is(ModBlocks.PROGRAMMABLE_CONTROLLER);
    }

    @Override
    public void loadedFromChunk(LevelChunk chunk) {
        if (chunk.getBlockEntity(pos) instanceof ControllerBlockEntity controller) {
            start(controller.program());
        }
    }

    @Override
    public void remove() {
        if (device != null) {
            device.remove();
        }
        sides.forEach(engine::removeCable);
    }
}
