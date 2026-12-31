package dev.signalindustries.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.signalindustries.block.ControllerBlock;
import dev.signalindustries.core.plc.Program;
import dev.signalindustries.core.plc.ProgramError;
import dev.signalindustries.core.plc.ProgramException;
import dev.signalindustries.core.scada.Alarm;
import dev.signalindustries.core.scada.Status;
import dev.signalindustries.core.signal.LossReaction;
import dev.signalindustries.menu.ControllerMenu;
import dev.signalindustries.menu.TerminalMenu;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks what the game only reports as a log warning or a purple-and-black texture. Fabric API
 * has no client game tests for 1.21.1, so nothing else in the build would notice.
 */
class AssetFilesTest {
    private static final String NAMESPACE = "signal_industries:";
    private static final Set<String> VANILLA_TEXTURES = Set.of("minecraft:block/water_still");
    /** Vanilla models that bring the geometry, with the textures they need. */
    private static final Map<String, Set<String>> VANILLA_GEOMETRY = Map.of(
        "minecraft:block/cube_column", Set.of("#side", "#end"),
        "minecraft:block/orientable", Set.of("#front", "#side", "#top"));
    /** A placeholder in a translated text, such as %1$s. */
    private static final Pattern PLACEHOLDER = Pattern.compile("%\\d\\$s");
    private static final String ASSETS = "/assets/signal_industries/";

    /** Every block that has a block state file, so new blocks are covered automatically. */
    static List<String> blocks() throws IOException, URISyntaxException {
        URL folder = AssetFilesTest.class.getResource(ASSETS + "blockstates");
        try (Stream<Path> files = Files.list(Path.of(folder.toURI()))) {
            return files.map(file -> file.getFileName().toString().replace(".json", "")).sorted().toList();
        }
    }

    @ParameterizedTest
    @MethodSource("blocks")
    void everyModelIsCompleteAndHasItsTextures(String block) throws IOException {
        Set<String> models = new TreeSet<>();
        collectModels(readJson("blockstates/" + block + ".json"), models);
        assertFalse(models.isEmpty());
        models.add(NAMESPACE + "item/" + block);
        for (String model : models) {
            checkModel(model);
        }
    }

    /** Launchers only leave the icon out if they cannot find it. */
    @Test
    void theIconOfTheModIsASquare() throws IOException {
        String path;
        try (var in = new InputStreamReader(AssetFilesTest.class.getResourceAsStream("/fabric.mod.json"), StandardCharsets.UTF_8)) {
            path = JsonParser.parseReader(in).getAsJsonObject().get("icon").getAsString();
        }
        BufferedImage icon = ImageIO.read(AssetFilesTest.class.getResource("/" + path));
        assertEquals(256, icon.getWidth());
        assertEquals(256, icon.getHeight());
    }

    @ParameterizedTest
    @MethodSource("blocks")
    void everyBlockHasAName(String block) throws IOException {
        assertTrue(readJson("lang/en_us.json").has("block.signal_industries." + block));
    }

    @Test
    void everyLanguageTranslatesTheSameKeys() throws IOException {
        assertEquals(readJson("lang/en_us.json").keySet(), readJson("lang/th_th.json").keySet());
    }

    @ParameterizedTest
    @ValueSource(strings = {"en_us", "th_th"})
    void everyTranslationHasTheSamePlaceholders(String language) throws IOException {
        JsonObject english = readJson("lang/en_us.json");
        JsonObject translated = readJson("lang/" + language + ".json");
        for (String key : english.keySet()) {
            assertEquals(placeholders(english.get(key).getAsString()), placeholders(translated.get(key).getAsString()), key);
        }
    }

    @ParameterizedTest
    @EnumSource(ProgramError.Kind.class)
    void everyProgramErrorHasAText(ProgramError.Kind kind) throws IOException {
        assertTrue(readJson("lang/en_us.json").has("program_error.signal_industries." + kind.name().toLowerCase(Locale.ROOT)));
    }

