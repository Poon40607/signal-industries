package dev.signalindustries.signal;

import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * A signal part that terminals show in their lists. Everything but cables and terminals.
 *
 * <p>Must not ask the level for its block or block entity. Parts also exist in chunks that Minecraft only
 * keeps in memory, and such a question would load the chunk.
 */
public interface ObservedPart extends SignalPart {
    /** The block and its channel, if it has one. Does not show what the block changes by itself, such as a lamp. */
    BlockState type();

    /** False for a short time after loading, while {@link #signal} and {@link #status} can still be wrong. */
    boolean isReady();

    /** Null if there is none, or if this kind of device has no signal of its own. */
    @Nullable
    AnalogSignal signal();

    Status status();
}
