package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.signal.AnalogSignal;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Measures the light on its top side, from 0 to 15. */
public final class LightSensorBlock extends SensorBlock {
    public static final MapCodec<LightSensorBlock> CODEC = simpleCodec(LightSensorBlock::new);

    public LightSensorBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<LightSensorBlock> codec() {
        return CODEC;
    }

    @Override
    protected Measurement measure(ServerLevel level, BlockPos pos) {
        // The level that decides whether monsters spawn. It includes the time of day and the weather.
        int light = level.getMaxLocalRawBrightness(pos.above());
        return new Measurement(AnalogSignal.fromRedstone(light),
            Component.translatable("message.signal_industries.light", light));
    }
}
