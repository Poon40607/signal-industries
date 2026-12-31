package dev.signalindustries.multiplayer;

import java.nio.file.Path;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;

/**
 * Runs the scenarios on a thread of their own, so that they can be written from top to bottom. The server is started
 * three times: for the scenarios, after a normal stop, and after a crash.
 */
public final class TestServer implements DedicatedServerModInitializer {
    /** Far longer than the scenarios take. */
    private static final int MAX_MINUTES = 8;

    /** For the scenario with an overloaded server. */
    static volatile int millisecondsLostPerTick;

    @Override
    public void onInitializeServer() {
        TestPackets.register();
        ServerPlayNetworking.registerGlobalReceiver(TestPackets.Answer.TYPE, (answer, context) -> RemotePlayer.receive(answer));
        ServerTickEvents.END_SERVER_TICK.register(server -> pause(millisecondsLostPerTick));
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            start("Scenarios", () -> run(server));
            start("Watchdog", () -> {
                pause(MAX_MINUTES * 60_000);
                new Report(Path.of("results.txt")).fail("the server ran for more than " + MAX_MINUTES + " minutes");
                Runtime.getRuntime().halt(0);
            });
        });
    }

    private static void run(MinecraftServer server) {
        Scenarios scenarios = new Scenarios(server, new Report(Path.of("results.txt")));
        switch (System.getProperty("multiplayer.start")) {
            case "first" -> scenarios.play();
            case "afterStop" -> scenarios.checkAfterStop();
            case "afterCrash" -> scenarios.checkAfterCrash();
            case null, default -> throw new IllegalStateException("The property multiplayer.start is missing");
        }
        server.halt(false);
    }

    private static void start(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    static void pause(int milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
