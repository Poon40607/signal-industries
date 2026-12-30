package dev.signalindustries.menu;

import dev.signalindustries.block.ControllerBlock;
import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.core.plc.Channels;
import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramError;
import dev.signalindustries.core.plc.ProgramException;
import dev.signalindustries.core.plc.ProgramRun;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModMenus;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Connects the screen of a controller with the block on the server.
 *
 * <p>The text is sent once, when the screen opens. Everything that changes while it is open is a
 * number, which vanilla sends to this player only and only when it changes.
 */
public final class ControllerMenu extends AbstractContainerMenu {
    /** What the client learns when the screen opens. */
    public record Opening(String source, int revision) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Opening> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(Program.MAX_LENGTH), Opening::source,
            ByteBufCodecs.VAR_INT, Opening::revision,
            Opening::new);
    }

    /** The server's answer to a new program. */
    public enum Reply {
        NONE,
        ACCEPTED,
        /** The text has a mistake. This mod's screen does not send such a text. */
        INVALID,
        /** Someone else has changed the program since this player opened the screen. */
        OUTDATED,
        TOO_FAST
    }

    private static final int STATUS = 0;
    private static final int REVISION = 1;
    private static final int REPLY = 2;
    private static final int FAULT = 3;
    private static final int FAULT_LINE = 4;
    private static final int FAULT_COLUMN = 5;
    /** One bit for each channel that has no signal. */
    private static final int SILENT_CHANNELS = 6;
    /** One value for each channel. */
    private static final int SIGNALS = 7;
    private static final int DATA_COUNT = SIGNALS + Channels.NAMES.size();

    /** Null on the client. */
    @Nullable
    private final ControllerBlockEntity controller;
    private final ContainerLevelAccess access;
    private final ContainerData data;
    private final Opening opening;
    /** Counts the replies as well, so that the client notices the same reply twice. */
    private int replies;
    private Reply lastReply = Reply.NONE;

    /** On the server. */
    public ControllerMenu(int containerId, ControllerBlockEntity controller) {
        super(ModMenus.CONTROLLER, containerId);
        this.controller = controller;
        this.access = ContainerLevelAccess.create(controller.getLevel(), controller.getBlockPos());
        this.opening = new Opening(controller.source(), controller.revision());
        this.data = new ServerData(controller);
        addDataSlots(data);
    }

    /** On the client. */
    public ControllerMenu(int containerId, Inventory inventory, Opening opening) {
        super(ModMenus.CONTROLLER, containerId);
        this.controller = null;
        this.access = ContainerLevelAccess.NULL;
        this.opening = opening;
        this.data = new SimpleContainerData(DATA_COUNT);
        data.set(REVISION, opening.revision);
        addDataSlots(data);
    }

    public Opening opening() {
        return opening;
    }

    public ControllerBlock.Status status() {
        return ControllerBlock.Status.values()[data.get(STATUS)];
    }

    public int revision() {
        return data.get(REVISION);
    }

    public Reply reply() {
        return Reply.values()[data.get(REPLY) % Reply.values().length];
    }

    /** Changes with every reply. */
    public int replyNumber() {
        return data.get(REPLY);
    }

    /** What stopped the program while it was running. Mistakes in the text are not included. */
    public Optional<ProgramError> fault() {
        int kind = data.get(FAULT);
        return kind == 0 ? Optional.empty() : Optional.of(new ProgramError(
            ProgramError.Kind.values()[kind - 1], data.get(FAULT_LINE), data.get(FAULT_COLUMN), List.of()));
    }

    /** The current signal of the input or output on this channel. */
    public int signal(int channel) {
        // Minecraft sends the lower 16 bits as a signed number.
        return data.get(SIGNALS + channel) & 0xFFFF;
    }

    /** False if the input on this channel is lost, or if the controller does not send its outputs. */
    public boolean hasSignal(int channel) {
        return (data.get(SILENT_CHANNELS) >> channel & 1) == 0;
    }

    /**
     * Handles a new program from the player who has this menu open. The caller has checked the player.
     */
    public void apply(int revision, String source) {
        if (controller == null) {
            throw new IllegalStateException("Only the server changes programs");
        }
        if (revision != controller.revision()) {
            reply(Reply.OUTDATED);
            return;
        }
        try {
            if (!source.isBlank()) {
                Program.compile(source);
            }
        } catch (ProgramException e) {
            reply(Reply.INVALID);
            return;
        }
        controller.setSource(source);
        reply(Reply.ACCEPTED);
    }

    public void reply(Reply reply) {
        lastReply = reply;
        replies = (replies + 1) % 1000;
    }

    /** Minecraft closes the screen when this is false, for example because the player walked away. */
    @Override
    public boolean stillValid(Player player) {
        if (controller == null) {
            return true;
        }
        // The block may have been replaced by another controller.
        return !controller.isRemoved() && player.getAbilities().mayBuild
            && stillValid(access, player, ModBlocks.PROGRAMMABLE_CONTROLLER);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    private final class ServerData implements ContainerData {
        private final ControllerBlockEntity controller;

        ServerData(ControllerBlockEntity controller) {
            this.controller = controller;
        }

        @Override
        public int get(int index) {
            Optional<ProgramError> fault = Optional.ofNullable(controller.run()).flatMap(ProgramRun::fault);
            return switch (index) {
                case STATUS -> controller.status().ordinal();
                case REVISION -> controller.revision();
                case REPLY -> replies * Reply.values().length + lastReply.ordinal();
                case FAULT -> fault.map(error -> error.kind().ordinal() + 1).orElse(0);
                case FAULT_LINE -> fault.map(ProgramError::line).orElse(0);
                case FAULT_COLUMN -> fault.map(ProgramError::column).orElse(0);
                case SILENT_CHANNELS -> silentChannels();
                default -> signalOn(index - SIGNALS);
            };
        }

        private int silentChannels() {
            ProgramRun run = controller.run();
            int channels = 0;
            if (run != null) {
                List<Program.Connection> inputs = run.program().inputs();
                for (int i = 0; i < inputs.size(); i++) {
                    channels |= run.isLost(i) ? 1 << inputs.get(i).channel() : 0;
                }
                for (Program.Connection output : run.program().outputs()) {
                    channels |= run.isSending() ? 0 : 1 << output.channel();
                }
            }
            return channels;
        }

        private int signalOn(int channel) {
            ProgramRun run = controller.run();
            if (run != null) {
                List<Program.Connection> inputs = run.program().inputs();
                for (int i = 0; i < inputs.size(); i++) {
                    if (inputs.get(i).channel() == channel) {
                        return run.input(i).value();
                    }
                }
                List<Program.Connection> outputs = run.program().outputs();
                for (int i = 0; i < outputs.size(); i++) {
                    if (outputs.get(i).channel() == channel) {
                        return run.output(i).value();
                    }
                }
            }
            return 0;
        }

        @Override
        public void set(int index, int value) {
            // Clients cannot change these numbers.
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    }
}
