package dev.marulabs.potsledge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.marulabs.potsledge.physics.PhysicsParams;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

// A key missing from the lang files is not an error to the game: it shows the key itself on the screen.
class LangTest {
    private static final String PREFIX = "screen.potsledge.";

    private static JsonObject lang(String name) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/potsledge/lang/" + name
                + ".json")))
                         .getAsJsonObject();
    }

    @Test
    void bothLanguagesHaveTheSameKeysAndPlaceholders() throws IOException {
        var ja = lang("ja_jp");
        var en = lang("en_us");
        assertEquals(en.keySet(), ja.keySet());
        for (String key : en.keySet()) {
            assertEquals(en.get(key)
                           .getAsString()
                           .split("%s", -1).length,
                         ja.get(key)
                           .getAsString()
                           .split("%s", -1).length,
                         key);
        }
    }

    @Test
    void everyTextOfTheScreensIsInTheLangFiles() throws IOException {
        var keys = new ArrayList<String>();
        for (var component : PhysicsParams.class.getRecordComponents()) {
            keys.add("param." + component.getName());
            keys.add("param." + component.getName() + ".tooltip");
        }
        for (var filter : BlockSurfaceCatalog.Filter.values()) {
            keys.add(filter.key());
        }
        for (var preset : BlockSurfaceCatalog.PRESETS) {
            keys.add(preset.key());
            keys.add(preset.key() + ".tooltip");
        }
        var literal = Pattern.compile("\"((?:tuning|block_surfaces|copy_json|options_button|param\\.default)[a-z_.]*)\"");
        try (var files = Files.walk(Path.of("src/client/java"))) {
            for (var file : files.filter(Files::isRegularFile)
                                 .toList()) {
                var found = literal.matcher(Files.readString(file));
                while (found.find()) {
                    if (!found.group(1)
                              .endsWith(".")) {
                        keys.add(found.group(1));
                    }
                }
            }
        }
        assertTrue(keys.contains("tuning.world.read_only") && keys.contains("block_surfaces.empty.no_mods"));
        var en = lang("en_us");
        for (String key : keys) {
            assertTrue(en.has(PREFIX + key), key);
        }
    }
}
