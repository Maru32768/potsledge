package dev.marulabs.potsledge.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.marulabs.potsledge.physics.PhysicsParams;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
    void everyReferencedTranslationIsInBothLanguages() throws IOException {
        var keys = new HashSet<String>();
        for (var component : PhysicsParams.class.getRecordComponents()) {
            keys.add(PREFIX + "param." + component.getName());
            keys.add(PREFIX + "param." + component.getName() + ".tooltip");
        }
        for (var filter : BlockSurfaceCatalog.Filter.values()) {
            keys.add(PREFIX + filter.key());
        }
        for (var preset : BlockSurfaceCatalog.PRESETS) {
            keys.add(PREFIX + preset.key());
            keys.add(PREFIX + preset.key() + ".tooltip");
        }
        var literal = Pattern.compile("\"([a-z_]+(?:\\.[a-z_]+)*\\.potsledge(?:\\.[\\w.-]*[\\w-])?)\"");
        var screen = Pattern.compile("\"((?:tuning|block_surfaces|copy_json|options_button|param\\.default)[\\w.]*)\"");
        var binding = Pattern.compile("\\bregister\\s*\\(\\s*\"([\\w.-]+)\"");
        var registration = Pattern.compile("Registry\\.register\\s*\\(\\s*BuiltInRegistries\\.(ENTITY_TYPE|ITEM)\\s*,\\s*id\\s*\\(\\s*\"([\\w.-]+)\"");
        for (String sourceSet : List.of("main", "client")) {
            try (var files = Files.walk(Path.of("src", sourceSet, "java"))) {
                for (var file : files.filter(path -> path.toString()
                                                         .endsWith(".java"))
                                     .toList()) {
                    String source = Files.readString(file);
                    literal.matcher(source)
                           .results()
                           .forEach(match -> keys.add(match.group(1)));
                    screen.matcher(source)
                          .results()
                          .map(match -> match.group(1))
                          .filter(key -> !key.endsWith("."))
                          .forEach(key -> keys.add(PREFIX + key));
                    if (source.contains("\"key.potsledge.\"")) {
                        binding.matcher(source)
                               .results()
                               .forEach(match -> keys.add("key.potsledge." + match.group(1)));
                    }
                    registration.matcher(source)
                                .results()
                                .forEach(match -> {
                                    String kind = match.group(1)
                                                       .equals("ENTITY_TYPE") ? "entity" : "item";
                                    keys.add(kind + ".potsledge." + match.group(2));
                                });
                }
            }
        }
        assertTrue(keys.containsAll(Set.of("screen.potsledge.tuning.world.read_only",
                                           "screen.potsledge.block_surfaces.empty.no_mods",
                                           "entity.potsledge.pot",
                                           "item.potsledge.pot",
                                           "item.potsledge.sledgehammer",
                                           "key.categories.potsledge",
                                           "key.potsledge.open_tuning",
                                           "message.potsledge.dismount",
                                           "item.potsledge.pot.decoration")));
        for (String language : List.of("en_us", "ja_jp")) {
            var missing = new HashSet<>(keys);
            missing.removeAll(lang(language).keySet());
            assertTrue(missing.isEmpty(), language + ": " + missing);
        }
    }

    @Test
    void physicsSpecNamesExistingTestMethods() throws IOException, ClassNotFoundException {
        var codeSpan = Pattern.compile("`([^`]+)`");
        var reference = Pattern.compile("(AcceptanceTest|HammerPhysicsTest)(?:[.#](\\w+)(\\(\\))?)?");
        var checked = new HashSet<String>();
        var methods = new HashSet<String>();
        for (String line : Files.readAllLines(Path.of("docs/physics-spec.md"))) {
            var spans = codeSpan.matcher(line);
            while (spans.find()) {
                String span = spans.group(1);
                if ((!span.contains("AcceptanceTest") && !span.contains("HammerPhysicsTest"))
                        || span.endsWith(".java")) {
                    continue;
                }
                var match = reference.matcher(span);
                assertTrue(match.matches(), "malformed test reference: " + span);
                String member = match.group(2);
                if (member == null) {
                    continue;
                }
                String test = match.group(1);
                var type = Class.forName("dev.marulabs.potsledge.physics." + test);
                if (Character.isUpperCase(member.charAt(0))) {
                    assertNull(match.group(3), "field reference has parentheses: " + span);
                    assertTrue(Arrays.stream(type.getDeclaredFields())
                                     .anyMatch(f -> f.getName()
                                                     .equals(member)),
                               test + "." + member);
                } else {
                    assertTrue(Arrays.stream(type.getDeclaredMethods())
                                     .anyMatch(m -> m.isAnnotationPresent(Test.class) && m.getName()
                                                                                          .equals(member)),
                               test + "." + member);
                    checked.add(test);
                    methods.add(test + "." + member);
                }
            }
        }
        assertEquals(Set.of("AcceptanceTest", "HammerPhysicsTest"), checked);
        assertTrue(methods.size() >= 30, "expected spec to reference acceptance methods, found " + methods.size());
    }
}
