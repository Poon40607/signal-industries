package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
    protected Measurement measure(ServerLevel level, BlockPos pos) {
        BlockState soil = level.getBlockState(pos.above());
        if (!soil.hasProperty(FarmBlock.MOISTURE)) {
            return new Measurement(AnalogSignal.ZERO, Component.translatable("message.signal_industries.no_farmland"));
        }
        int moisture = soil.getValue(FarmBlock.MOISTURE);
        return new Measurement(AnalogSignal.ofMeasurement(moisture, 0, FarmBlock.MAX_MOISTURE),
            Component.translatable("message.signal_industries.moisture", moisture, FarmBlock.MAX_MOISTURE));
    }
}
