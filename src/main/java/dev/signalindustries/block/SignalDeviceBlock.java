package dev.signalindustries.block;

import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.signal.DevicePart;
import dev.signalindustries.signal.LevelSignals;
import dev.signalindustries.signal.SignalBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A device that uses one channel. Each dye color stands for a channel, and using a dye on the block
 * selects it.
 */
public abstract class SignalDeviceBlock extends Block implements SignalBlock {
    public static final EnumProperty<DyeColor> CHANNEL = EnumProperty.create("channel", DyeColor.class);

    protected SignalDeviceBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(CHANNEL, DyeColor.WHITE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CHANNEL);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(stack.getItem() instanceof DyeItem dye) || !mayConfigure(player)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(CHANNEL, dye.getDyeColor()), Block.UPDATE_ALL);
            player.displayClientMessage(
                Component.translatable("message.signal_industries.channel", channelName(dye.getDyeColor())), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!mayConfigure(player)) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel serverLevel) {
            Component message = use(state, serverLevel, pos, player);
            if (LevelSignals.of(serverLevel).part(pos) instanceof DevicePart device && device.isManual()) {
                message = Component.translatable("message.signal_industries.manual", device.signal().value(), message);
            } else if (LevelSignals.of(serverLevel).part(pos) instanceof DevicePart device && device.hasLostSignal()) {
                message = Component.translatable("message.signal_industries.no_signal", message);
            }
            player.displayClientMessage(message, true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Handles a click and returns the message to show to the player. */
    protected abstract Component use(BlockState state, ServerLevel level, BlockPos pos, Player player);

    /** Whether this is a machine that receives a signal, so that it can lose it. Works on clients too. */
    public boolean isReceiver() {
        return false;
    }

    /** What a signal of this device stands for, such as a temperature. Works on clients too. */
    public Component meaning(AnalogSignal signal) {
        return Component.translatable("message.signal_industries.redstone", signal.toRedstone());
    }

    protected static Component describe(BlockState state, AnalogSignal signal) {
        return Component.translatable("message.signal_industries.signal",
            signal.value(), AnalogSignal.MAX_VALUE, signal.toRedstone(), channelName(state.getValue(CHANNEL)));
    }

    /** Shows what the signal stands for, such as a temperature. */
    protected static Component describe(BlockState state, AnalogSignal signal, Component meaning) {
        return Component.translatable("message.signal_industries.reading",
            meaning, signal.value(), channelName(state.getValue(CHANNEL)));
    }

    /** Adventure-mode players may not reconfigure machines, as with vanilla repeaters. */
    protected static boolean mayConfigure(Player player) {
        return player.getAbilities().mayBuild;
    }

    private static Component channelName(DyeColor channel) {
        return Component.translatable("color.minecraft." + channel.getName());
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
