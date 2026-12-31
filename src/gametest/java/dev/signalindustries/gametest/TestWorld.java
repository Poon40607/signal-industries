package dev.signalindustries.gametest;

import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.network.RequestLimit;
import dev.signalindustries.signal.LevelSignals;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** What the game tests share. */
final class TestWorld {
    private static final Field CONNECTION = field(ServerCommonPacketListenerImpl.class, Connection.class);
    private static final Field CHANNEL = field(Connection.class, Channel.class);

    /**
     * Chunks around a loaded one stay in memory, and their blocks stay connected. This is the distance to
     * the closest chunk that is really unloaded while a forced one stays.
     */
    static final int UNLOAD_DISTANCE = ChunkLevel.MAX_LEVEL - ChunkLevel.byStatus(FullChunkStatus.ENTITY_TICKING) + 1;

    private TestWorld() {
    }

    static BlockState device(Block block, int power, DyeColor channel) {
        return block.defaultBlockState()
            .setValue(LevelDeviceBlock.POWER, power)
            .setValue(SignalDeviceBlock.CHANNEL, channel);
    }

    static void assertSignal(GameTestHelper helper, BlockPos pos, int expected) {
        helper.assertValueEqual(signal(helper, helper.absolutePos(pos)), expected, "signal at " + pos);
    }

    /** Nobody sends anything on this channel, not even 0. */
    static void assertNoSignal(GameTestHelper helper, BlockPos pos, DyeColor channel) {
        helper.assertFalse(LevelSignals.of(helper.getLevel()).part(helper.absolutePos(pos)).node(Direction.UP)
            .hasSignal(channel.getId()), "there is a " + channel + " signal at " + pos);
    }

    /** The exact 16-bit signal on the white channel at the top side of a signal block. Takes an absolute position. */
    static int signal(GameTestHelper helper, BlockPos pos) {
        assertLoaded(helper, pos, true);
        return LevelSignals.of(helper.getLevel()).part(pos).node(Direction.UP).signal(DyeColor.WHITE.getId()).value();
    }

    /**
     * The timeout of tests that wait for {@linkplain #remoteChunk remote chunks}. Test servers tick as fast as they can, sometimes
     * thousands of times per second, but a busy computer needs seconds to load a chunk.
     */
    static final int LOADING_TIMEOUT = 20_000;

    /** A chunk that no other test keeps loaded. Every test needs its own distance. */
    static ChunkPos remoteChunk(GameTestHelper helper, int distance) {
        ChunkPos here = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
        return new ChunkPos(here.x + distance, here.z);
    }

    /** Forcing a chunk also loads those up to two chunks away. */
    static void forceChunks(ServerLevel level, ChunkPos from, ChunkPos to, boolean forced) {
        for (int x = from.x; x < to.x; x += 5) {
            level.setChunkForced(x, from.z, forced);
        }
        level.setChunkForced(to.x, to.z, forced);
    }

    /**
     * Takes an absolute position. A chunk counts as loaded some ticks before its block ticks run, and
     * on a busy server that can take long. Devices react to changes only after that.
     */
    static void assertTicking(GameTestHelper helper, BlockPos pos) {
        long chunk = ChunkPos.asLong(pos);
        ServerLevel level = helper.getLevel();
        helper.assertTrue(level.areEntitiesLoaded(chunk) && level.getChunkSource().isPositionTicking(chunk),
            "expected block ticks to run at " + pos);
    }

    /** After this, the server accepts one more request of a player who has sent too many. It measures time and not ticks. */
    static void waitForNextRequest() {
        try {
            Thread.sleep(RequestLimit.INTERVAL);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The packets that the server has sent to a simulated player since the last call, in their order. */
    static List<Packet<?>> takePackets(ServerPlayer player) {
        try {
            EmbeddedChannel channel = (EmbeddedChannel) CHANNEL.get(CONNECTION.get(player.connection));
            List<Packet<?>> packets = new ArrayList<>();
            for (Object packet = channel.readOutbound(); packet != null; packet = channel.readOutbound()) {
                if (packet instanceof Packet<?> known) {
                    packets.add(known);
                }
            }
            return packets;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Field field(Class<?> owner, Class<?> type) {
        Field field = Arrays.stream(owner.getDeclaredFields()).filter(f -> f.getType() == type).findFirst().orElseThrow();
        field.setAccessible(true);
        return field;
    }

    /** Takes an absolute position. Never loads a chunk. */
    static void assertLoaded(GameTestHelper helper, BlockPos pos, boolean expected) {
        helper.assertTrue(LevelSignals.of(helper.getLevel()).part(pos) != null == expected,
            "expected the block at " + pos + " to be " + (expected ? "loaded" : "unloaded"));
    }
}
