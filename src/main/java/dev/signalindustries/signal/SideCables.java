package dev.signalindustries.signal;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** A block with a separate piece of cable on each side, so that it does not join the networks around it. */
public class SideCables implements SignalPart {
    private final SignalEngine engine;
    private final Block block;
    private final List<SignalNode> cables;

    public SideCables(SignalEngine engine, BlockPos pos, Block block) {
        this.engine = engine;
        this.block = block;
        long region = LevelSignals.region(pos);
        this.cables = Stream.of(Direction.values()).map(side -> engine.addCable(region)).toList();
    }

    protected final List<SignalNode> cables() {
        return cables;
    }

    @Override
    public final SignalNode node(Direction side) {
        return cables.get(side.ordinal());
    }

    @Override
    public final boolean update(BlockState state) {
        return state.is(block);
    }

    @Override
    public void remove() {
        cables.forEach(engine::removeCable);
    }
}
