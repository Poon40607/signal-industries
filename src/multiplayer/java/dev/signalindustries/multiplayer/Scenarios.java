package dev.signalindustries.multiplayer;

import dev.signalindustries.block.ControllerBlockEntity;
import dev.signalindustries.block.FluidTankBlockEntity;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.block.TerminalBlockEntity;
import dev.signalindustries.block.WaterPumpBlock;
import dev.signalindustries.core.scada.AlarmLimits;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.menu.TerminalMenu;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.signal.DeviceSettings;
import dev.signalindustries.signal.LevelSignals;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;

/**
 * What Alice and Bob do. Alice is an operator. Runs on its own thread, so everything that touches the world has to go
 * through {@link #onServer}.
 */
final class Scenarios {
    private static final int SECONDS_TO_WAIT = 15;
    private static final int SECONDS_TO_JOIN = 240;
    private static final Path EXPECTED = Path.of("expected.properties");

    /**
     * Outside of the spawn protection, and so far away from the spawn that nothing keeps it in memory. Minecraft keeps
     * the chunks around a loaded one, and the plant goes on there.
     */
    private static final BlockPos PLANT = new BlockPos(400, -60, 400);
    private static final BlockPos SOURCE = PLANT;
    private static final BlockPos CABLE = PLANT.east(1);
    private static final BlockPos TERMINAL = CABLE.above();
    private static final BlockPos CONTROLLER = PLANT.east(2);
    private static final BlockPos SECOND_CABLE = PLANT.east(3);
    private static final BlockPos OUTPUT = PLANT.east(4);
    private static final BlockPos LAMP = PLANT.east(5);
    private static final BlockPos FIRST_TANK = PLANT.east(9);
    private static final BlockPos PUMP = PLANT.east(10);
    private static final BlockPos SECOND_TANK = PLANT.east(11);
    private static final BlockPos CORNER = PLANT.offset(12, 2, 1);

    private static final String MOD = "signal_industries:";
    private static final String TOO_FAST = "That was too fast. Try again.";
    /** Counts its runs, so that one can see whether it has started again. */
    private static final String PROGRAM = """
        input level = white
        output lamp = blue
        var n = 0
        n = n + 1
        lamp = level
        """;

    private final MinecraftServer server;
    private final Report report;
    private final RemotePlayer alice;
    private final RemotePlayer bob;

    Scenarios(MinecraftServer server, Report report) {
        this.server = server;
        this.report = report;
        alice = new RemotePlayer(server, "Alice");
        bob = new RemotePlayer(server, "Bob");
    }

    private interface Scenario {
        void run() throws IOException;
    }

    void play() {
        run("Both players join", () -> {
            awaitPlayers();
            onServer(() -> {
                server.getPlayerList().op(alice.player().getGameProfile());
                return null;
            });
        });
        run("Alice builds, Bob watches", this::building);
        run("Both change one device", this::oneDevice);
        run("Both use manual mode", this::manualMode);
        run("Both change one program", this::oneProgram);
        run("Alice breaks what Bob uses", this::brokenBlocks);
        run("Bob leaves with an open screen", this::leaving);
        run("Spawn protection", this::spawnProtection);
        run("Slow connection", this::slowConnection);
        run("Overloaded server", this::overloadedServer);
        run("Far away and nobody online", this::farAway);
        run("Preparing the restart", this::prepareRestart);
    }

    void checkAfterStop() {
        run("After a normal stop", () -> {
            awaitPlayers();
            checkPlant();
        });
        run("Preparing the crash", () -> {
            // The program goes on while the server saves, so the saved one can only be further than this.
            writeExpected();
            onServer(() -> server.saveEverything(true, true, true));
            // Nobody saves this.
            onServer(() -> {
                controller().setSource("# lost");
                signals().configure(OUTPUT.asLong(), DeviceSettings.DEFAULT);
                return null;
            });
        });
        Runtime.getRuntime().halt(0);
    }

    void checkAfterCrash() {
        run("After a crash", () -> {
            awaitPlayers();
            checkPlant();
        });
        alice.tell("quit");
        bob.tell("quit");
        alice.tell("leave", 0);
        bob.tell("leave", 0);
        run("Both players quit", () -> await("nobody is online", () -> onServer(server::getPlayerCount), 0));
    }

