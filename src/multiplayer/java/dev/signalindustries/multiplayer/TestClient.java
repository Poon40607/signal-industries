package dev.signalindustries.multiplayer;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class TestClient implements ClientModInitializer {
    /** See src/multiplayer/run/server.properties. */
    static final int SERVER_PORT = 25599;

    @Override
    public void onInitializeClient() {
        // Without the mod there may be no Fabric API either, so the other classes must not be loaded then.
        if (FabricLoader.getInstance().isModLoaded("signal_industries")) {
            RemoteControl.start();
        } else {
            Visitor.start();
        }
    }
}
