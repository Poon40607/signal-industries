package dev.signalindustries.signal;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import dev.signalindustries.core.scada.PlantSearch;
import dev.signalindustries.core.signal.AnalogSignal;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.function.LongConsumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the {@link SignalEngine} of one dimension in line with the signal blocks in its loaded
 * chunks.
 *
 * <p>Only the {@link DeviceSettings} are saved, because for everything else the blocks in the world are
 * the source of truth. Neighbours are looked up in this index and never in the level: asking the level
 * about a position in an unloaded chunk would load that chunk. See docs/adr/0005-signal-blocks.md.
 */
public final class LevelSignals {
    /**
     * Enough for one step per tick at the supported size, even while players build. With less, a step would take two
     * ticks, and all programs and timers would run slowly. See docs/benchmarks/multiplayer.md.
     */
    private static final int MAX_WORK_PER_TICK = 20_000;
    /** Blocks, for the searches of all terminals together. About 1 ms; see docs/benchmarks/scada-terminal.md. */
    private static final int MAX_SEARCHED_BLOCKS_PER_TICK = 2_000;

    /** Two seconds. Sensors measure four times as often. */
    static final int TIMEOUT_TICKS = 40;

    private static final Direction[] SIDES = Direction.values();

    private static final Map<ServerLevel, LevelSignals> INSTANCES = new IdentityHashMap<>();

    private final ServerLevel level;
    private final SignalEngine engine = new SignalEngine();
    /** Chunk position to block position to part. */
    private final Long2ObjectMap<Long2ObjectMap<SignalPart>> chunks = new Long2ObjectOpenHashMap<>();
    private final SavedDeviceSettings settings;

    private final Set<TimedPart> timedParts = new ReferenceOpenHashSet<>();
    private int ticksUntilTimeout = TIMEOUT_TICKS;

    private final Queue<PlantSearch> searches = new ArrayDeque<>();
    private int changes;

    private LevelSignals(ServerLevel level) {
        this.level = level;
        this.settings = SavedDeviceSettings.of(level);
    }

