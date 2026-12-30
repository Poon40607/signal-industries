package dev.signalindustries.registry;

import dev.signalindustries.SignalIndustries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/** Block tags of this mod. Data packs can extend them. */
public final class ModTags {
    /** Blocks that warm a temperature sensor touching them. Blocks that can be lit count only while lit. */
    public static final TagKey<Block> HEAT_SOURCES = create("heat_sources");
    /** Blocks that cool a temperature sensor touching them. */
    public static final TagKey<Block> COLD_SOURCES = create("cold_sources");

    private ModTags() {
    }

    private static TagKey<Block> create(String name) {
        return TagKey.create(Registries.BLOCK, SignalIndustries.id(name));
    }
}
