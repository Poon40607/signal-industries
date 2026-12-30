package dev.signalindustries.signal;

import dev.signalindustries.core.network.SignalNode;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/** What the signal engine knows about one placed block. Exists only while its chunk is loaded. */
public interface SignalPart {
    /** The node that a neighbour on this side connects to, or null if there is no port on this side. */
    @Nullable
    SignalNode node(Direction side);

    /**
     * Adopts a new state of the block at this position.
     *
     * @return false if this part cannot represent the new state and has to be created again
     */
    boolean update(BlockState state);

    /**
     * Called after creation if the block came from a loaded chunk instead of being placed.
     *
     * @param chunk with its block entities. Use it instead of the level, which would wait for this chunk.
     */
    default void loadedFromChunk(LevelChunk chunk) {
    }

    /**
     * Whether anything that is saved with the chunk has changed since the last call. The caller then has to mark
     * the chunk, because Minecraft does not notice changes in the engine.
     */
    default boolean takeChanges() {
        return false;
    }

    /** Removes this part from the engine. */
    void remove();
}
