package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SideCables;
import dev.signalindustries.signal.SignalBlock;
import dev.signalindustries.signal.SignalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Shows and controls all devices that are connected with it. {@link TerminalBlockEntity} does the work, in
 * block ticks, whether someone has the screen open or not.
 */
public final class TerminalBlock extends HorizontalDirectionalBlock implements SignalBlock, EntityBlock {
    public static final MapCodec<TerminalBlock> CODEC = simpleCodec(TerminalBlock::new);

    /** Whether a device has an active alarm. */
    public static final BooleanProperty ALARM = BooleanProperty.create("alarm");

    public TerminalBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ALARM, false));
    }

    @Override
    protected MapCodec<TerminalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ALARM);
    }

    /** The screen faces the player. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TerminalBlockEntity(pos, state);
    }

    @Override
    public SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        level.scheduleTick(pos, this, 1);
        return new SideCables(engine, pos, this);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof TerminalBlockEntity terminal) {
            terminal.sample(level);
            boolean alarm = terminal.activeAlarms() > 0;
            if (alarm != state.getValue(ALARM)) {
                level.setBlock(pos, state.setValue(ALARM, alarm), Block.UPDATE_CLIENTS);
            }
            level.scheduleTick(pos, this, ticksUntilNextSample(level, pos));
        }
    }

    /**
     * Always {@link TerminalBlockEntity#SAMPLE_TICKS}, except for the first time. Each terminal can have 1,000 devices, and
     * those that were loaded together would otherwise read them all in the same tick for as long as they exist.
     */
    private static int ticksUntilNextSample(ServerLevel level, BlockPos pos) {
        int turn = pos.getX() + pos.getY() + pos.getZ();
        return TerminalBlockEntity.SAMPLE_TICKS - (int) Math.floorMod(level.getGameTime() + turn, (long) TerminalBlockEntity.SAMPLE_TICKS);
    }

    /** Adventure-mode players may not open it, because they may not control machines. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!player.getAbilities().mayBuild) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof TerminalBlockEntity terminal) {
            player.openMenu(terminal);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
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
}
