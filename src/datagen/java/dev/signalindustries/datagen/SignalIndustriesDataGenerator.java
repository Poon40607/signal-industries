package dev.signalindustries.datagen;

import net.fabricmc.fabric.api.datagen.v1.DataGeneratorEntrypoint;
import net.fabricmc.fabric.api.datagen.v1.FabricDataGenerator;

/** Writes src/main/generated. Run with {@code gradlew runDatagen} after changing a provider. */
public final class SignalIndustriesDataGenerator implements DataGeneratorEntrypoint {
    @Override
    public void onInitializeDataGenerator(FabricDataGenerator generator) {
        FabricDataGenerator.Pack pack = generator.createPack();
        pack.addProvider(ModelGenerator::new);
        pack.addProvider(BlockLootGenerator::new);
        pack.addProvider(BlockTagGenerator::new);
        pack.addProvider(RecipeGenerator::new);
    }
}
