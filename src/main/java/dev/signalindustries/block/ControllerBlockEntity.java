package dev.signalindustries.block;

import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramError;
import dev.signalindustries.core.plc.ProgramException;
import dev.signalindustries.core.plc.ProgramRun;
import dev.signalindustries.core.plc.ProgramState;
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.registry.ModBlockEntities;
import dev.signalindustries.registry.ModComponents;
import dev.signalindustries.signal.LevelSignals;
import java.util.Objects;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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
 * Keeps the program of a controller, and its values while it runs. {@link ControllerPart} runs it. The values
 * are here because Minecraft saves a chunk only after its parts were removed from the engine.
 *
 * <p>Clients do not know anything of this until they open the screen.
 */
public final class ControllerBlockEntity extends BlockEntity implements ExtendedScreenHandlerFactory<ControllerMenu.Opening> {
    /** Saved with the program, so that a later version of the mod can convert older ones. */
    private static final int DATA_VERSION = 2;
    private static final String PROGRAM_TAG = "program";
    /** Version 1 did not have it. The program then starts from the beginning. */
    private static final String STATE_TAG = "state";
    /** Fits into the 16 bits that Minecraft sends for a number in a menu. */
    private static final int REVISIONS = 1 << 15;

    private String source = "";
    /** Null if the text is empty or has a mistake. */
    @Nullable
    private ProgramRun run;
    /**
     * The values of the program when it was loaded or when its chunk was last marked as changed. Not those of the
     * last {@link #saveAdditional}, because Minecraft also calls that without saving the chunk, for example
     * for "/data get block".
     */
    @Nullable
    private ProgramState notedState;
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

    /** The program with its current values. Null if there is no program or if its text has a mistake. */
    @Nullable
    public ProgramRun run() {
        return run;
    }

    /** Why the program does not run: a mistake in the text or a fault. Null if there is no problem. */
    @Nullable
    public ProgramError problem() {
        return mistake != null || run == null ? mistake : run.fault().orElse(null);
    }

    public ControllerBlock.Status status() {
        if (problem() != null) {
            return ControllerBlock.Status.STOPPED;
        }
        if (run == null) {
            return ControllerBlock.Status.EMPTY;
        }
        return run.isPaused() ? ControllerBlock.Status.WAITING : ControllerBlock.Status.RUNNING;
    }

    /** Saves this text and starts it with fresh variables. A text with a mistake is kept but does not run. */
    public void setSource(String source) {
        load(source, null);
        setChanged();
    }

    /** @param state the values with which the program continues, or null to start it from the beginning */
    private void load(String text, @Nullable ProgramState state) {
        source = text.length() > Program.MAX_LENGTH ? text.substring(0, Program.MAX_LENGTH) : text;
        run = null;
        mistake = null;
        if (!source.isBlank()) {
            try {
                Program program = Program.compile(source);
                run = state == null ? program.start() : program.resume(state);
            } catch (ProgramException e) {
                mistake = e.error();
            }
        }
        notedState = run == null ? null : run.state();
        revision = nextRevision(revision);
        // There is no part yet while the chunk is loading. The part asks for the program then.
        ControllerPart part = part();
        if (part != null) {
            part.start(this);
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
        if (run != null) {
            tag.put(STATE_TAG, SavedProgramState.write(run.state()));
        }
    }

    /** Whether the program has changed its values since the last call. The chunk then has to be saved. */
    boolean takeChanges() {
        ProgramState state = run == null ? null : run.state();
        boolean changed = !Objects.equals(state, notedState);
        notedState = state;
        return changed;
    }

    /** Commands and damaged files can contain anything. {@link #load} accepts every text. */
    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        load(tag.getString(PROGRAM_TAG),
            tag.contains(STATE_TAG, Tag.TAG_COMPOUND) ? SavedProgramState.read(tag.getCompound(STATE_TAG)) : null);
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
        load(components.getOrDefault(ModComponents.PROGRAM, ""), null);
    }

    @Override
    @SuppressWarnings("deprecation") // Vanilla block entities override it as well; there is no replacement.
    public void removeComponentsFromTag(CompoundTag tag) {
        tag.remove(PROGRAM_TAG);
        tag.remove(STATE_TAG);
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