    // --- Scenarios ---

    private void building() {
        BlockPos ground = PLANT.below();
        alice.place(MOD + "signal_test_block", ground);
        alice.place(MOD + "signal_cable", ground.east(1));
        alice.place(MOD + "programmable_controller", ground.east(2));
        alice.place(MOD + "signal_cable", ground.east(3));
        alice.place(MOD + "redstone_output", ground.east(4));
        alice.place("minecraft:redstone_lamp", ground.east(5));
        alice.place(MOD + "scada_terminal", CABLE);
        alice.place("minecraft:blue_dye", OUTPUT);
        await("the server has the output on the blue channel",
            () -> onServer(() -> level().getBlockState(OUTPUT)).getOptionalValue(SignalDeviceBlock.CHANNEL).orElse(null), DyeColor.BLUE);
        for (int i = 0; i < 10; i++) {
            alice.use(SOURCE);
        }
        openController(alice);
        alice.ask("write", PROGRAM);
        alice.press("Save and Run");
        await("the program runs", alice::message, "The program is running.");
        alice.ask("escape");
        await("the lamp is lit", () -> onServer(() -> level().getBlockState(LAMP).getValue(RedstoneLampBlock.LIT)), true);

        onServer(() -> {
            level().setBlockAndUpdate(FIRST_TANK, ModBlocks.FLUID_TANK.defaultBlockState());
            level().setBlockAndUpdate(SECOND_TANK, ModBlocks.FLUID_TANK.defaultBlockState());
            level().setBlockAndUpdate(PUMP, ModBlocks.WATER_PUMP.defaultBlockState().setValue(WaterPumpBlock.FACING, Direction.EAST));
            return null;
        });
        moveTo(alice, level(), PUMP.north(2));
        for (int i = 0; i < 3; i++) {
            alice.place("minecraft:water_bucket", FIRST_TANK);
        }
        // A click on the pump itself would only show its flow.
        alice.place(MOD + "signal_test_block", PUMP.south().below());
        for (int i = 0; i < 15; i++) {
            alice.use(PUMP.south());
        }
        await("the pump is done", () -> onServer(() -> List.of(buckets(FIRST_TANK), buckets(SECOND_TANK))), List.of(0L, 3L));
        awaitSameBlocks();
    }

    private long buckets(BlockPos tank) {
        return ((FluidTankBlockEntity) level().getBlockEntity(tank)).storage().getAmount() / FluidConstants.BUCKET;
    }

    private void awaitSameBlocks() {
        Supplier<String> expected = () -> onServer(() -> Views.blocks(level(), PLANT, CORNER));
        for (RemotePlayer player : List.of(alice, bob)) {
            await(player.name + " sees the same blocks as the server",
                () -> player.ask("blocks", PLANT, CORNER).equals(expected.get()), true);
        }
    }

    private void oneDevice() {
        openDevice(alice, TERMINAL, OUTPUT);
        openDevice(bob, TERMINAL, OUTPUT);
        alice.type("Name", "Main lamp");
        bob.type("Alarm above", "60000");
        pressWhenActive(alice, "Save");
        await("Alice's name is saved", () -> settings(OUTPUT).name(), "Main lamp");
        pressWhenActive(bob, "Save");
        await("Bob's limit is saved", () -> settings(OUTPUT).limits().high(), 60000);
        report.check("Bob has kept Alice's name", settings(OUTPUT).name(), "Main lamp");
        await("Bob sees Alice's name", () -> bob.ask("read", "Name"), "Main lamp");
        await("Alice sees Bob's limit", () -> alice.ask("read", "Alarm above"), "60000");

        alice.press("On dashboard");
        bob.press("Without signal");
        pressWhenActive(alice, "Save");
        await("the device is on the dashboard", () -> onServer(() -> terminal().dashboard()), List.of(OUTPUT.asLong()));
        pressWhenActive(bob, "Save");
        await("the reaction is saved", () -> settings(OUTPUT).lossReaction(), LossReaction.KEEP);
        report.check("the device is still on the dashboard", onServer(() -> terminal().dashboard()), List.of(OUTPUT.asLong()));
        await("Bob sees the dashboard", () -> bob.ask("label", "On dashboard"), "On dashboard: ON");

        alice.type("Name", "Alice's lamp");
        bob.type("Name", "Bob's lamp");
        pressWhenActive(alice, "Save");
        await("Alice's second name is saved", () -> settings(OUTPUT).name(), "Alice's lamp");
        report.check("Bob keeps what he has typed", bob.ask("read", "Name"), "Bob's lamp");
        pressWhenActive(bob, "Save");
        await("the last name counts", () -> settings(OUTPUT).name(), "Bob's lamp");
        await("Alice sees the last name", () -> alice.ask("read", "Name"), "Bob's lamp");
        awaitSamePlant(alice);
        awaitSamePlant(bob);
    }

