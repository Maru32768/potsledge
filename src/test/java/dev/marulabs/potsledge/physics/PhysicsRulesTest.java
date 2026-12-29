package dev.marulabs.potsledge.physics;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsRulesTest {
    private static Set<String> worldParameters() {
        var names = new HashSet<String>();
        for (var component : PhysicsParams.class.getRecordComponents()) {
            names.add(component.getName());
        }
        assertTrue(names.containsAll(PhysicsRules.OWN));
        names.removeAll(PhysicsRules.OWN);
        return names;
    }

    @Test
    void theWorldStoresExactlyTheSharedParametersAndMetadata() {
        var expected = worldParameters();
        expected.add("schemaVersion");
        expected.add("blockSurfaces");
        assertEquals(expected,
                     PhysicsRules.DEFAULT.toTree()
                                         .keySet());
    }

    @Test
    void slimeBounceStartsAtVersionTenAndRoundTripsAsAWorldSetting() {
        var old = PhysicsRules.parse("{\"schemaVersion\":9,\"slimeBounce\":0,\"gravity\":30}");
        assertEquals(.8,
                     old.params()
                        .slimeBounce());
        assertEquals(30,
                     old.params()
                        .gravity());
        var tuned = PhysicsRules.parse("{\"schemaVersion\":10,\"slimeBounce\":0.45}");
        assertEquals(.45,
                     tuned.params()
                          .slimeBounce());
        assertEquals(tuned, PhysicsRules.parse(tuned.toTree()));
    }

    @Test
    void patchesCannotChangePersonalSettings() {
        for (String name : PhysicsRules.OWN) {
            var patch = new JsonObject();
            patch.addProperty(PhysicsRules.VERSION, PhysicsRules.SCHEMA_VERSION);
            double value = PhysicsParams.DEFAULT.get(name) == PhysicsParams.min(name) ? PhysicsParams.max(name)
                    : PhysicsParams.min(name);
            patch.addProperty(name, value);
            assertEquals(PhysicsRules.DEFAULT, PhysicsRules.DEFAULT.patched(patch), name);

            var personalized = new PhysicsRules(PhysicsParams.DEFAULT.with(name, value), Surface.DEFAULTS);
            patch.add(name, null);
            assertEquals(personalized, personalized.patched(patch), name);
        }
    }

    @Test
    void meaningChangesReferToSharedParametersAndReleasedVersions() throws ReflectiveOperationException {
        var field = PhysicsRules.class.getDeclaredField("MEANING_SINCE");
        field.setAccessible(true);
        var changes = (Map<?, ?>) field.get(null);
        var names = worldParameters();
        for (var entry : changes.entrySet()) {
            String name = (String) entry.getKey();
            int version = (Integer) entry.getValue();
            assertTrue(names.contains(name), name);
            assertTrue(version >= 1 && version <= PhysicsRules.SCHEMA_VERSION, entry.toString());
        }
    }

    @Test
    void roundTripsModdedAndVanillaBlockSurfacesThroughJson() {
        var table = new TreeMap<>(Surface.DEFAULTS);
        table.put("create:brass_block", new Surface(1.35, 9.5));
        table.put("minecraft:stone", new Surface(0.25, 3.0));

        String json = PhysicsRules.pretty(new PhysicsRules(PhysicsParams.DEFAULT, table).toTree());
        var parsed = PhysicsRules.parse(json);

        assertEquals(PhysicsParams.DEFAULT, parsed.params());
        assertEquals(table, parsed.surfaces());
    }

    @Test
    void parseJsonHandlesPartialRowsInvalidRowsAndMissingTable() {
        var missingTable = PhysicsRules.parse("{\"schemaVersion\":8,\"stoneFriction\":0.6,\"gripSpeed\":5.0}");
        assertEquals(Surface.DEFAULTS, missingTable.surfaces());

        String partial = """
                {
                  "schemaVersion": 8,
                  "stoneFriction": 0.6,
                  "gripSpeed": 5.0,
                  "blockSurfaces": {
                    "mymod:only_friction": { "friction": 0.15 },
                    "mymod:only_grip": { "gripSpeed": 12.0 },
                    "mymod:clamped": { "friction": 99.0, "gripSpeed": -4.0 },
                    "mymod:bad_row": "ignored"
                  }
                }
                """;
        var parsed = PhysicsRules.parse(partial);
        assertEquals(new Surface(0.15, 5.0),
                     parsed.surfaces()
                           .get("mymod:only_friction"));
        assertEquals(new Surface(0.6, 12.0),
                     parsed.surfaces()
                           .get("mymod:only_grip"));
        assertEquals(new Surface(PhysicsParams.max("stoneFriction"), PhysicsParams.min("gripSpeed")),
                     parsed.surfaces()
                           .get("mymod:clamped"));
        assertFalse(parsed.surfaces()
                          .containsKey("mymod:bad_row"));
    }

    @Test
    void aFileFromBeforeThePotGripResetsTheTerrainFrictionAndGripSpeed() {
        var parsed = PhysicsRules.parse("{\"schemaVersion\":7,\"stoneFriction\":0.8,\"gripSpeed\":5.0}");
        assertEquals(PhysicsParams.DEFAULT.stoneFriction(),
                     parsed.params()
                           .stoneFriction());
        assertEquals(PhysicsParams.DEFAULT.potGrip(),
                     parsed.params()
                           .potGrip());
        assertEquals(PhysicsParams.DEFAULT.gripSpeed(),
                     parsed.params()
                           .gripSpeed());
    }

    @Test
    void anOldFileTakesTheNewIceOnlyWhereItHeldTheOldDefault() {
        String rows = """
                "blockSurfaces": {
                  "minecraft:ice": { "friction": 0.03, "gripSpeed": 2.0 },
                  "minecraft:packed_ice": { "friction": 0.02, "gripSpeed": 1.0 },
                  "minecraft:glass": { "friction": 0.03, "gripSpeed": 2.0 }
                }}""";
        var old = PhysicsRules.parse("{\"schemaVersion\":8," + rows)
                              .surfaces();
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"), old.get("minecraft:ice"));
        assertEquals(new Surface(0.02, 1), old.get("minecraft:packed_ice"));
        assertEquals(new Surface(0.03, 2), old.get("minecraft:glass"));

        var current = PhysicsRules.parse("{\"schemaVersion\":9," + rows)
                                  .surfaces();
        assertEquals(new Surface(0.03, 2), current.get("minecraft:ice"));
    }

    private static PhysicsRules patch(PhysicsRules rules, String patch) {
        return rules.patched(JsonParser.parseString(patch)
                                       .getAsJsonObject());
    }

    @Test
    void aPatchChangesOnlyWhatItNamesAndNullPutsTheDefaultBack() {
        var rules = patch(PhysicsRules.DEFAULT, """
                {"schemaVersion":9,"gravity":30,"swingForce":400,"blockSurfaces":{
                  "mymod:rubber":{"friction":1.6,"gripSpeed":10},"minecraft:ice":{"friction":0.5,"gripSpeed":4}}}""");
        assertEquals(PhysicsParams.DEFAULT.with("gravity", 30)
                                          .with("swingForce", 400),
                     rules.params());
        assertEquals(new Surface(1.6, 10),
                     rules.surfaces()
                          .get("mymod:rubber"));
        assertEquals(new Surface(.5, 4),
                     rules.surfaces()
                          .get("minecraft:ice"));
        assertEquals(Surface.DEFAULTS.get("minecraft:blue_ice"),
                     rules.surfaces()
                          .get("minecraft:blue_ice"));

        var partlyBack = patch(rules, """
                {"schemaVersion":9,"gravity":null,"blockSurfaces":{"mymod:rubber":null,"minecraft:ice":null}}""");
        assertEquals(PhysicsParams.DEFAULT.with("swingForce", 400), partlyBack.params());
        assertEquals(Surface.DEFAULTS, partlyBack.surfaces());

        assertEquals(Surface.DEFAULTS, patch(rules, "{\"schemaVersion\":9,\"blockSurfaces\":null}").surfaces());
        assertEquals(rules, patch(rules, "{}"));
    }

    @Test
    void aPatchIsClampedAndCannotCarryAMouseSensitivity() {
        var rules = patch(PhysicsRules.DEFAULT,
                          "{\"schemaVersion\":9,\"gravity\":1e999,\"bodyMass\":-5,\"mouseSensitivity\":4,\"unknown\":1,\"airDrag\":\"x\"}");
        assertEquals(PhysicsParams.DEFAULT.with("bodyMass", PhysicsParams.min("bodyMass")), rules.params());
        assertFalse(rules.toTree()
                         .has("mouseSensitivity"));
    }
}
