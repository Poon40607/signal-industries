package dev.signalindustries.client;

import dev.signalindustries.block.SignalDeviceBlock;
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.menu.TerminalMenu;
import dev.signalindustries.network.ProgramPayload;
import dev.signalindustries.network.ProtocolPayload;
import dev.signalindustries.network.TerminalUpdatePayload;
import dev.signalindustries.registry.ModBlocks;
import dev.signalindustries.registry.ModMenus;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

public final class SignalIndustriesClient implements ClientModInitializer {
    /** The other tint index, 0, is the channel marker. */
    private static final int WATER_TINT = 1;

    @Override
    public void onInitializeClient() {
        // Items keep the untinted white marker, which is the channel of a newly placed device.
        ColorProviderRegistry.BLOCK.register(SignalIndustriesClient::color,
            ModBlocks.SIGNAL_TEST_BLOCK, ModBlocks.REDSTONE_OUTPUT, ModBlocks.LIGHT_SENSOR,
            ModBlocks.SOIL_MOISTURE_SENSOR, ModBlocks.TEMPERATURE_SENSOR, ModBlocks.FLUID_TANK, ModBlocks.WATER_PUMP);
        BlockRenderLayerMap.INSTANCE.putBlock(ModBlocks.FLUID_TANK, RenderType.translucent());
        MenuScreens.register(ModMenus.CONTROLLER, ControllerScreen::new);
        MenuScreens.register(ModMenus.TERMINAL, TerminalScreen::new);
        ClientPlayNetworking.registerGlobalReceiver(TerminalUpdatePayload.TYPE, (update, context) -> {
            // The player may have closed the screen while the update was on its way.
            if (context.player().containerMenu instanceof TerminalMenu menu && menu.containerId == update.containerId()) {
                menu.receive(update);
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(ProgramPayload.TYPE, (payload, context) -> {
            if (context.player().containerMenu instanceof ControllerMenu menu && menu.containerId == payload.containerId()) {
                menu.receive(payload.program());
            }
        });
        // Tells the server that this client has the mod.
        ClientConfigurationNetworking.registerGlobalReceiver(ProtocolPayload.TYPE, (payload, context) -> { });
    }

    private static int color(BlockState state, BlockAndTintGetter level, BlockPos pos, int tintIndex) {
        if (tintIndex == WATER_TINT) {
            // There is no position for the particles of some effects.
            return level == null || pos == null ? -1 : BiomeColors.getAverageWaterColor(level, pos);
        }
        return state.getValue(SignalDeviceBlock.CHANNEL).getTextureDiffuseColor();
    }
}
