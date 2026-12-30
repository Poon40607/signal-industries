package dev.signalindustries.signal;

import dev.signalindustries.core.network.SignalEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block that takes part in signal networks. It connects to every signal block next to it.
 *
 * <p>Implementations must call {@link LevelSignals#blockPlaced} from {@code onPlace} and
 * {@link LevelSignals#blockRemoved} from {@code onRemove}.
 */
public interface SignalBlock {
    /** Whether a neighbour on this side can connect. {@link SignalPart#node} has to agree with it. */
    default boolean hasPort(BlockState state, Direction side) {
        return true;
    }

    /** Adds one placed block to the engine. Must not access the level's blocks; the chunk may still be loading. */
    SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state);
}
