package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalBlock;
import dev.signalindustries.signal.SignalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * Carries all 16 channels and joins every signal block that has a port next to it.
 *
 * <p>The six connection properties only control the shape. Which blocks are connected is decided
 * by {@link LevelSignals}.
 */
public final class SignalCableBlock extends PipeBlock implements SignalBlock {
    public static final MapCodec<SignalCableBlock> CODEC = simpleCodec(SignalCableBlock::new);
    /** Half the thickness: 2 of 16 pixels. */
    private static final float RADIUS = 0.125F;

    public SignalCableBlock(Properties properties) {
        super(RADIUS, properties);
        BlockState state = stateDefinition.any();
        for (Direction side : Direction.values()) {
            state = state.setValue(PROPERTY_BY_DIRECTION.get(side), false);
        }
        registerDefaultState(state);
    }

    @Override
    protected MapCodec<SignalCableBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState();
        for (Direction side : Direction.values()) {
            BlockState neighbour = context.getLevel().getBlockState(context.getClickedPos().relative(side));
            state = state.setValue(PROPERTY_BY_DIRECTION.get(side), LevelSignals.hasPort(neighbour, side.getOpposite()));
        }
        return state;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState neighbour,
                                     LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        return state.setValue(PROPERTY_BY_DIRECTION.get(side), LevelSignals.hasPort(neighbour, side.getOpposite()));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        BlockState rotated = state;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            rotated = rotated.setValue(PROPERTY_BY_DIRECTION.get(rotation.rotate(side)),
                state.getValue(PROPERTY_BY_DIRECTION.get(side)));
        }
        return rotated;
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        BlockState mirrored = state;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            mirrored = mirrored.setValue(PROPERTY_BY_DIRECTION.get(mirror.mirror(side)),
                state.getValue(PROPERTY_BY_DIRECTION.get(side)));
        }
        return mirrored;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        LevelSignals.blockPlaced(level, pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!newState.is(this)) {
            LevelSignals.blockRemoved(level, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        SignalNode node = engine.addCable(LevelSignals.region(pos));
        return new SignalPart() {
            @Override
            public SignalNode node(Direction side) {
                return node;
            }

            @Override
            public boolean update(BlockState newState) {
                return newState.is(SignalCableBlock.this);
            }

            @Override
            public void remove() {
                engine.removeCable(node);
            }
        };
    }
}
