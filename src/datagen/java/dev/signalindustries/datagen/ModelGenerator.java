package dev.signalindustries.datagen;

import static net.minecraft.data.models.blockstates.VariantProperties.Rotation.R180;
import static net.minecraft.data.models.blockstates.VariantProperties.Rotation.R270;
import static net.minecraft.data.models.blockstates.VariantProperties.Rotation.R90;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.signalindustries.SignalIndustries;
import dev.signalindustries.block.ControllerBlock;
import dev.signalindustries.block.LevelDeviceBlock;
import dev.signalindustries.block.SignalCableBlock;
import dev.signalindustries.block.TerminalBlock;
import dev.signalindustries.block.WaterPumpBlock;
import dev.signalindustries.core.signal.AnalogSignal;
import dev.signalindustries.registry.ModBlocks;
import java.util.Optional;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricModelProvider;
import net.minecraft.core.Direction;
import net.minecraft.data.models.BlockModelGenerators;
import net.minecraft.data.models.ItemModelGenerators;
import net.minecraft.data.models.blockstates.Condition;
import net.minecraft.data.models.blockstates.MultiPartGenerator;
import net.minecraft.data.models.blockstates.MultiVariantGenerator;
import net.minecraft.data.models.blockstates.PropertyDispatch;
import net.minecraft.data.models.blockstates.Variant;
import net.minecraft.data.models.blockstates.VariantProperties;
import net.minecraft.data.models.model.ModelTemplate;
import net.minecraft.data.models.model.ModelTemplates;
import net.minecraft.data.models.model.TextureMapping;
import net.minecraft.data.models.model.TextureSlot;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

final class ModelGenerator extends FabricModelProvider {
    private static final String WATER_TEXTURE = "minecraft:block/water_still";
    private static final ModelTemplate DEVICE = new ModelTemplate(
        Optional.of(SignalIndustries.id("block/signal_device")), Optional.empty(), TextureSlot.SIDE, TextureSlot.END);

    private static final ModelTemplate PUMP = new ModelTemplate(
        Optional.of(SignalIndustries.id("block/pump")), Optional.empty(), TextureSlot.SIDE, TextureSlot.FRONT, TextureSlot.BACK);

    ModelGenerator(FabricDataOutput output) {
        super(output);
    }

    @Override
    public void generateBlockStateModels(BlockModelGenerators generators) {
        createCable(generators, ModBlocks.SIGNAL_CABLE);
        createDevice(generators, ModBlocks.SIGNAL_TEST_BLOCK);
        createDevice(generators, ModBlocks.REDSTONE_OUTPUT);
        createDevice(generators, ModBlocks.LIGHT_SENSOR);
        createDevice(generators, ModBlocks.SOIL_MOISTURE_SENSOR);
        createDevice(generators, ModBlocks.TEMPERATURE_SENSOR);
        createTank(generators, ModBlocks.FLUID_TANK);
        createPump(generators, ModBlocks.WATER_PUMP);
        createController(generators, ModBlocks.PROGRAMMABLE_CONTROLLER);
        createTerminal(generators, ModBlocks.SCADA_TERMINAL);
    }

    private static void createCable(BlockModelGenerators generators, Block block) {
        ResourceLocation arm = model(block, "_arm");
        generators.blockStateOutput.accept(MultiPartGenerator.multiPart(block)
            .with(Variant.variant().with(VariantProperties.MODEL, model(block, "_core")))
            .with(when(SignalCableBlock.NORTH), Variant.variant().with(VariantProperties.MODEL, arm))
            .with(when(SignalCableBlock.EAST), Variant.variant().with(VariantProperties.MODEL, arm).with(VariantProperties.Y_ROT, R90))
            .with(when(SignalCableBlock.SOUTH), Variant.variant().with(VariantProperties.MODEL, arm).with(VariantProperties.Y_ROT, R180))
            .with(when(SignalCableBlock.WEST), Variant.variant().with(VariantProperties.MODEL, arm).with(VariantProperties.Y_ROT, R270))
            .with(when(SignalCableBlock.UP), Variant.variant().with(VariantProperties.MODEL, arm).with(VariantProperties.X_ROT, R270))
            .with(when(SignalCableBlock.DOWN), Variant.variant().with(VariantProperties.MODEL, arm).with(VariantProperties.X_ROT, R90)));
        generators.delegateItemModel(block, model(block, "_inventory"));
    }

    private static Condition when(BooleanProperty side) {
        return Condition.condition().term(side, true);
    }

    /** One model per power level. The channel is shown by tinting, so it needs no models. */
    private static void createDevice(BlockModelGenerators generators, Block block) {
        generators.blockStateOutput.accept(MultiVariantGenerator.multiVariant(block)
            .with(PropertyDispatch.property(LevelDeviceBlock.POWER).generate(power -> {
                TextureMapping textures = new TextureMapping()
                    .put(TextureSlot.SIDE, model(block, "_side_" + power))
                    .put(TextureSlot.END, model(block, "_end"));
                return Variant.variant().with(VariantProperties.MODEL,
                    DEVICE.create(model(block, "_" + power), textures, generators.modelOutput));
            })));
        generators.delegateItemModel(block, model(block, "_0"));
    }

