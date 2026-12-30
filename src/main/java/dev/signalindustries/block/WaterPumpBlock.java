package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalPart;
import net.fabricmc.fabric.api.lookup.v1.block.BlockApiCache;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.Fluids;

/**
 * Moves water from the tank behind it to the tank in front of it, faster with a stronger signal.
 *
 * <p>The two sides that touch the tanks have no signal port. Otherwise the level signal of an
 * adjacent tank would control the pump by accident.
 */
public final class WaterPumpBlock extends SignalDeviceBlock {
    public static final MapCodec<WaterPumpBlock> CODEC = simpleCodec(WaterPumpBlock::new);

    /** The direction in which the water flows. */
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    /** Whether a signal is present, even if there is no water to move. */
    public static final BooleanProperty RUNNING = BooleanProperty.create("running");

    /** One bucket per second at full signal. */
    public static final long MAX_DROPLETS_PER_TICK = FluidConstants.BUCKET / 20;

    public WaterPumpBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(RUNNING, false));
    }

    @Override
    protected MapCodec<WaterPumpBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING, RUNNING);
    }

    /** The water flows in the direction in which the player looks. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getNearestLookingDirection());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    public boolean hasPort(BlockState state, Direction side) {
        return side.getAxis() != state.getValue(FACING).getAxis();
    }

    @Override
    public boolean isReceiver() {
        return true;
    }

    @Override
    protected Component use(BlockState state, ServerLevel level, BlockPos pos, Player player) {
        if (!(LevelSignals.of(level).part(pos) instanceof Pump pump)) {
            return describe(state, AnalogSignal.ZERO);
        }
        return describe(state, pump.signal(), flow(pump.flow));
    }

    private static Component flow(long dropletsPerTick) {
        return Component.translatable("message.signal_industries.pump", dropletsPerTick * 20 * 1000 / FluidConstants.BUCKET);
    }

    /** The flow that the pump reaches with enough water. */
    @Override
    public Component meaning(AnalogSignal signal) {
        return flow(signal.scaleTo(MAX_DROPLETS_PER_TICK));
    }

    /** Repeats every tick while the pump has a signal. A stopped pump costs nothing. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!(LevelSignals.of(level).part(pos) instanceof Pump pump) || !pump.isReady()) {
            return;
        }
        long rate = pump.signal().scaleTo(MAX_DROPLETS_PER_TICK);
        boolean running = rate > 0;
        if (running != state.getValue(RUNNING)) {
            level.setBlock(pos, state.setValue(RUNNING, running), Block.UPDATE_ALL);
        }
        pump.flow = running ? pump.move(rate) : 0;
        pump.status = !running ? Status.OFF : pump.flow == 0 ? Status.BLOCKED : Status.ON;
        if (running) {
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    public SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        return new Pump(engine, level, pos, state);
    }

    private static final class Pump extends ReceiverPart {
        private final Direction facing;
        private final BlockApiCache<Storage<FluidVariant>, Direction> source;
        private final BlockApiCache<Storage<FluidVariant>, Direction> target;
        /** Droplets moved in the last tick. */
        private long flow;
        private Status status = Status.OFF;

        Pump(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
            super(engine, level, pos, state);
            facing = state.getValue(FACING);
            source = BlockApiCache.create(FluidStorage.SIDED, level, pos.relative(facing.getOpposite()));
            target = BlockApiCache.create(FluidStorage.SIDED, level, pos.relative(facing));
        }

        private long move(long droplets) {
            return StorageUtil.move(source.find(facing), target.find(facing.getOpposite()),
                fluid -> fluid.isOf(Fluids.WATER), droplets, null);
        }

        @Override
        protected Status machineStatus() {
            return status;
        }

        @Override
        public SignalNode node(Direction side) {
            return side.getAxis() == facing.getAxis() ? null : super.node(side);
        }

        @Override
        public boolean update(BlockState state) {
            return super.update(state) && state.getValue(FACING) == facing;
        }
    }
}
