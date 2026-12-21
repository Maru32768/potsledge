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

    // The config file.
    private static JsonObject configTree = blank();
    private static PhysicsRules configRules = PhysicsRules.DEFAULT;
    private static double sensitivity = PhysicsParams.DEFAULT.mouseSensitivity();
    private static boolean sensitivityChanged;

    // The server's last word.
    private static PhysicsRules serverRules = configRules;
    private static boolean canEdit;
    private static int revision;

    // This player's edits to the rules. The sent ones, by id, stay on top of whatever the server says until it
    // answers them, so that a word it sent before one reached it does not undo that one here.
    private static JsonObject unsent = blank();
    private static final TreeMap<Integer, JsonObject> unanswered = new TreeMap<>();
    private static int lastId;

    // All of the above put together.
    private static PhysicsRules shown = PhysicsRules.DEFAULT;

    private PhysicsConfigStore() {}

    private static JsonObject blank() {
        var tree = new JsonObject();
        tree.addProperty(PhysicsRules.VERSION, PhysicsRules.SCHEMA_VERSION);
        return tree;
    }

    public static PhysicsParams current() {
        return shown.params();
    }

    public static Map<String, Surface> surfaces() {
        return shown.surfaces();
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
        configRules = PhysicsRules.parse(tree);
        var own = tree.get(PhysicsRules.SENSITIVITY);
        sensitivity = clampSensitivity(PhysicsRules.isNumber(own)
                ? own.getAsDouble() : PhysicsParams.DEFAULT.mouseSensitivity());
        sensitivityChanged = false;
        configTree = PhysicsRules.version(tree) < PhysicsRules.SCHEMA_VERSION ? configRules.toTree() : tree;
    }

    // The rest of the file is what a world without settings of its own starts from, so it stays as it was.
    static String configJson() {
        configTree.addProperty(PhysicsRules.SENSITIVITY, sensitivity);
        return PhysicsRules.pretty(configTree);
    }

    private static double clampSensitivity(double value) {
        return PhysicsParams.DEFAULT.with(PhysicsRules.SENSITIVITY, value).sanitized().mouseSensitivity();
    }

    static void receive(int answered, boolean allowed, String rules) {
        try {
            serverRules = PhysicsRules.parse(rules);
        } catch (RuntimeException ignored) {
            return;
        }
        canEdit = allowed;
        unanswered.headMap(answered, true).clear();
        if (!allowed) dropEdits();
        refresh();
    }

    // Off a server, or on one that never sends its rules, the config file's stand.
    static void leave() {
        serverRules = configRules;
        canEdit = false;
        dropEdits();
        refresh();
    }

    private static void dropEdits() {
        unanswered.clear();
        unsent = blank();
    }

    private static void refresh() {
        revision++;
        apply();
    }

    private static void apply() {
        var rules = serverRules;
        for (var patch : unanswered.values()) rules = rules.patched(patch);
        rules = rules.patched(unsent);
        shown = new PhysicsRules(rules.params().with(PhysicsRules.SENSITIVITY, sensitivity), rules.surfaces());
    }

    public static void update(String name, double value) {
        if (name.equals(PhysicsRules.SENSITIVITY)) {
            sensitivity = clampSensitivity(value);
            sensitivityChanged = true;
        } else if (canEdit) {
            unsent.addProperty(name, value);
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
        if (!(unsent.get(PhysicsRules.SURFACES) instanceof JsonObject)) unsent.add(PhysicsRules.SURFACES, new JsonObject());
        unsent.getAsJsonObject(PhysicsRules.SURFACES).add(blockId, row);
        apply();
    }

    // Sent at once: one patch cannot both reset the table and hold rows edited after it.
    public static void resetSurfaces() {
        if (!canEdit) return;
        unsent.add(PhysicsRules.SURFACES, JsonNull.INSTANCE);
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
        if (unsent.size() > 1) {
            unanswered.put(++lastId, unsent);
            patchSender.accept(lastId, unsent.toString());
            unsent = blank();
        }
    }

    // The server's answer says whether this player may edit by now, which an /op can have changed.
    static void ask() {
        patchSender.accept(0, blank().toString());
    }

    public static String toJson() {
        return PhysicsRules.pretty(shown.toTree());
    }
}
