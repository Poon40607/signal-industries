package dev.signalindustries.registry;

import com.mojang.serialization.Codec;
import dev.signalindustries.SignalIndustries;
import dev.signalindustries.core.plc.Program;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;

/** Data that items carry. The ids are stored in saved worlds, so do not rename them. */
public final class ModComponents {
    /** The program of a controller that was broken. Creative players can send any item, so its length is limited. */
    public static final DataComponentType<String> PROGRAM = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE, SignalIndustries.id("program"),
        DataComponentType.<String>builder()
            .persistent(Codec.string(0, Program.MAX_LENGTH))
            .networkSynchronized(ByteBufCodecs.stringUtf8(Program.MAX_LENGTH))
            .build());

    private ModComponents() {
    }

    /** Loads this class, which registers the components above. */
    public static void initialize() {
    }
}
