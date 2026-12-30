package dev.signalindustries.block;

import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramError;
import dev.signalindustries.core.plc.ProgramException;
import dev.signalindustries.core.plc.ProgramRun;
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.registry.ModBlockEntities;
import dev.signalindustries.registry.ModComponents;
import dev.signalindustries.signal.LevelSignals;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the text of a controller's program. {@link ControllerPart} runs it. Clients do not know the
 * text until they open the screen.
 */
public final class ControllerBlockEntity extends BlockEntity implements ExtendedScreenHandlerFactory<ControllerMenu.Opening> {
    /** Saved with the program, so that a later version of the mod can convert older ones. */
    private static final int DATA_VERSION = 1;
    private static final String PROGRAM_TAG = "program";
    /** Fits into the 16 bits that Minecraft sends for a number in a menu. */
    private static final int REVISIONS = 1 << 15;

    private String source = "";
    /** Null if the text is empty or has a mistake. */
    @Nullable
    private Program program;
    @Nullable
    private ProgramError mistake;
    /** Changes with the program, so that two players do not overwrite each other's changes unseen. */
    private int revision;

    public ControllerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.PROGRAMMABLE_CONTROLLER, pos, state);
    }

    public String source() {
        return source;
    }

    public int revision() {
        return revision;
    }

    public static int nextRevision(int revision) {
        return (revision + 1) % REVISIONS;
    }

    @Nullable
    Program program() {
        return program;
    }

    /** The program with its current values, or null if none is running. */
    @Nullable
    public ProgramRun run() {
        ControllerPart part = part();
        return part == null ? null : part.run();
    }

    /** Why the program does not run: a mistake in the text or a fault. Null if there is no problem. */
    @Nullable
    public ProgramError problem() {
        ProgramRun run = run();
        return mistake != null || run == null ? mistake : run.fault().orElse(null);
    }

    public ControllerBlock.Status status() {
        if (problem() != null) {
            return ControllerBlock.Status.STOPPED;
        }
        return program == null ? ControllerBlock.Status.EMPTY : ControllerBlock.Status.RUNNING;
    }

    /** Saves this text and starts it with fresh variables. A text with a mistake is kept but does not run. */
    public void setSource(String source) {
        load(source);
        setChanged();
    }

    private void load(String text) {
        source = text.length() > Program.MAX_LENGTH ? text.substring(0, Program.MAX_LENGTH) : text;
        program = null;
        mistake = null;
        if (!source.isBlank()) {
            try {
                program = Program.compile(source);
            } catch (ProgramException e) {
                mistake = e.error();
            }
        }
        revision = nextRevision(revision);
        // There is no part yet while the chunk is loading. The part asks for the program then.
        ControllerPart part = part();
        if (part != null) {
            part.start(program);
        }
    }

    @Nullable
    private ControllerPart part() {
        return level instanceof ServerLevel serverLevel
            && LevelSignals.of(serverLevel).part(worldPosition) instanceof ControllerPart part ? part : null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("version", DATA_VERSION);
        tag.putString(PROGRAM_TAG, source);
    }

    /** Commands and damaged files can contain anything. {@link #load} accepts every text. */
    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        load(tag.getString(PROGRAM_TAG));
    }

    /** The item of a broken controller keeps the program, and placing it brings the program back. */
    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (!source.isEmpty()) {
            components.set(ModComponents.PROGRAM, source);
        }
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput components) {
        super.applyImplicitComponents(components);
        load(components.getOrDefault(ModComponents.PROGRAM, ""));
    }

    @Override
    @SuppressWarnings("deprecation") // Vanilla block entities override it as well; there is no replacement.
    public void removeComponentsFromTag(CompoundTag tag) {
        tag.remove(PROGRAM_TAG);
    }

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new ControllerMenu(containerId, this);
    }

    @Override
    public ControllerMenu.Opening getScreenOpeningData(ServerPlayer player) {
        return new ControllerMenu.Opening(source, revision);
    }
}
