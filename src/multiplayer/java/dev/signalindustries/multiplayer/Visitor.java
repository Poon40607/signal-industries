package dev.signalindustries.multiplayer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;

/**
 * A client without the mod tries to join. Writes what its player sees into a file and stops. Uses nothing of
 * Fabric API, because one of these clients does not have it.
 */
final class Visitor {
    static final String RESULT = "result.txt";
    private static final long SECONDS_TO_WAIT = 240;
    /** The world arrives in pieces, so a client can also fail some time after it has joined. */
    private static final int SECONDS_IN_WORLD = 5;
    private static final long SECONDS_TO_STOP = 30;

    private Visitor() {
    }

    static void start() {
        Thread thread = new Thread(Visitor::run, "Visitor");
        thread.setDaemon(true);
        thread.start();
    }

    private static void run() {
        String result = "timeout";
        try {
            Files.deleteIfExists(Path.of(RESULT));
            int secondsInWorld = 0;
            for (int second = 0; second < SECONDS_TO_WAIT; second++) {
                Thread.sleep(1000);
                Minecraft client = Minecraft.getInstance();
                if (client == null || !client.isRunning()) {
                    continue;
                }
                String seen = client.submit(() -> look(client)).join();
                if (seen.equals("world")) {
                    if (++secondsInWorld < SECONDS_IN_WORLD) {
                        continue;
                    }
                } else if (seen.isEmpty()) {
                    continue;
                }
                result = seen;
                break;
            }
            Files.writeString(Path.of(RESULT), result);
            // Not at once, because the graphics driver would crash while the client is drawing.
            Minecraft.getInstance().stop();
            Thread.sleep(SECONDS_TO_STOP * 1000);
        } catch (IOException | InterruptedException e) {
            e.printStackTrace();
        }
        Runtime.getRuntime().halt(1);
    }

    /** Connects if necessary. Empty if there is nothing to report yet. */
    private static String look(Minecraft client) {
        Screen screen = client.screen;
        if (client.player != null) {
            return "world";
        }
        if (screen instanceof DisconnectedScreen) {
            String message = screen.getNarrationMessage().getString();
            if (!message.contains("Connection refused")) {
                return message.replace('\n', ' ');
            }
        }
        Connecting.connect(client, TestClient.SERVER_PORT);
        return "";
    }
}
