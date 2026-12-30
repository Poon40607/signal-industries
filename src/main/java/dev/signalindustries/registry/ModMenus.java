package dev.signalindustries.registry;

import dev.signalindustries.SignalIndustries;
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.menu.TerminalMenu;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;

/** Menu registrations. The client connects each of them with a screen. */
public final class ModMenus {
    public static final MenuType<ControllerMenu> CONTROLLER = Registry.register(
        BuiltInRegistries.MENU, SignalIndustries.id("programmable_controller"),
        new ExtendedScreenHandlerType<>(ControllerMenu::new, ControllerMenu.Opening.CODEC));
    public static final MenuType<TerminalMenu> TERMINAL = Registry.register(
        BuiltInRegistries.MENU, SignalIndustries.id("scada_terminal"),
        new MenuType<>(TerminalMenu::new, FeatureFlags.VANILLA_SET));

    private ModMenus() {
    }

    /** Loads this class, which registers the menus above. */
    public static void initialize() {
    }
}
