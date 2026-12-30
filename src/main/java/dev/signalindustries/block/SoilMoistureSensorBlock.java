package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Measures the moisture of the farmland above it.
 *
 * <p>It is buried, because farmland turns into dirt when a solid block is placed on top of it.
 */
public final class SoilMoistureSensorBlock extends SensorBlock {
    public static final MapCodec<SoilMoistureSensorBlock> CODEC = simpleCodec(SoilMoistureSensorBlock::new);

    public SoilMoistureSensorBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<SoilMoistureSensorBlock> codec() {
        return CODEC;
    }

    @Override
    protected AnalogSignal measure(ServerLevel level, BlockPos pos) {
        BlockState soil = level.getBlockState(pos.above());
        return soil.hasProperty(FarmBlock.MOISTURE)
            ? AnalogSignal.ofMeasurement(soil.getValue(FarmBlock.MOISTURE), 0, FarmBlock.MAX_MOISTURE) : AnalogSignal.ZERO;
    }

    @Override
    protected Component use(BlockState state, ServerLevel level, BlockPos pos, Player player) {
        Component message = super.use(state, level, pos, player);
        return level.getBlockState(pos.above()).hasProperty(FarmBlock.MOISTURE) ? message
            : describe(state, AnalogSignal.ZERO, Component.translatable("message.signal_industries.no_farmland"));
    }

    @Override
    public Component meaning(AnalogSignal signal) {
        return Component.translatable("message.signal_industries.moisture",
            Math.round(signal.toMeasurement(0, FarmBlock.MAX_MOISTURE)), FarmBlock.MAX_MOISTURE);
    }
}
