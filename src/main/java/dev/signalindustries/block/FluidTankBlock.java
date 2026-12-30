package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.signal.AnalogSignal;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorageUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Stores water and is its own level sensor. It measures whenever its content changes, so it does
 * not need the repeated measurements of the other sensors.
 */
public final class FluidTankBlock extends SensorBlock implements EntityBlock {
    public static final MapCodec<FluidTankBlock> CODEC = simpleCodec(FluidTankBlock::new);
    private static final long CAPACITY_IN_MILLIBUCKETS = FluidTankBlockEntity.CAPACITY * 1000 / FluidConstants.BUCKET;

    public FluidTankBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<FluidTankBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FluidTankBlockEntity(pos, state);
    }

    @Override
    protected AnalogSignal measure(ServerLevel level, BlockPos pos) {
        long amount = level.getBlockEntity(pos) instanceof FluidTankBlockEntity tank ? tank.storage().getAmount() : 0;
        return AnalogSignal.ofFraction(amount, FluidTankBlockEntity.CAPACITY);
    }

    @Override
    protected boolean measuresRegularly() {
        return false;
    }

    /** One unit of the signal is a quarter of a millibucket, so whole millibuckets are exact. */
    @Override
    public Component meaning(AnalogSignal signal) {
        return Component.translatable("message.signal_industries.tank",
            Math.round(signal.toMeasurement(0, CAPACITY_IN_MILLIBUCKETS)), CAPACITY_IN_MILLIBUCKETS);
    }

    void contentChanged(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.is(this)) {
            sample(state, level, pos);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        sample(state, level, pos);
    }

    /** Fills or empties buckets and the fluid containers of other mods. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!mayConfigure(player)
                || ContainerItemContext.forPlayerInteraction(player, hand).find(FluidStorage.ITEM) == null) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof FluidTankBlockEntity tank) {
            FluidStorageUtil.interactWithFluidStorage(tank.storage(), player, hand);
        }
        // Even if nothing fits. Otherwise the bucket would be emptied into the world next to the tank.
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
}
