package dev.signalindustries.gametest;

import static dev.signalindustries.gametest.TestWorld.assertLoaded;
import static dev.signalindustries.gametest.TestWorld.assertTicking;
import static dev.signalindustries.gametest.TestWorld.device;
import static dev.signalindustries.gametest.TestWorld.remoteChunk;
import static dev.signalindustries.gametest.TestWorld.takePackets;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.benchmark.FactoryLayout;
import dev.signalindustries.benchmark.FactoryLayout.Block;
import dev.signalindustries.benchmark.FactoryLayout.Kind;
import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.core.plc.Channels;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.menu.TerminalMenu;
import dev.signalindustries.network.TerminalUpdatePayload;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.DeviceChange;
import dev.signalindustries.signal.DeviceSettings;
import dev.signalindustries.signal.LevelSignals;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The size that the mod supports: ten players and 1,000 devices, among them 100 controllers that always calculate, at
 * 10,000 cables. Every player has another terminal open. Two of them build all the time, and the others change settings.
 *
 * <p>Writes the times into the log, because they depend on the computer. Checks what does not: how much each player
 * receives, and that every program runs in every tick. See docs/benchmarks/multiplayer.md.
 */
public final class ManyPlayersGameTest implements FabricGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ManyPlayersGameTest.class);
    private static final int PLAYERS = 10;
    private static final int BUILDERS = 2;
    private static final int CHANNELS = 8;
    private static final int WARM_UP_TICKS = 300;
    private static final int MEASURED_TICKS = 1_200;
    private static final int TICKS_BETWEEN_CHANGES = 200;
    private static final int MAX_BYTES_PER_SECOND = 50_000;

    /** Measures one dimension from its first event of a tick to its last one, and the part of {@link LevelSignals}. */
    private static final class Stopwatch {
        private static final ResourceLocation BEFORE = SignalIndustries.id("test_before");
        private static final ResourceLocation AFTER = SignalIndustries.id("test_after");

        private final List<Long> ticks = new ArrayList<>();
        private final List<Long> signals = new ArrayList<>();
        private boolean running;
        private long start;
        private long signalsStart;

        Stopwatch(ServerLevel measured) {
            ServerTickEvents.START_WORLD_TICK.register(level -> {
                if (level == measured) {
                    start = System.nanoTime();
                }
            });
            ServerTickEvents.END_WORLD_TICK.addPhaseOrdering(BEFORE, Event.DEFAULT_PHASE);
            ServerTickEvents.END_WORLD_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER);
            ServerTickEvents.END_WORLD_TICK.register(BEFORE, level -> {
                if (level == measured) {
                    signalsStart = System.nanoTime();
                }
            });
            ServerTickEvents.END_WORLD_TICK.register(AFTER, level -> {
                if (level == measured && running) {
                    long now = System.nanoTime();
                    ticks.add(now - start);
                    signals.add(now - signalsStart);
                }
            });
        }

        void start() {
            ticks.clear();
            signals.clear();
            running = true;
        }

        void stop(String what) {
            running = false;
            LOGGER.info("{}: whole dimension {}", what, describe(ticks));
            LOGGER.info("{}: signals only    {}", what, describe(signals));
        }

        private static String describe(List<Long> times) {
            long[] sorted = times.stream().mapToLong(time -> time).sorted().toArray();
            return String.format(Locale.ROOT, "%d ticks, average %.2f ms, median %.2f ms, 99%% %.2f ms, longest %.2f ms", sorted.length,
                Arrays.stream(sorted).average().orElseThrow() / 1e6, sorted[sorted.length / 2] / 1e6,
                sorted[sorted.length * 99 / 100] / 1e6, sorted[sorted.length - 1] / 1e6);
        }
    }

    private final List<Block> blocks = new FactoryLayout(10_000, 1_000).blocks();
    private final List<Block> devices = blocks.stream().filter(b -> b.kind() != Kind.CABLE).toList();
    private final List<Block> controllers = devices.stream().filter(ManyPlayersGameTest::isController).toList();
    /** Along the trunks near the center, so that all players are in the middle of the plant. */
    private final List<Block> terminals = blocks.stream().filter(b -> b.kind() == Kind.CABLE && b.arm() >= 0
        && (b.x() == 0 || b.z() == 0) && (b.x() + b.z()) % 3 == 0).limit(PLAYERS).toList();
    private final List<ServerPlayer> players = new ArrayList<>();
    private final long[] bytes = new long[PLAYERS];
    private long largest;
    private int changes;

    @GameTest(template = EMPTY_STRUCTURE, batch = "manyPlayers", timeoutTicks = 20_000)
    public void tenPlayersInALargePlant(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos center = remoteChunk(helper, 9000).getBlockAt(8, 200, 8);
        Set<ChunkPos> chunks = blocks.stream().map(b -> new ChunkPos(at(center, b))).collect(Collectors.toSet());
        Stopwatch stopwatch = new Stopwatch(level);
        double[] runs = new double[controllers.size()];
        helper.assertValueEqual(controllers.size(), 100, "controllers");

        chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, true));
        helper.startSequence()
            .thenWaitUntil(() -> chunks.forEach(chunk -> assertTicking(helper, chunk.getWorldPosition())))
            .thenExecute(() -> terminals.forEach(b -> players.add(playerAt(helper, at(center, b).above(2)))))
            .thenIdle(WARM_UP_TICKS)
            .thenExecuteFor(20, this::drain)
            .thenExecute(stopwatch::start)
            .thenExecuteFor(MEASURED_TICKS / 2, this::drain)
            .thenExecute(() -> stopwatch.stop("Ten players without the plant"))

            .thenExecute(() -> build(level, center))
            .thenWaitUntil(() -> terminals.forEach(b -> helper.assertValueEqual(
                terminal(level, center, b).devices().size(), devices.size(), "devices of the terminal")))
            .thenExecute(() -> {
                for (int i = 0; i < PLAYERS; i++) {
                    players.get(i).openMenu(terminal(level, center, terminals.get(i)));
                }
            })
            .thenExecuteFor(WARM_UP_TICKS, () -> {
                play(level, center, helper.getTick());
                drain();
            })
            .thenExecute(() -> {
                Arrays.fill(bytes, 0);
                changes = 0;
                for (int i = 0; i < runs.length; i++) {
                    runs[i] = runs(level, center, controllers.get(i));
                }
                stopwatch.start();
            })
            .thenExecuteFor(MEASURED_TICKS, () -> {
                play(level, center, helper.getTick());
                drain();
            })
            .thenExecute(() -> {
                stopwatch.stop("Ten players in the plant");
                long most = Arrays.stream(bytes).max().orElseThrow() * 20 / MEASURED_TICKS;
                LOGGER.info("Ten players in the plant: at most {} bytes per second for one player, largest packet {} bytes, "
                    + "{} changed settings", most, largest, changes);
                for (int i = 0; i < runs.length; i++) {
                    double done = runs(level, center, controllers.get(i)) - runs[i];
                    helper.assertTrue(Math.abs(done - MEASURED_TICKS) <= 1, "controller " + i + " ran " + done + " times");
                }
                for (ServerPlayer player : players) {
                    helper.assertTrue(player.containerMenu instanceof TerminalMenu, "a screen has closed");
                }
                helper.assertTrue(most <= MAX_BYTES_PER_SECOND, "a player receives " + most + " bytes per second");
            })
            .thenExecute(() -> players.forEach(player -> player.server.getPlayerList().remove(player)))
            .thenExecute(() -> chunks.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)))
            // The tests of another batch must not wait for all this work.
            .thenWaitUntil(() -> blocks.forEach(b -> assertLoaded(helper, at(center, b), false)))
            .thenIdle(20)
            .thenSucceed();
    }

    private void build(ServerLevel level, BlockPos center) {
        blocks.forEach(b -> level.setBlockAndUpdate(at(center, b), state(b)));
        for (Block controller : controllers) {
            ((ControllerBlockEntity) level.getBlockEntity(at(center, controller))).setSource(program(controller));
        }
        for (int i = 0; i < devices.size(); i++) {
            // In the plant of a careful player, every device has a name and limits.
            LevelSignals.of(level).configure(at(center, devices.get(i)).asLong(),
                new DeviceSettings("Device " + i + " in hall " + devices.get(i).arm(), new AlarmLimits(1, 65_000), LossReaction.OFF, null));
        }
        terminals.forEach(b -> level.setBlockAndUpdate(at(center, b).above(), ModBlocks.SCADA_TERMINAL.defaultBlockState()));
    }

    /** What the players do in this tick. */
    private void play(ServerLevel level, BlockPos center, long tick) {
        // The first one builds cables on top of the plant and breaks them again.
        if (tick % 4 == 0) {
            BlockPos pos = at(center, blocks.get(4_000 + (int) (tick / 8 % 1_000))).above();
            level.setBlockAndUpdate(pos, (tick % 8 == 0 ? ModBlocks.SIGNAL_CABLE : Blocks.AIR).defaultBlockState());
        }
        // The second one replaces the first cable of an arm, which cuts off a quarter of the plant for a moment.
        if (tick % 40 == 0 || tick % 40 == 2) {
            BlockPos pos = at(center, blocks.get(1 + (int) (tick / 40 % FactoryLayout.ARMS)));
            level.setBlockAndUpdate(pos, (tick % 40 == 0 ? Blocks.AIR : ModBlocks.SIGNAL_CABLE).defaultBlockState());
        }
        for (int i = BUILDERS; i < PLAYERS; i++) {
            if (tick % TICKS_BETWEEN_CHANGES == i * TICKS_BETWEEN_CHANGES / PLAYERS) {
                int device = (int) (tick * 7 % devices.size());
                TerminalMenu menu = (TerminalMenu) players.get(i).containerMenu;
                menu.configure(at(center, devices.get(device)).asLong(), new DeviceChange(Optional.of("Renamed by " + i + " at " + tick),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
                changes += menu.reply() == TerminalMenu.Reply.ACCEPTED ? 1 : 0;
            }
        }
    }

    /** Takes the packets that the server has sent to the players, and counts the bytes of those of the mod. */
    private void drain() {
        for (int i = 0; i < PLAYERS; i++) {
            for (Packet<?> packet : takePackets(players.get(i))) {
                if (packet instanceof ClientboundCustomPayloadPacket custom && custom.payload() instanceof TerminalUpdatePayload update) {
                    RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), players.get(i).registryAccess());
                    TerminalUpdatePayload.CODEC.encode(buffer, update);
                    bytes[i] += buffer.readableBytes();
                    largest = Math.max(largest, buffer.readableBytes());
                }
            }
        }
    }

    @SuppressWarnings("removal") // There is no other mock player that can open menus.
    private static ServerPlayer playerAt(GameTestHelper helper, BlockPos pos) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setNoGravity(true);
        player.moveTo(Vec3.atBottomCenterOf(pos));
        return player;
    }

    private static TerminalBlockEntity terminal(ServerLevel level, BlockPos center, Block cable) {
        return (TerminalBlockEntity) level.getBlockEntity(at(center, cable).above());
    }

    private static double runs(ServerLevel level, BlockPos center, Block controller) {
        return ((ControllerBlockEntity) level.getBlockEntity(at(center, controller))).run().state().numbers().get("n");
    }

    private static BlockPos at(BlockPos center, Block block) {
        return center.offset(block.x(), 0, block.z());
    }

    private static boolean isController(Block block) {
        return block.kind() == Kind.LOGIC && block.number() % 2 == 0;
    }

    private static BlockState state(Block block) {
        return switch (block.kind()) {
            case CABLE -> ModBlocks.SIGNAL_CABLE.defaultBlockState();
            case SOURCE -> device(ModBlocks.SIGNAL_TEST_BLOCK, 1 + block.number() % 15, channel(block));
            case RECEIVER -> device(ModBlocks.REDSTONE_OUTPUT, 0, channel(block));
            case LOGIC -> isController(block) ? ModBlocks.PROGRAMMABLE_CONTROLLER.defaultBlockState()
                : device(ModBlocks.LIGHT_SENSOR, 0, channel(block));
        };
    }

    /** Changes its output in every tick, and with it the input of another controller. */
    private static String program(Block block) {
        int input = channel(block).getId();
        return "input in = " + Channels.NAMES.get(CHANNELS + input)
            + "\noutput out = " + Channels.NAMES.get(CHANNELS + (input + 1) % CHANNELS)
            + "\nvar n = 0\nn = n + 1"
            + "\nout = (in * 31 + n * 17 + " + block.number() + " * 257 + 1) mod 65536";
    }

    private static DyeColor channel(Block block) {
        return DyeColor.byId(block.number() / FactoryLayout.ARMS % CHANNELS);
    }
}
