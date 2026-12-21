package dev.marulabs.gettingoverit.client;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.marulabs.gettingoverit.WorldRules;
import dev.marulabs.gettingoverit.physics.PhysicsParams;
import dev.marulabs.gettingoverit.physics.PhysicsRules;
import dev.marulabs.gettingoverit.physics.Surface;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;

// The settings this client plays by: its own mouse sensitivity, and the rules of the server it is on. An
// edit to the rules takes effect here at once and goes to the server with the next save(); the server's
// answer to it then stands, whether it took the edit or not.
public final class PhysicsConfigStore {
    static BiConsumer<Integer, String> patchSender = (id, patch) -> {};

    private static JsonObject config = blank();
    private static PhysicsRules offline = PhysicsRules.DEFAULT, server = offline;
    // Patches the server has not answered yet, by id. They stay on top of whatever it says until then, so that a
    // word it sent before one reached it does not undo that one here.
    private static final TreeMap<Integer, JsonObject> sent = new TreeMap<>();
    private static int lastId;
    private static JsonObject pending = blank();
    private static boolean canEdit;
    private static double sensitivity = PhysicsParams.DEFAULT.mouseSensitivity();
    private static boolean sensitivityChanged;
    private static int revision;
    private static PhysicsParams current = PhysicsParams.DEFAULT;
    private static Map<String, Surface> surfaces = Surface.DEFAULTS;

    private PhysicsConfigStore() {}

    private static JsonObject blank() {
        var tree = new JsonObject();
        tree.addProperty(PhysicsRules.VERSION, PhysicsRules.SCHEMA_VERSION);
        return tree;
    }

    public static PhysicsParams current() {
        return current;
    }

    public static Map<String, Surface> surfaces() {
        return surfaces;
    }

    public static boolean canEdit() {
        return canEdit;
    }

    // Goes up whenever the server's word may have changed what the screens show.
    static int revision() {
        return revision;
    }

    public static void load() {
        var file = WorldRules.configFile();
        if (Files.isRegularFile(file)) {
            try {
                readConfig(Files.readString(file));
            } catch (IOException | RuntimeException ignored) {
                readConfig(blank().toString());
            }
        }
        leave();
    }

    static void readConfig(String raw) {
        var tree = JsonParser.parseString(raw).getAsJsonObject();
        offline = PhysicsRules.parse(tree);
        var own = tree.get(PhysicsRules.SENSITIVITY);
        sensitivity = clampSensitivity(PhysicsRules.isNumber(own)
                ? own.getAsDouble() : PhysicsParams.DEFAULT.mouseSensitivity());
        sensitivityChanged = false;
        config = PhysicsRules.version(tree) < PhysicsRules.SCHEMA_VERSION ? offline.toTree() : tree;
    }

    // The rest of the file is what a world without settings of its own starts from, so it stays as it was.
    static String configJson() {
        config.addProperty(PhysicsRules.SENSITIVITY, sensitivity);
        return PhysicsRules.pretty(config);
    }

    private static double clampSensitivity(double value) {
        return PhysicsParams.DEFAULT.with(PhysicsRules.SENSITIVITY, value).sanitized().mouseSensitivity();
    }

    static void receive(int answered, boolean allowed, String rules) {
        try {
            server = PhysicsRules.parse(rules);
        } catch (RuntimeException ignored) {
            return;
        }
        canEdit = allowed;
        sent.headMap(answered, true).clear();
        if (!allowed) {
            sent.clear();
            pending = blank();
        }
        refresh();
    }

    // Off a server, or on one that never sends its rules, the config file's stand.
    static void leave() {
        server = offline;
        canEdit = false;
        sent.clear();
        pending = blank();
        refresh();
    }

    private static void refresh() {
        revision++;
        apply();
    }

    private static void apply() {
        var rules = server;
        for (var patch : sent.values()) rules = rules.patched(patch);
        rules = rules.patched(pending);
        current = rules.params().with(PhysicsRules.SENSITIVITY, sensitivity);
        surfaces = rules.surfaces();
    }

    public static void update(String name, double value) {
        if (name.equals(PhysicsRules.SENSITIVITY)) {
            sensitivity = clampSensitivity(value);
            sensitivityChanged = true;
        } else if (canEdit) {
            pending.addProperty(name, value);
        }
        apply();
    }

    public static void updateSurface(String blockId, Surface surface) {
        var row = new JsonObject();
        row.add("friction", new JsonPrimitive(surface.friction()));
        row.add("gripSpeed", new JsonPrimitive(surface.gripSpeed()));
        editRow(blockId, row);
    }

    public static void resetSurface(String blockId) {
        editRow(blockId, null);
    }

    private static void editRow(String blockId, JsonObject row) {
        if (!canEdit) return;
        if (!(pending.get(PhysicsRules.SURFACES) instanceof JsonObject)) pending.add(PhysicsRules.SURFACES, new JsonObject());
        pending.getAsJsonObject(PhysicsRules.SURFACES).add(blockId, row);
        apply();
    }

    // Sent at once: one patch cannot both reset the table and hold rows edited after it.
    public static void resetSurfaces() {
        if (!canEdit) return;
        pending.add(PhysicsRules.SURFACES, JsonNull.INSTANCE);
        apply();
        save();
    }

    // Resetting the physics tuning screen keeps per-block overrides intact; BlockSurfaceScreen resets them separately.
    public static void reset() {
        for (RecordComponent component : PhysicsParams.class.getRecordComponents())
            update(component.getName(), PhysicsParams.DEFAULT.get(component.getName()));
        save();
    }

    public static void save() {
        if (sensitivityChanged) {
            sensitivityChanged = false;
            try {
                var file = WorldRules.configFile();
                Files.createDirectories(file.getParent());
                WorldRules.write(file, configJson());
            } catch (IOException ignored) {
            }
        }
        if (pending.size() > 1) {
            sent.put(++lastId, pending);
            patchSender.accept(lastId, pending.toString());
            pending = blank();
        }
    }

    // The server's answer says whether this player may edit by now, which an /op can have changed.
    static void ask() {
        patchSender.accept(0, blank().toString());
    }

    public static String toJson() {
        return PhysicsRules.pretty(new PhysicsRules(current, surfaces).toTree());
    }
}