    static Stream<String> namesInTheScreens() {
        return Stream.of(
            names("controller.status.", ControllerBlock.Status.values()),
            names("controller.refused.", ControllerMenu.Reply.INVALID, ControllerMenu.Reply.OUTDATED, ControllerMenu.Reply.TOO_FAST),
            names("terminal.status.", Status.values()),
            names("terminal.alarm.", Alarm.LOW, Alarm.HIGH, Alarm.STOPPED, Alarm.NO_SIGNAL, Alarm.NOT_CONNECTED, Alarm.FAILED),
            names("terminal.without_signal.", LossReaction.values()),
            names("terminal.refused.", TerminalMenu.Reply.INVALID, TerminalMenu.Reply.NOT_CONNECTED,
                TerminalMenu.Reply.CONNECTED, TerminalMenu.Reply.DASHBOARD_FULL, TerminalMenu.Reply.TOO_FAST,
                TerminalMenu.Reply.PROTECTED)
        ).flatMap(names -> names);
    }

    private static Stream<String> names(String prefix, Enum<?>... values) {
        return Stream.of(values).map(value -> prefix + value.name().toLowerCase(Locale.ROOT));
    }

    @ParameterizedTest
    @MethodSource("namesInTheScreens")
    void everyNameInTheScreensHasAText(String key) throws IOException {
        assertTrue(readJson("lang/en_us.json").has("screen.signal_industries." + key));
    }

    /** The first line of the text explains the example. */
    @ParameterizedTest
    @ValueSource(strings = {"en_us", "th_th"})
    void theExampleInTheEmptyEditorWorks(String language) throws IOException, ProgramException {
        String text = readJson("lang/" + language + ".json").get("screen.signal_industries.controller.example").getAsString();
        Program program = Program.compile(text.substring(text.indexOf('\n')));
        assertEquals(1, program.inputs().size());
        assertEquals(1, program.outputs().size());
    }

    private static Set<String> placeholders(String text) {
        return PLACEHOLDER.matcher(text).results().map(MatchResult::group).collect(Collectors.toCollection(TreeSet::new));
    }

    private static void collectModels(JsonElement element, Set<String> models) {
        if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(child -> collectModels(child, models));
        } else if (element.isJsonObject()) {
            element.getAsJsonObject().asMap().forEach((key, child) -> {
                if (key.equals("model")) {
                    models.add(child.getAsString());
                } else {
                    collectModels(child, models);
                }
            });
        }
    }

    private static void checkModel(String id) throws IOException {
        Map<String, String> textures = new HashMap<>();
        Set<String> used = new TreeSet<>();
        boolean hasElements = false;
        // Follow the parents up to the first vanilla model.
        for (String model = id; model.startsWith(NAMESPACE); ) {
            JsonObject json = readJson("models/" + model.substring(NAMESPACE.length()) + ".json");
            if (json.has("textures")) {
                json.getAsJsonObject("textures").asMap().forEach((key, value) -> textures.putIfAbsent(key, value.getAsString()));
            }
            if (!hasElements && json.has("elements")) {
                hasElements = true;
                for (JsonElement element : json.getAsJsonArray("elements")) {
                    element.getAsJsonObject().getAsJsonObject("faces").asMap().values()
                        .forEach(face -> used.add(face.getAsJsonObject().get("texture").getAsString()));
                }
            }
            model = json.has("parent") ? json.get("parent").getAsString() : "";
            if (!hasElements && VANILLA_GEOMETRY.containsKey(model)) {
                hasElements = true;
                used.addAll(VANILLA_GEOMETRY.get(model));
            }
        }
        assertTrue(hasElements, id + " has no geometry");

        used.addAll(textures.values());
        for (String texture : used) {
            String resolved = texture;
            while (resolved.startsWith("#")) {
                resolved = textures.get(resolved.substring(1));
                assertNotNull(resolved, id + " uses undefined texture " + texture);
            }
            if (VANILLA_TEXTURES.contains(resolved)) {
                continue;
            }
            assertTrue(resolved.startsWith(NAMESPACE), id + " uses unexpected texture " + resolved);
            String file = ASSETS + "textures/" + resolved.substring(NAMESPACE.length()) + ".png";
            assertNotNull(AssetFilesTest.class.getResource(file), id + " needs missing file " + file);
        }
    }

    private static JsonObject readJson(String path) throws IOException {
        URL url = AssetFilesTest.class.getResource(ASSETS + path);
        assertNotNull(url, "missing file " + ASSETS + path);
        try (var in = new InputStreamReader(url.openStream(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        }
    }
}
