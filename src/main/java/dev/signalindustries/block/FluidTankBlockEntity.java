package dev.signalindustries.block;

import dev.signalindustries.registry.ModBlockEntities;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.base.SingleFluidStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

/** Holds the exact amount of water. Clients only know the display level in the block state. */
public final class FluidTankBlockEntity extends BlockEntity {
    /** In droplets, the unit of Fabric's transfer API. One bucket is 81000. */
    public static final long CAPACITY = 16 * FluidConstants.BUCKET;

    /** Saved with the content, so that a later version of the mod can convert older tanks. */
    private static final int DATA_VERSION = 1;

    private final SingleFluidStorage storage = new SingleFluidStorage() {
        @Override
        protected long getCapacity(FluidVariant variant) {
            return CAPACITY;
        }

        @Override
        protected boolean canInsert(FluidVariant variant) {
            return variant.isOf(Fluids.WATER);
        }

        @Override
        protected void onFinalCommit() {
            setChanged();
            if (level instanceof ServerLevel serverLevel && getBlockState().getBlock() instanceof FluidTankBlock block) {
                block.contentChanged(serverLevel, worldPosition);
            }
        }
    };

    public FluidTankBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.FLUID_TANK, pos, state);
    }

    public SingleFluidStorage storage() {
        return storage;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("version", DATA_VERSION);
        storage.writeNbt(tag, registries);
    }

    /** Commands and damaged files can contain anything, so impossible contents are corrected. */
    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        storage.readNbt(tag, registries);
        storage.amount = storage.variant.isOf(Fluids.WATER) ? Math.clamp(storage.amount, 0, CAPACITY) : 0;
        if (storage.amount == 0) {
            storage.variant = FluidVariant.blank();
        }
        // There is a level only if a command or a structure changes a tank that is already placed.
        if (level instanceof ServerLevel serverLevel) {
            serverLevel.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
        }
    }
}