    private void awaitSamePlant(RemotePlayer player) {
        await(player.name + " sees the same plant as the server", () -> player.ask("plant").equals(
            onServer(() -> Views.plant((TerminalMenu) player.player().containerMenu))), true);
    }

    private void manualMode() {
        openDevice(alice, TERMINAL, OUTPUT);
        openDevice(bob, TERMINAL, OUTPUT);
        alice.type("Manual signal", "0");
        pressWhenActive(alice, "Set");
        await("Bob sees the manual mode", () -> bob.ask("active", "Automatic"), "true");
        await("the lamp is off", () -> onServer(() -> level().getBlockState(LAMP).getValue(RedstoneLampBlock.LIT)), false);
        pressWhenActive(bob, "Automatic");
        await("Alice sees the automatic mode", () -> alice.ask("active", "Automatic"), "false");
        await("the lamp is lit again", () -> onServer(() -> level().getBlockState(LAMP).getValue(RedstoneLampBlock.LIT)), true);
        awaitSamePlant(alice);
        awaitSamePlant(bob);
    }

    private void oneProgram() {
        openController(alice);
        openController(bob);
        save(alice, PROGRAM + "# 1\n");
        await("Bob's editor follows", () -> bob.ask("text"), PROGRAM + "# 1\n");

        bob.ask("write", PROGRAM + "# Bob 2\n");
        save(alice, PROGRAM + "# Alice 2\n");
        pressWhenActive(bob, "Overwrite");
        await("Bob has overwritten the program", () -> onServer(() -> controller().source()), PROGRAM + "# Bob 2\n");
        await("Alice's editor follows", () -> alice.ask("text"), PROGRAM + "# Bob 2\n");

        bob.ask("write", PROGRAM + "# Bob 3\n");
        save(alice, PROGRAM + "# Alice 3\n");
        pressWhenActive(bob, "Load Their Version");
        await("Bob has loaded the program", () -> bob.ask("text"), PROGRAM + "# Alice 3\n");
        report.check("Bob has not changed the program", onServer(() -> controller().source()), PROGRAM + "# Alice 3\n");

        save(bob, PROGRAM);
        await("Bob can go on", bob::message, "The program is running.");
        await("Alice's program runs", alice::message, "The program is running.");
    }

    private void save(RemotePlayer player, String program) {
        player.ask("write", program);
        pressWhenActive(player, "Save and Run");
        await(player.name + "'s program is saved", () -> onServer(() -> controller().source()), program);
    }

    private void brokenBlocks() {
        openDevice(bob, TERMINAL, OUTPUT);
        alice.ask("break", OUTPUT);
        await("Bob sees that the device is gone", () -> bob.tries("active", "Remove"), true);
        report.check("the screen stays open", bob.screen(), "terminal");
        alice.place(MOD + "redstone_output", OUTPUT.below());
        alice.place("minecraft:blue_dye", OUTPUT);
        await("Bob can change it again", () -> bob.tries("active", "Save"), true);

        alice.ask("break", TERMINAL);
        await("the terminal has closed", bob::screen, "none");
        alice.place(MOD + "scada_terminal", CABLE);

        openController(bob);
        bob.ask("write", "# not saved");
        alice.ask("break", CONTROLLER);
        await("the editor has closed", bob::screen, "none");
        alice.place(MOD + "programmable_controller", CONTROLLER.below());
        openController(bob);
        save(bob, PROGRAM);
        await("the new controller works", bob::message, "The program is running.");
    }

