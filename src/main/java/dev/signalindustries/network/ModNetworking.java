package dev.signalindustries.network;

import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.menu.TerminalMenu;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.Util;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

/**
 * Requests from clients. A client can send anything at any time, so every request is checked here and in the
 * menu, whatever the screen allows. See docs/adr/0009-programmable-controller.md.
 */
public final class ModNetworking {
    /**
     * In ticks of the client, after which a screen allows the next request. Longer than {@link RequestLimit#INTERVAL},
     * so that the server never refuses what a screen allows.
     */
    public static final int TICKS_BETWEEN_REQUESTS = 15;

    /** For all kinds of requests together. Players who left disappear from it by themselves. */
    private static final Map<ServerPlayer, RequestLimit> LIMITS = new WeakHashMap<>();

    private ModNetworking() {
    }

    public static void initialize() {
        PayloadTypeRegistry.playC2S().register(ApplyProgramPayload.TYPE, ApplyProgramPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ConfigureDevicePayload.TYPE, ConfigureDevicePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ManualSignalPayload.TYPE, ManualSignalPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ForgetDevicePayload.TYPE, ForgetDevicePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(TerminalUpdatePayload.TYPE, TerminalUpdatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ProgramPayload.TYPE, ProgramPayload.CODEC);
        ProtocolPayload.initialize();
        ServerPlayNetworking.registerGlobalReceiver(ApplyProgramPayload.TYPE,
            (payload, context) -> receive(payload, context.player()));
        ServerPlayNetworking.registerGlobalReceiver(ConfigureDevicePayload.TYPE,
            (payload, context) -> receive(payload, context.player()));
        ServerPlayNetworking.registerGlobalReceiver(ManualSignalPayload.TYPE,
            (payload, context) -> receive(payload, context.player()));
        ServerPlayNetworking.registerGlobalReceiver(ForgetDevicePayload.TYPE,
            (payload, context) -> receive(payload, context.player()));
    }

    /** Runs on the server thread. */
    public static void receive(ApplyProgramPayload payload, ServerPlayer player) {
        ControllerMenu menu = openMenu(player, payload.containerId(), ControllerMenu.class);
        if (menu == null) {
            return;
        }
        if (isTooFast(player)) {
            menu.reply(ControllerMenu.Reply.TOO_FAST);
        } else {
            menu.apply(payload.revision(), payload.source());
        }
    }

    /** Runs on the server thread. */
    public static void receive(ConfigureDevicePayload payload, ServerPlayer player) {
        receive(player, payload.containerId(), menu -> menu.configure(payload.device(), payload.change()));
    }

    /** Runs on the server thread. */
    public static void receive(ManualSignalPayload payload, ServerPlayer player) {
        receive(player, payload.containerId(), menu -> menu.setManualSignal(payload.device(), payload.signal()));
    }

    /** Runs on the server thread. */
    public static void receive(ForgetDevicePayload payload, ServerPlayer player) {
        receive(player, payload.containerId(), menu -> menu.forget(payload.device()));
    }

    /** Handles a request to a terminal, if the player may send it. */
    private static void receive(ServerPlayer player, int containerId, Consumer<TerminalMenu> request) {
        TerminalMenu menu = openMenu(player, containerId, TerminalMenu.class);
        if (menu == null) {
            return;
        }
        if (isTooFast(player)) {
            menu.reply(TerminalMenu.Reply.TOO_FAST);
        } else {
            request.accept(menu);
        }
    }

    /** Null if the player may not use this menu, or if the screen was closed while the request was on its way. */
    @Nullable
    private static <M extends AbstractContainerMenu> M openMenu(ServerPlayer player, int containerId, Class<M> type) {
        AbstractContainerMenu menu = player.containerMenu;
        return type.isInstance(menu) && menu.containerId == containerId && menu.stillValid(player) ? type.cast(menu) : null;
    }

    private static boolean isTooFast(ServerPlayer player) {
        return !LIMITS.computeIfAbsent(player, key -> new RequestLimit()).allows(Util.getMillis());
    }
}
