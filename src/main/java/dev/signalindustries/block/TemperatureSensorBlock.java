package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.sensor.Temperature;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.registry.ModTags;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Measures the temperature of the biome and of hot and cold blocks that touch it. The scale is in
 * {@link Temperature}, and block tags decide which blocks are hot or cold.
 */
public final class TemperatureSensorBlock extends SensorBlock {
    public static final MapCodec<TemperatureSensorBlock> CODEC = simpleCodec(TemperatureSensorBlock::new);

    public TemperatureSensorBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<TemperatureSensorBlock> codec() {
        return CODEC;
    }

    @Override
    protected AnalogSignal measure(ServerLevel level, BlockPos pos) {
        int hot = 0;
        int cold = 0;
        for (Direction side : Direction.values()) {
            BlockState neighbour = level.getBlockState(pos.relative(side));
            if (neighbour.is(ModTags.HEAT_SOURCES) && isActive(neighbour)) {
                hot++;
            } else if (neighbour.is(ModTags.COLD_SOURCES)) {
                cold++;
            }
        }
        return Temperature.toSignal(Temperature.celsius(level.getBiome(pos).value().getBaseTemperature(), hot, cold));
    }

    @Override
    public Component meaning(AnalogSignal signal) {
        return Component.translatable("message.signal_industries.temperature",
            String.format(Locale.ROOT, "%.1f", Temperature.fromSignal(signal)));
    }

    /** Furnaces and campfires are hot only while they burn. */
    private static boolean isActive(BlockState state) {
        return !state.hasProperty(BlockStateProperties.LIT) || state.getValue(BlockStateProperties.LIT);
    }
}
