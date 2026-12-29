package dev.marulabs.potsledge.physics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.lang.reflect.RecordComponent;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

// How a world plays. The server owns it; the world's file, the config file and the packets all hold it as the
// same JSON. The params in OWN are each player's own, so they are neither read nor written here.
public record PhysicsRules(PhysicsParams params, Map<String, Surface> surfaces) {
    public static final PhysicsRules DEFAULT = new PhysicsRules(PhysicsParams.DEFAULT, Surface.DEFAULTS);
    public static final Set<String> OWN = Set.of("mouseSensitivity", "soundVolume");
    public static final String SURFACES = "blockSurfaces", VERSION = "schemaVersion";
    public static final int SCHEMA_VERSION = 10;
    // The schema version from which each parameter has meant what it means now. JSON older than that loses
    // only that parameter to its default; one not listed has kept its meaning since OLDEST_MEANING.
    private static final Map<String, Integer> MEANING_SINCE = Map.of("cursorPin",
                                                                     5,
                                                                     "cursorPinMoving",
                                                                     5,
                                                                     "cameraFollow",
                                                                     6,
                                                                     "tiltRock",
                                                                     7,
                                                                     "tiltRighting",
                                                                     7,
                                                                     "stoneFriction",
                                                                     8,
                                                                     "gripSpeed",
                                                                     8,
                                                                     "slimeBounce",
                                                                     10);
    private static final int OLDEST_MEANING = 4;
    // The ice rows every file older than version 9 was saved with, whether or not its player had touched them.
    private static final Map<String, Surface> ICE_BEFORE_9 = Map.of("minecraft:ice",
                                                                    new Surface(.03, 2),
                                                                    "minecraft:packed_ice",
                                                                    new Surface(.015, 1));
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
                                                      .create();

    // Throws a RuntimeException if raw is not a JSON object.
    public static PhysicsRules parse(String raw) {
        return parse(JsonParser.parseString(raw)
                               .getAsJsonObject());
    }

    public static PhysicsRules parse(JsonObject tree) {
        int version = version(tree);
        var params = readParams(PhysicsParams.DEFAULT, tree, version);
        if (!(tree.get(SURFACES) instanceof JsonObject table)) {
            return new PhysicsRules(params, Surface.DEFAULTS);
        }
        var surfaces = new TreeMap<String, Surface>();
        readSurfaces(surfaces, table, params, version);
        return new PhysicsRules(params, Map.copyOf(surfaces));
    }

    // A patch has the shape of the rules' own JSON with only what changes: null puts a value, a block's row or
    // the whole table back to its default.
    public PhysicsRules patched(JsonObject patch) {
        int version = version(patch);
        var next = readParams(params, patch, version);
        var table = patch.get(SURFACES);
        if (table instanceof JsonNull) {
            return new PhysicsRules(next, Surface.DEFAULTS);
        }
        if (!(table instanceof JsonObject rows)) {
            return new PhysicsRules(next, surfaces);
        }
        var merged = new TreeMap<>(surfaces);
        readSurfaces(merged, rows, next, version);
        return new PhysicsRules(next, Map.copyOf(merged));
    }

    public JsonObject toTree() {
        var tree = GSON.toJsonTree(params)
                       .getAsJsonObject();
        OWN.forEach(tree::remove);
        tree.add(SURFACES, GSON.toJsonTree(new TreeMap<>(surfaces)));
        tree.addProperty(VERSION, SCHEMA_VERSION);
        return tree;
    }

    public static String pretty(JsonObject tree) {
        return GSON.toJson(tree);
    }

    public static int version(JsonObject tree) {
        return isNumber(tree.get(VERSION)) ? tree.get(VERSION)
                                                 .getAsInt()
                : 1;
    }

    private static PhysicsParams readParams(PhysicsParams base, JsonObject tree, int version) {
        for (RecordComponent component : PhysicsParams.class.getRecordComponents()) {
            String name = component.getName();
            var value = tree.get(name);
            if (OWN.contains(name) || version < MEANING_SINCE.getOrDefault(name, OLDEST_MEANING)) {
                continue;
            }
            if (value instanceof JsonNull) {
                base = base.with(name, PhysicsParams.DEFAULT.get(name));
            } else if (isNumber(value)) {
                base = base.with(name, value.getAsDouble());
            }
        }
        return base.sanitized();
    }

    // A row missing one of its numbers takes the global value; a row that is neither null nor an object is skipped.
    private static void readSurfaces(Map<String, Surface> into, JsonObject table, PhysicsParams fallback, int version) {
        for (var entry : table.entrySet()) {
            String id = entry.getKey();
            if (entry.getValue() instanceof JsonNull) {
                var original = Surface.DEFAULTS.get(id);
                if (original == null) {
                    into.remove(id);
                } else {
                    into.put(id, original);
                }
            }
            if (!(entry.getValue() instanceof JsonObject row)) {
                continue;
            }
            double friction = isNumber(row.get("friction")) ? row.get("friction")
                                                                 .getAsDouble()
                    : fallback.stoneFriction();
            double grip = isNumber(row.get("gripSpeed")) ? row.get("gripSpeed")
                                                              .getAsDouble()
                    : fallback.gripSpeed();
            var surface = new Surface(friction, grip).sanitized();
            if (version < 9 && surface.equals(ICE_BEFORE_9.get(id))) {
                surface = Surface.DEFAULTS.get(id);
            }
            into.put(id, surface);
        }
    }

    public static boolean isNumber(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive()
                                                                      .isNumber();
    }
}
