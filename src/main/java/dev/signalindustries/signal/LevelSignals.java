package dev.signalindustries.signal;

import dev.signalindustries.core.network.SignalEngine;
import dev.signalindustries.core.network.SignalNode;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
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
 * <p>Nothing here is saved, because the blocks in the world are the source of truth. Neighbours are
 * looked up in this index and never in the level: asking the level about a position in an unloaded
 * chunk would load that chunk. See docs/adr/0005-signal-blocks.md.
 */
public final class LevelSignals {
    /** Usually takes 0.2 to 0.6 ms on the development machine; see docs/benchmarks/signal-engine.md. */
    private static final int MAX_WORK_PER_TICK = 10_000;

    private static final Map<ServerLevel, LevelSignals> INSTANCES = new IdentityHashMap<>();

    private final ServerLevel level;
    private final SignalEngine engine = new SignalEngine();
    /** Chunk position to block position to part. */
    private final Long2ObjectMap<Long2ObjectMap<SignalPart>> chunks = new Long2ObjectOpenHashMap<>();

    private LevelSignals(ServerLevel level) {
        this.level = level;
    }

    public static void initialize() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> of(level).load(chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            // The level itself may be gone already while the server stops.
            LevelSignals signals = INSTANCES.get(level);
            if (signals != null) {
                signals.unload(chunk.getPos());
            }
        });
        ServerWorldEvents.UNLOAD.register((server, level) -> INSTANCES.remove(level));
        ServerTickEvents.END_WORLD_TICK.register(level -> {
            // Respect "/tick freeze".
            if (level.tickRateManager().runsNormally()) {
                of(level).engine.tick(MAX_WORK_PER_TICK);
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
            of(serverLevel).remove(pos);
        }
    }

    /** The region of {@link SignalEngine#addCable(long)}: a cube of 16 blocks, as Minecraft divides chunks. */
    public static long region(BlockPos pos) {
        return SectionPos.blockToSection(pos.asLong());
    }

    /** Null if there is no signal block at this position or its chunk is not loaded. */
    @Nullable
    public SignalPart part(BlockPos pos) {
        Long2ObjectMap<SignalPart> parts = chunks.get(ChunkPos.asLong(pos));
        return parts == null ? null : parts.get(pos.asLong());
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
        chunks.computeIfAbsent(ChunkPos.asLong(pos), key -> new Long2ObjectOpenHashMap<>()).put(pos.asLong(), part);
        for (Direction side : Direction.values()) {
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
            part.remove();
            if (parts.isEmpty()) {
                chunks.remove(chunk);
            }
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
    }

    private void unload(ChunkPos chunk) {
        Long2ObjectMap<SignalPart> parts = chunks.remove(chunk.toLong());
        if (parts != null) {
            parts.values().forEach(SignalPart::remove);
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
