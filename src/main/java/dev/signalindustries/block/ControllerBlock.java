package dev.signalindustries.block;

import com.mojang.serialization.MapCodec;
import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.registry.ModComponents;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalBlock;
import dev.signalindustries.signal.SignalPart;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Runs a program that a player writes. The program decides which channels are inputs and outputs, so
 * unlike the other devices this block has no channel of its own.
 */
public final class ControllerBlock extends Block implements SignalBlock, EntityBlock {
    public static final MapCodec<ControllerBlock> CODEC = simpleCodec(ControllerBlock::new);

    /** Shown by the lamp. */
    public enum Status implements StringRepresentable {
        /** There is no program. */
        EMPTY,
        RUNNING,
        /** The program has a mistake, or a fault has stopped it. */
        STOPPED,
        /** The program is paused, because it has lost an input. */
        WAITING;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Status> STATUS = EnumProperty.create("status", Status.class);

    public ControllerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(STATUS, Status.EMPTY));
    }

    @Override
    protected MapCodec<ControllerBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STATUS);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ControllerBlockEntity(pos, state);
    }

    @Override
    public SignalPart createPart(SignalEngine engine, ServerLevel level, BlockPos pos, BlockState state) {
        return new ControllerPart(engine, level, pos);
    }

    /** Adventure-mode players may not open it, because they may not reconfigure machines. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!player.getAbilities().mayBuild) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ControllerBlockEntity controller) {
            player.openMenu(controller);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Updates the lamp. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof ControllerBlockEntity controller) {
            level.setBlock(pos, state.setValue(STATUS, controller.status()), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (stack.has(ModComponents.PROGRAM)) {
            tooltip.add(Component.translatable("tooltip.signal_industries.program").withStyle(ChatFormatting.GRAY));
        }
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