    private void leaving() {
        openDevice(bob, TERMINAL, OUTPUT);
        bob.tell("leave", 40);
        await("Bob is gone", () -> onServer(() -> bob.player() == null), true);
        awaitPlayers();
        prepare(bob);
        openDevice(bob, TERMINAL, OUTPUT);
        bob.type("Name", "After the return");
        pressWhenActive(bob, "Save");
        await("Bob can go on after he has returned", () -> settings(OUTPUT).name(), "After the return");

        change(bob, ServerPlayer::kill);
        await("Bob has died", bob::screen, "death");
        bob.ask("respawn");
        await("Bob lives again", () -> onServer(() -> bob.player().isAlive()), true);
        prepare(bob);
        openDevice(bob, TERMINAL, OUTPUT);
        bob.type("Name", "After the death");
        pressWhenActive(bob, "Save");
        await("Bob can go on after his death", () -> settings(OUTPUT).name(), "After the death");

        ServerLevel nether = server.getLevel(Level.NETHER);
        BlockPos arrival = new BlockPos(0, 100, 0);
        // Somewhere in the Nether, there can be a wall, lava or nothing.
        onServer(() -> {
            nether.setBlockAndUpdate(arrival.below(), Blocks.STONE.defaultBlockState());
            nether.setBlockAndUpdate(arrival, Blocks.AIR.defaultBlockState());
            nether.setBlockAndUpdate(arrival.above(), Blocks.AIR.defaultBlockState());
            return null;
        });
        moveTo(bob, nether, arrival);
        await("the screen has closed in the Nether", bob::screen, "none");
        prepare(bob);

        for (GameType mode : List.of(GameType.SPECTATOR, GameType.ADVENTURE)) {
            openDevice(bob, TERMINAL, OUTPUT);
            change(bob, player -> player.setGameMode(mode));
            await("the screen has closed in the mode " + mode.getName(), bob::screen, "none");
            bob.use(TERMINAL);
            TestServer.pause(500);
            report.check("it cannot be opened in the mode " + mode.getName(), bob.screen(), "none");
            prepare(bob);
        }
        openDevice(bob, TERMINAL, OUTPUT);
        awaitSamePlant(bob);
    }

    private void spawnProtection() {
        BlockPos spawn = onServer(() -> level().getSharedSpawnPos()).atY(PLANT.getY());
        BlockPos device = spawn.east(15);
        BlockPos terminal = spawn.east(19);
        onServer(() -> {
            level().setBlockAndUpdate(device, ModBlocks.REDSTONE_OUTPUT.defaultBlockState());
            for (int x = 16; x < 19; x++) {
                level().setBlockAndUpdate(spawn.east(x), ModBlocks.SIGNAL_CABLE.defaultBlockState());
            }
            level().setBlockAndUpdate(terminal, ModBlocks.SCADA_TERMINAL.defaultBlockState());
            return null;
        });
        for (RemotePlayer player : List.of(alice, bob)) {
            moveTo(player, level(), terminal.north(2));
        }
        bob.place("minecraft:red_dye", device);
        TestServer.pause(500);
        report.check("Minecraft protects the device from Bob",
            onServer(() -> level().getBlockState(device).getValue(SignalDeviceBlock.CHANNEL)), DyeColor.WHITE);

        openDevice(bob, terminal, device);
        bob.type("Manual signal", "65535");
        pressWhenActive(bob, "Set");
        await("Bob reads why he cannot switch it on", bob::message, "This device is in a protected area.");
        report.check("the device is still automatic", settings(device), DeviceSettings.DEFAULT);
        bob.type("Name", "Bob was here");
        pressWhenActive(bob, "Save");
        await("Bob reads why he cannot change the name", bob::message, "This device is in a protected area.");
        report.check("the device has no name", settings(device), DeviceSettings.DEFAULT);

        openDevice(alice, terminal, device);
        alice.type("Name", "Protected");
        pressWhenActive(alice, "Save");
        await("the operator can change it", () -> settings(device).name(), "Protected");
    }

    private void slowConnection() {
        bob.ask("delay", 150, 100);
        changeQuickly(bob);
        openController(bob);
        for (int i = 1; i <= 3; i++) {
            bob.ask("write", PROGRAM + "# quick " + i + "\n");
            pressWhenActive(bob, "Save and Run");
        }
        await("the last program is saved", () -> onServer(() -> controller().source()), PROGRAM + "# quick 3\n");
        await("nothing was refused", bob::message, "The program is running.");
        save(bob, PROGRAM);
    }