    public static void initialize() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> of(level).load(chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            // The level itself may be gone already while the server stops.
            LevelSignals signals = INSTANCES.get(level);
            if (signals != null) {
                signals.unload(chunk);
            }
        });
        ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) -> INSTANCES.values().forEach(LevelSignals::beforeSaving));
        ServerWorldEvents.UNLOAD.register((server, level) -> INSTANCES.remove(level));
        ServerTickEvents.END_WORLD_TICK.register(level -> {
            // Respect "/tick freeze".
            if (level.tickRateManager().runsNormally()) {
                of(level).tick();
            }
        });
    }

    public static LevelSignals of(ServerLevel level) {
        return INSTANCES.computeIfAbsent(level, LevelSignals::new);
    }

    public static void blockPlaced(Level level, BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel serverLevel) {
            of(serverLevel).put(pos, state);
        }
    }

    public static void blockRemoved(Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) {
            LevelSignals signals = of(serverLevel);
            signals.remove(pos);
            signals.settings.remove(pos.asLong());
        }
    }

    private void tick() {
        if (--ticksUntilTimeout == 0) {
            ticksUntilTimeout = TIMEOUT_TICKS;
            timedParts.forEach(TimedPart::checkTimeout);
        }
        engine.tick(MAX_WORK_PER_TICK);
        int remaining = MAX_SEARCHED_BLOCKS_PER_TICK;
        while (remaining > 0 && !searches.isEmpty()) {
            remaining -= searches.element().run(remaining);
            if (searches.element().isDone()) {
                searches.remove();
            }
        }
    }

    /** Starts to look for the devices that are connected with this block. This takes at least until the end of the tick. */
    public PlantSearch search(BlockPos start, int maxDevices) {
        PlantSearch search = new PlantSearch(new PlantSearch.Plant() {
            @Override
            public void neighbours(long block, LongConsumer result) {
                forEachNeighbour(block, result);
            }

            @Override
            public boolean isDevice(long block) {
                return part(block) instanceof ObservedPart;
            }

            @Override
            public boolean isLoaded(long block) {
                return LevelSignals.this.isLoaded(block);
            }
        }, start.asLong(), maxDevices);
        searches.add(search);
        return search;
    }

    /** Also reports the place of a neighbour that is not loaded. */
    private void forEachNeighbour(long pos, LongConsumer result) {
        SignalPart part = part(pos);
        if (part == null) {
            return;
        }
        for (Direction side : SIDES) {
            long neighbourPos = BlockPos.offset(pos, side);
            if (part.node(side) != null) {
                SignalPart neighbour = part(neighbourPos);
                // The chunk of this block is loaded, so only its neighbours have to be checked.
                if (neighbour == null ? chunk(neighbourPos) != chunk(pos) && !isLoaded(neighbourPos) : neighbour.node(side.getOpposite()) != null) {
                    result.accept(neighbourPos);
                }
            }
        }
    }

    /** Whether {@link #part} knows what is at this position. Does not load anything. */
    public boolean isLoaded(long pos) {
        // Parts stay for a while in chunks that Minecraft does not give to anyone any more.
        return part(pos) != null || level.getChunkSource().getChunkNow(
            SectionPos.blockToSectionCoord(BlockPos.getX(pos)), SectionPos.blockToSectionCoord(BlockPos.getZ(pos))) != null;
    }

    /** Another number than before means that signal blocks were added or removed. */
    public int changes() {
        return changes;
    }

    /** Another number than before means that the settings of a device have changed. */
    public int settingsChanges() {
        return settings.changes();
    }

    /** The defaults if the players have not changed anything. */
    public DeviceSettings settings(long pos) {
        return settings.get(pos);
    }

    /** Saves the settings of a device and applies them. */
    public void configure(long pos, DeviceSettings newSettings) {
        if (!(part(pos) instanceof ObservedPart part)) {
            throw new IllegalArgumentException("There is no device at " + BlockPos.of(pos));
        }
        settings.put(pos, newSettings);
        applySettings(pos, part);
    }

    private void applySettings(long pos, SignalPart part) {
        if (part instanceof DevicePart device) {
            device.apply(settings.get(pos));
        }
    }

    /** The signal that a device had when it was saved. Null if it is not known, or if the device does not need it. */
    @Nullable
    public AnalogSignal lastSignal(BlockPos pos) {
        return settings.lastSignal(pos.asLong());
    }

    private void saveLastSignal(long pos, SignalPart part) {
        if (part instanceof DevicePart device) {
            settings.setLastSignal(pos, device.signalToSave());
        }
    }

    private void beforeSaving() {
        chunks.forEach((pos, parts) -> {
            parts.forEach(this::saveLastSignal);
            // Null for a chunk that is only kept in memory. It is saved when it is unloaded.
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
            if (chunk != null) {
                markChanges(chunk, parts);
            }
        });
    }

    /** Minecraft saves only chunks that are marked as changed, and does not know what the engine has done. */
    private static void markChanges(LevelChunk chunk, Long2ObjectMap<SignalPart> parts) {
        for (SignalPart part : parts.values()) {
            // Every part has to be asked, or it would report the same changes again before the next save.
            if (part.takeChanges()) {
                chunk.setUnsaved(true);
            }
        }
    }

    /** The region of {@link SignalEngine#addCable(long)}: a cube of 16 blocks, as Minecraft divides chunks. */
    public static long region(BlockPos pos) {
        return SectionPos.blockToSection(pos.asLong());
    }

    /** Null if there is no signal block at this position or its chunk is not loaded. */
    @Nullable
    public SignalPart part(BlockPos pos) {
        return part(pos.asLong());
    }

    /** @param pos see {@link BlockPos#asLong()} */
    @Nullable
    public SignalPart part(long pos) {
        Long2ObjectMap<SignalPart> parts = chunks.get(chunk(pos));
        return parts == null ? null : parts.get(pos);
    }

    static long chunk(long pos) {
        return ChunkPos.asLong(SectionPos.blockToSectionCoord(BlockPos.getX(pos)), SectionPos.blockToSectionCoord(BlockPos.getZ(pos)));
    }

    /** Returns the part if one had to be created. */
    @Nullable
    private SignalPart put(BlockPos pos, BlockState state) {
        SignalPart existing = part(pos);
        if (existing != null) {
            if (existing.update(state)) {
                return null;
            }
            remove(pos);
        }

        SignalPart part = ((SignalBlock) state.getBlock()).createPart(engine, level, pos.immutable(), state);
        changes++;
        chunks.computeIfAbsent(ChunkPos.asLong(pos), key -> new Long2ObjectOpenHashMap<>()).put(pos.asLong(), part);
        if (part instanceof TimedPart timed) {
            timedParts.add(timed);
        }
        applySettings(pos.asLong(), part);
        for (Direction side : SIDES) {
            SignalPart neighbour = part(pos.relative(side));
            if (neighbour != null) {
                connect(part.node(side), neighbour.node(side.getOpposite()));
            }
        }
        return part;
    }

    private void connect(@Nullable SignalNode a, @Nullable SignalNode b) {
        if (a != null && b != null) {
            engine.connect(a, b);
        }
    }

    private void remove(BlockPos pos) {
        long chunk = ChunkPos.asLong(pos);
        Long2ObjectMap<SignalPart> parts = chunks.get(chunk);
        SignalPart part = parts == null ? null : parts.remove(pos.asLong());
        if (part != null) {
            changes++;
            removePart(part);
            if (parts.isEmpty()) {
                chunks.remove(chunk);
            }
        }
    }

    private void removePart(SignalPart part) {
        part.remove();
        if (part instanceof TimedPart timed) {
            timedParts.remove(timed);
        }
    }

    private void load(LevelChunk chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            // Checks the section's palette, so sections without signal blocks cost almost nothing.
            if (!section.maybeHas(LevelSignals::isSignalBlock)) {
                continue;
            }
            int bottom = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            for (BlockPos local : BlockPos.betweenClosed(0, 0, 0, 15, 15, 15)) {
                BlockState state = section.getBlockState(local.getX(), local.getY(), local.getZ());
                if (isSignalBlock(state)) {
                    BlockPos pos = chunk.getPos().getBlockAt(local.getX(), bottom + local.getY(), local.getZ());
                    SignalPart part = put(pos, state);
                    if (part != null) {
                        part.loadedFromChunk(chunk);
                    }
                }
            }
        }
        // Other programs can edit saved worlds, and after a crash the chunk can be older than the settings.
        settings.removeInChunk(chunk.getPos().toLong(), pos -> !(part(pos) instanceof ObservedPart));
    }

    /** Minecraft saves the chunk after this, and only if it is marked as changed. */
    private void unload(LevelChunk chunk) {
        Long2ObjectMap<SignalPart> parts = chunks.remove(chunk.getPos().toLong());
        if (parts != null) {
            changes++;
            parts.forEach(this::saveLastSignal);
            markChanges(chunk, parts);
            parts.values().forEach(this::removePart);
        }
    }

    /** Whether this block connects to a neighbour on the given side. */
    public static boolean hasPort(BlockState state, Direction side) {
        return state.getBlock() instanceof SignalBlock block && block.hasPort(state, side);
    }

    private static boolean isSignalBlock(BlockState state) {
        return state.getBlock() instanceof SignalBlock;
    }
}
