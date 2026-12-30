package dev.signalindustries.network;

import dev.signalindustries.menu.ControllerMenu;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * Requests from clients. A client can send anything at any time, so every request is checked here,
 * whatever the screen allows. See docs/adr/0009-programmable-controller.md.
 */
public final class ModNetworking {
    /** In ticks. Compiling is the most expensive thing that a client can ask for. */
    public static final int REQUEST_INTERVAL = 10;

    /** The tick of each player's last request. Players who left disappear from it by themselves. */
    private static final Map<ServerPlayer, Integer> LAST_REQUESTS = new WeakHashMap<>();

    private ModNetworking() {
    }

    public static void initialize() {
        PayloadTypeRegistry.playC2S().register(ApplyProgramPayload.TYPE, ApplyProgramPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ApplyProgramPayload.TYPE,
            (payload, context) -> receive(payload, context.player()));
    }

    /** Runs on the server thread. */
    public static void receive(ApplyProgramPayload payload, ServerPlayer player) {
        // This also covers a screen that was closed while the request was on its way.
        if (!(player.containerMenu instanceof ControllerMenu menu) || menu.containerId != payload.containerId()
                || !menu.stillValid(player)) {
            return;
        }
        int now = player.server.getTickCount();
        Integer last = LAST_REQUESTS.get(player);
        if (last != null && now - last < REQUEST_INTERVAL) {
            menu.reply(ControllerMenu.Reply.TOO_FAST);
            return;
        }
        LAST_REQUESTS.put(player, now);
        menu.apply(payload.revision(), payload.source());
    }
}
