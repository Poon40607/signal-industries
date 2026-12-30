package dev.signalindustries.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Checks what the game only reports as a log warning or a purple-and-black texture. Fabric API
 * has no client game tests for 1.21.1, so nothing else in the build would notice.
 */
class AssetFilesTest {
    private static final String NAMESPACE = "signal_industries";
    private static final String ASSETS = "/assets/" + NAMESPACE + "/";

    @Test
    void everyBlockStateLeadsToExistingTextures() {
        Set<String> missing = new TreeSet<>();
        JsonObject variants = readJson(ASSETS + "blockstates/signal_test_block.json").getAsJsonObject("variants");
        assertEquals(16, variants.size(), "one variant per power level");

        for (JsonElement variant : variants.asMap().values()) {
            String model = variant.getAsJsonObject().get("model").getAsString();
            JsonObject textures = readJson(ASSETS + "models/" + localPath(model) + ".json").getAsJsonObject("textures");
            assertFalse(textures.isEmpty(), model + " has no textures");
            for (JsonElement texture : textures.asMap().values()) {
                String file = ASSETS + "textures/" + localPath(texture.getAsString()) + ".png";
                if (AssetFilesTest.class.getResource(file) == null) {
                    missing.add(file);
                }
            }
        }
        assertEquals(Set.of(), missing, "missing textures");
    }

    @Test
    void everyLanguageTranslatesTheSameKeys() {
        assertEquals(readJson(ASSETS + "lang/en_us.json").keySet(), readJson(ASSETS + "lang/th_th.json").keySet());
    }

    private static String localPath(String id) {
        String prefix = NAMESPACE + ":";
        assertEquals(prefix, id.substring(0, Math.min(prefix.length(), id.length())), "unexpected namespace in " + id);
        return id.substring(prefix.length());
    }

    private static JsonObject readJson(String path) {
        try (InputStream in = AssetFilesTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new AssertionError("Missing resource " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