    private void overloadedServer() {
        TestServer.millisecondsLostPerTick = 150;
        changeQuickly(alice);
    }

    /** Presses "Save" whenever the button allows it. */
    private void changeQuickly(RemotePlayer player) {
        openDevice(player, TERMINAL, OUTPUT);
        int refused = 0;
        for (int i = 1; i <= 6; i++) {
            player.type("Name", "Quick " + i);
            pressWhenActive(player, "Save");
            // The button becomes active again when the player may send the next request.
            String name = "Quick " + i;
            waitUntil(() -> player.message().equals(TOO_FAST) || settings(OUTPUT).name().equals(name));
            if (player.message().equals(TOO_FAST)) {
                refused++;
            }
        }
        report.check("no request was refused", refused, 0);
        await("the last name is saved", () -> settings(OUTPUT).name(), "Quick 6");
        awaitSamePlant(player);
        player.ask("escape");
    }

    private void farAway() {
        moveTo(bob, level(), PLANT.offset(3000, 0, 0));
        double before = runs();
        alice.use(SOURCE);
        await("the plant goes on for Alice", () -> onServer(() -> level().getBlockState(OUTPUT).getValue(LevelDeviceBlock.POWER)), 11);
        await("the program goes on", () -> runs() > before + 40, true);

        double last = runs();
        alice.tell("leave", 20 * 14);
        bob.tell("leave", 20 * 14);
        await("nobody is online", () -> onServer(server::getPlayerCount), 0);
        await("the plant is unloaded", () -> onServer(() -> signals().part(PLANT) == null), true);
        TestServer.pause(3000);
        report.check("the mod does not load it again", onServer(() -> signals().part(PLANT) == null), true);
        awaitPlayers();
        prepare(alice);
        prepare(bob);
        await("the program runs again", () -> onServer(() -> signals().part(PLANT) != null) && runs() > last, true);
        // The plant was unloaded for more than ten seconds, and nobody can have run its program in this time.
        report.check("the program was asleep meanwhile", runs() < last + 20 * 15, true);
        openDevice(alice, TERMINAL, OUTPUT);
        report.check("the absence has not caused an alarm", onServer(() -> terminal().activeAlarms()), 0);
        awaitSameBlocks();
    }

    private void prepareRestart() throws IOException {
        onServer(() -> {
            // The signal is above this limit, so there is an active alarm.
            signals().configure(OUTPUT.asLong(), new DeviceSettings("Main lamp", new AlarmLimits(0, 1000), LossReaction.KEEP, null));
            terminal().setOnDashboard(OUTPUT.asLong(), true);
            return null;
        });
        await("there is an alarm", () -> onServer(() -> terminal().activeAlarms()), 1);
        TestServer.pause(1000);
        writeExpected();
    }

    private void writeExpected() throws IOException {
        Properties expected = new Properties();
        expected.setProperty("runs", String.valueOf(runs()));
        expected.setProperty("plant", describePlant());
        try (Writer writer = Files.newBufferedWriter(EXPECTED)) {
            expected.store(writer, null);
        }
    }

    private void checkPlant() throws IOException {
        Properties expected = new Properties();
        try (Reader reader = Files.newBufferedReader(EXPECTED)) {
            expected.load(reader);
        }
        await("the plant is loaded", () -> onServer(() -> signals().part(PLANT) != null), true);
        await("everything is as before", this::describePlant, expected.getProperty("plant"));
        report.check("the program has not started again", runs() >= Double.parseDouble(expected.getProperty("runs")), true);
        prepare(alice);
        prepare(bob);
        awaitSameBlocks();
        openDevice(alice, TERMINAL, OUTPUT);
        openDevice(bob, TERMINAL, OUTPUT);
        awaitSamePlant(alice);
        awaitSamePlant(bob);
    }

    /** Everything that is saved and does not change by itself. */
    private String describePlant() {
        return onServer(() -> controller().source() + "\n" + controller().status() + "\n" + signals().settings(OUTPUT.asLong())
            + "\n" + terminal().dashboard() + "\n" + terminal().alarms());
    }

