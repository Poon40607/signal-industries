package dev.signalindustries.multiplayer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

final class Connecting {
    private Connecting() {
    }

    /** Does nothing while the client is still starting or already connecting. */
    static void connect(Minecraft client, int port) {
        if (client.getOverlay() == null && client.level == null
                && (client.screen instanceof TitleScreen || client.screen instanceof DisconnectedScreen)) {
            String address = "127.0.0.1:" + port;
            ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(address),
                new ServerData("test", address, ServerData.Type.OTHER), false, null);
        }
    }
}