    /** A casing with windows, and behind them one water model for each display level above 0. */
    private static void createTank(BlockModelGenerators generators, Block block) {
        TextureMapping textures = new TextureMapping()
            .put(TextureSlot.SIDE, model(block, "_side"))
            .put(TextureSlot.END, model(block, "_end"));
        ResourceLocation casing = DEVICE.create(block, textures, generators.modelOutput);
        MultiPartGenerator states = MultiPartGenerator.multiPart(block)
            .with(Variant.variant().with(VariantProperties.MODEL, casing));
        for (int level = 1; level <= AnalogSignal.MAX_REDSTONE; level++) {
            ResourceLocation water = model(block, "_water_" + level);
            // The window reaches from height 2 to 13.
            JsonObject json = waterModel(2 + 11.0F * level / AnalogSignal.MAX_REDSTONE);
            generators.modelOutput.accept(water, () -> json);
            states.with(Condition.condition().term(LevelDeviceBlock.POWER, level),
                Variant.variant().with(VariantProperties.MODEL, water));
        }
        generators.blockStateOutput.accept(states);
        generators.delegateItemModel(block, casing);
    }

    private static JsonObject waterModel(float height) {
        JsonObject textures = new JsonObject();
        textures.addProperty("particle", WATER_TEXTURE);
        textures.addProperty("water", WATER_TEXTURE);
        JsonObject faces = new JsonObject();
        for (Direction side : Direction.values()) {
            if (side != Direction.DOWN) {
                JsonObject face = new JsonObject();
                face.addProperty("texture", "#water");
                // Tinted by SignalIndustriesClient.
                face.addProperty("tintindex", 1);
                faces.add(side.getName(), face);
            }
        }
        JsonObject element = new JsonObject();
        element.add("from", jsonArray(1, 1, 1));
        element.add("to", jsonArray(15, height, 15));
        element.add("faces", faces);
        JsonArray elements = new JsonArray();
        elements.add(element);
        JsonObject model = new JsonObject();
        model.add("textures", textures);
        model.add("elements", elements);
        return model;
    }

    private static JsonArray jsonArray(float... values) {
        JsonArray array = new JsonArray();
        for (float value : values) {
            array.add(value);
        }
        return array;
    }

    private static void createPump(BlockModelGenerators generators, Block block) {
        generators.blockStateOutput.accept(MultiVariantGenerator.multiVariant(block)
            .with(PropertyDispatch.property(WaterPumpBlock.RUNNING).generate(running -> {
                String suffix = running ? "_running" : "";
                TextureMapping textures = new TextureMapping()
                    .put(TextureSlot.SIDE, model(block, "_side" + suffix))
                    .put(TextureSlot.FRONT, model(block, "_front"))
                    .put(TextureSlot.BACK, model(block, "_back"));
                return Variant.variant().with(VariantProperties.MODEL,
                    PUMP.create(model(block, suffix), textures, generators.modelOutput));
            }))
            .with(BlockModelGenerators.createFacingDispatch()));
        generators.delegateItemModel(block, model(block, ""));
    }

    /** One model for each state of the lamp. */
    private static void createController(BlockModelGenerators generators, Block block) {
        generators.blockStateOutput.accept(MultiVariantGenerator.multiVariant(block)
            .with(PropertyDispatch.property(ControllerBlock.STATUS).generate(status -> {
                String suffix = "_" + status.getSerializedName();
                TextureMapping textures = new TextureMapping()
                    .put(TextureSlot.SIDE, model(block, "_side" + suffix))
                    .put(TextureSlot.END, model(block, "_end"));
                return Variant.variant().with(VariantProperties.MODEL,
                    ModelTemplates.CUBE_COLUMN.create(model(block, suffix), textures, generators.modelOutput));
            })));
        generators.delegateItemModel(block, model(block, "_" + ControllerBlock.Status.EMPTY.getSerializedName()));
    }

    private static void createTerminal(BlockModelGenerators generators, Block block) {
        generators.blockStateOutput.accept(MultiVariantGenerator.multiVariant(block)
            .with(PropertyDispatch.property(TerminalBlock.ALARM).generate(alarm -> {
                String suffix = alarm ? "_alarm" : "";
                TextureMapping textures = new TextureMapping()
                    .put(TextureSlot.FRONT, model(block, "_front" + suffix))
                    .put(TextureSlot.SIDE, model(block, "_side"))
                    .put(TextureSlot.TOP, model(block, "_end"));
                return Variant.variant().with(VariantProperties.MODEL,
                    ModelTemplates.CUBE_ORIENTABLE.create(model(block, suffix), textures, generators.modelOutput));
            }))
            .with(BlockModelGenerators.createHorizontalFacingDispatch()));
        generators.delegateItemModel(block, model(block, ""));
    }

    /** Block models and block textures are both named {@code block/<id><suffix>}. */
    private static ResourceLocation model(Block block, String suffix) {
        return TextureMapping.getBlockTexture(block, suffix);
    }

    @Override
    public void generateItemModels(ItemModelGenerators generators) {
    }
}