    // --- What the scenarios share ---

    private void run(String name, Scenario scenario) {
        report.begin(name);
        try {
            scenario.run();
        } catch (IOException | RuntimeException e) {
            e.printStackTrace();
            report.fail(e.toString());
        }
        try {
            TestServer.millisecondsLostPerTick = 0;
            for (RemotePlayer player : List.of(alice, bob)) {
                if (onServer(() -> player.player() != null)) {
                    player.ask("delay", 0, 0);
                    prepare(player);
                }
            }
        } catch (RuntimeException e) {
            e.printStackTrace();
            report.fail("cannot go on: " + e);
        }
    }

    private void awaitPlayers() {
        long end = System.currentTimeMillis() + SECONDS_TO_JOIN * 1000L;
        while (!onServer(() -> alice.player() != null && bob.player() != null)) {
            if (System.currentTimeMillis() > end) {
                throw new IllegalStateException("The players do not join");
            }
            TestServer.pause(100);
        }
    }

    /** Puts a player with an empty screen next to the plant. */
    private void prepare(RemotePlayer player) {
        change(player, serverPlayer -> {
            serverPlayer.closeContainer();
            serverPlayer.setGameMode(GameType.CREATIVE);
        });
        moveTo(player, level(), CONTROLLER.north(2));
        waitUntil(() -> player.screen().equals("none"));
    }

    private void moveTo(RemotePlayer player, ServerLevel level, BlockPos pos) {
        change(player, serverPlayer -> serverPlayer.teleportTo(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 30));
        // The client confirms a teleport before the server accepts anything else from it.
        player.screen();
        waitUntil(() -> onServer(() -> level.isPositionEntityTicking(pos)));
        waitUntil(() -> !player.ask("blocks", pos.below(), pos.below()).isEmpty());
    }

    private void change(RemotePlayer player, Consumer<ServerPlayer> change) {
        onServer(() -> {
            change.accept(player.player());
            return null;
        });
    }

    private void openController(RemotePlayer player) {
        player.use(CONTROLLER);
        waitUntil(() -> player.screen().equals("controller"));
    }

    private void openDevice(RemotePlayer player, BlockPos terminal, BlockPos device) {
        player.use(terminal);
        waitUntil(() -> player.screen().equals("terminal"));
        player.press("Devices");
        // For two seconds after loading, a terminal only lists what it remembers. Then its search finds the device, and the
        // boxes appear.
        waitUntil(() -> player.tries("select", device) && player.tries("read", "Name"));
    }

    private void pressWhenActive(RemotePlayer player, String label) {
        waitUntil(() -> player.tries("press", label));
    }

    private void waitUntil(Supplier<Boolean> condition) {
        if (!waitFor(condition)) {
            throw new IllegalStateException("This did not happen in " + SECONDS_TO_WAIT + " seconds");
        }
    }

    /** Reports the value from the last look. Another look could already find the next change. */
    private void await(String what, Supplier<?> actual, Object expected) {
        Object[] last = new Object[1];
        waitFor(() -> {
            last[0] = actual.get();
            return expected.equals(last[0]);
        });
        report.check(what, last[0], expected);
    }

    private static boolean waitFor(Supplier<Boolean> condition) {
        long end = System.currentTimeMillis() + SECONDS_TO_WAIT * 1000L;
        while (!condition.get()) {
            if (System.currentTimeMillis() > end) {
                return false;
            }
            TestServer.pause(50);
        }
        return true;
    }

    private <T> T onServer(Supplier<T> task) {
        return server.submit(task).join();
    }

    // Only on the server thread, or for values that do not change:

    private ServerLevel level() {
        return server.overworld();
    }

    private LevelSignals signals() {
        return LevelSignals.of(level());
    }

    private ControllerBlockEntity controller() {
        return (ControllerBlockEntity) level().getBlockEntity(CONTROLLER);
    }

    private TerminalBlockEntity terminal() {
        return (TerminalBlockEntity) level().getBlockEntity(TERMINAL);
    }

    // On the thread of the scenarios:

    private DeviceSettings settings(BlockPos pos) {
        return onServer(() -> signals().settings(pos.asLong()));
    }

    private double runs() {
        return onServer(() -> controller().run().state().numbers().get("n"));
    }
}
