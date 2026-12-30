package dev.signalindustries.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks what the game only reports as a log warning or a purple-and-black texture. Fabric API
 * has no client game tests for 1.21.1, so nothing else in the build would notice.
 */
class AssetFilesTest {
    private static final String NAMESPACE = "signal_industries:";
    private static final Set<String> VANILLA_TEXTURES = Set.of("minecraft:block/water_still");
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

    @ParameterizedTest
    @MethodSource("blocks")
    void everyBlockHasAName(String block) throws IOException {
        assertTrue(readJson("lang/en_us.json").has("block.signal_industries." + block));
    }

    @Test
    void everyLanguageTranslatesTheSameKeys() throws IOException {
        assertEquals(readJson("lang/en_us.json").keySet(), readJson("lang/th_th.json").keySet());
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
