package dev.marulabs.potsledge.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.marulabs.potsledge.WorldRules;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PhysicsRules;
import dev.marulabs.potsledge.physics.Surface;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

// The settings this client plays by: its own (PhysicsRules.OWN), and the rules of the server it is on. An
// edit to the rules takes effect here at once and goes to the server with the next save(); the server's
// answer to it then stands, whether it took the edit or not.
public final class PhysicsConfigStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("potsledge");
    static BiConsumer<Integer, String> patchSender = (id, patch) -> {
    };

    // The config file.
    private static JsonObject configTree = blank();
    private static PhysicsRules configRules = PhysicsRules.DEFAULT;
    // Only the params in PhysicsRules.OWN count.
    private static PhysicsParams own = PhysicsParams.DEFAULT;
    private static boolean ownChanged;
    private static boolean persistOwnAllowed = true;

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

    private PhysicsConfigStore() {
    }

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
        load(WorldRules.configFile());
    }

    static void load(Path file) {
        try {
            readFile(file);
        } catch (IOException e) {
            LOGGER.warn("Could not load or move {}; leaving it untouched", file, e);
            readConfig(blank().toString());
            persistOwnAllowed = false;
        }
        leave();
    }

    private static void readFile(Path file) throws IOException {
        if (Files.notExists(file)) {
            readConfig(blank().toString());
            return;
        }
        String raw = Files.readString(file);
        try {
            readConfig(raw);
        } catch (RuntimeException e) {
            var aside = file.resolveSibling(file.getFileName() + ".broken");
            LOGGER.warn("Could not parse {}; moving it to {}", file, aside, e);
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            readConfig(blank().toString());
        }
    }

    static void readConfig(String raw) {
        var tree = JsonParser.parseString(raw)
                             .getAsJsonObject();
        configRules = PhysicsRules.parse(tree);
        own = PhysicsParams.DEFAULT;
        for (String name : PhysicsRules.OWN) {
            if (PhysicsRules.isNumber(tree.get(name))) {
                own = own.with(name,
                               tree.get(name)
                                   .getAsDouble())
                         .sanitized();
            }
        }
        ownChanged = false;
        configTree = PhysicsRules.version(tree) < PhysicsRules.SCHEMA_VERSION ? configRules.toTree() : tree;
        persistOwnAllowed = true;
    }

    // The rest of the file is what a world without settings of its own starts from, so it stays as it was.
    static String configJson() {
        for (String name : PhysicsRules.OWN) {
            configTree.addProperty(name, own.get(name));
        }
        return PhysicsRules.pretty(configTree);
    }

    static void receive(int answered, boolean allowed, String rules) {
        try {
            serverRules = PhysicsRules.parse(rules);
        } catch (RuntimeException ignored) {
            return;
        }
        canEdit = allowed;
        unanswered.headMap(answered, true)
                  .clear();
        if (!allowed) {
            dropEdits();
        }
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
        for (var patch : unanswered.values()) {
            rules = rules.patched(patch);
        }
        rules = rules.patched(unsent);
        var params = rules.params();
        for (String name : PhysicsRules.OWN) {
            params = params.with(name, own.get(name));
        }
        shown = new PhysicsRules(params, rules.surfaces());
    }

    public static void update(String name, double value) {
        if (PhysicsRules.OWN.contains(name)) {
            own = own.with(name, value)
                     .sanitized();
            ownChanged = true;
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
        editRow(blockId, JsonNull.INSTANCE);
    }

    private static void editRow(String blockId, JsonElement row) {
        if (!canEdit) {
            return;
        }
        if (!(unsent.get(PhysicsRules.SURFACES) instanceof JsonObject)) {
            unsent.add(PhysicsRules.SURFACES, new JsonObject());
        }
        unsent.getAsJsonObject(PhysicsRules.SURFACES)
              .add(blockId, row);
        apply();
    }

    // Sent at once: one patch cannot both reset the table and hold rows edited after it.
    public static void resetSurfaces() {
        if (!canEdit) {
            return;
        }
        unsent.add(PhysicsRules.SURFACES, JsonNull.INSTANCE);
        apply();
        save();
    }

    // Resetting the physics tuning screen keeps per-block overrides intact; BlockSurfaceScreen resets them separately.
    public static void reset() {
        for (RecordComponent component : PhysicsParams.class.getRecordComponents()) {
            update(component.getName(), PhysicsParams.DEFAULT.get(component.getName()));
        }
        save();
    }

    public static void save() {
        save(WorldRules::configFile);
    }

    static void save(Path file) {
        save(() -> file);
    }

    private static void save(Supplier<Path> configFile) {
        if (ownChanged && persistOwnAllowed) {
            try {
                var file = configFile.get();
                var parent = file.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                WorldRules.write(file, configJson());
                ownChanged = false;
            } catch (IOException e) {
                LOGGER.warn("Could not save client settings", e);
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
