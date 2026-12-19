package dev.marulabs.gettingoverit.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.marulabs.gettingoverit.physics.PhysicsParams;
import dev.marulabs.gettingoverit.physics.Surface;
import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;

public final class PhysicsConfigStore {
    private static final int SCHEMA_VERSION = 7;
    // The schema version from which each parameter has meant what it means now. A file older than that loses
    // only that parameter to its default; one not listed has kept its meaning since OLDEST_MEANING.
    private static final Map<String, Integer> MEANING_SINCE = Map.of(
            "mouseSensitivity", 1, "cursorPin", 5, "cursorPinMoving", 5, "cameraFollow", 6, "tiltRock", 7,
            "tiltRighting", 7);
    private static final int OLDEST_MEANING = 4;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile PhysicsParams current = PhysicsParams.DEFAULT;
    private static volatile Map<String, Surface> surfaces = Surface.DEFAULTS;

    private PhysicsConfigStore() {}

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("getting-over-it-with-minecraft.json");
    }

    public static PhysicsParams current() {
        return current;
    }

    public static Map<String, Surface> surfaces() {
        return surfaces;
    }

    public static void load() {
        Path file = path();
        current = PhysicsParams.DEFAULT;
        surfaces = Surface.DEFAULTS;
        if (!Files.isRegularFile(file)) return;
        try {
            JsonObject obj = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            int ver = obj.has("schemaVersion") ? obj.get("schemaVersion").getAsInt() : 1;
            PhysicsParams parsed = PhysicsParams.DEFAULT;
            for (RecordComponent component : PhysicsParams.class.getRecordComponents()) {
                String name = component.getName();
                if (ver >= MEANING_SINCE.getOrDefault(name, OLDEST_MEANING) && isNumber(obj.get(name)))
                    parsed = parsed.with(name, obj.get(name).getAsDouble());
            }
            current = parsed.sanitized();
            if (obj.get("blockSurfaces") instanceof JsonObject table) surfaces = parseSurfaces(table);
            if (ver < SCHEMA_VERSION) save();
        } catch (Exception ignored) {
            current = PhysicsParams.DEFAULT;
            surfaces = Surface.DEFAULTS;
        }
    }

    // A row missing one of its numbers takes the global value; a row that is not an object is skipped.
    private static Map<String, Surface> parseSurfaces(JsonObject table) {
        var parsed = new TreeMap<String, Surface>();
        for (var entry : table.entrySet()) {
            if (!(entry.getValue() instanceof JsonObject row)) continue;
            double friction = isNumber(row.get("friction")) ? row.get("friction").getAsDouble() : current.stoneFriction();
            double grip = isNumber(row.get("gripSpeed")) ? row.get("gripSpeed").getAsDouble() : current.gripSpeed();
            parsed.put(entry.getKey(), new Surface(friction, grip).sanitized());
        }
        return Map.copyOf(parsed);
    }

    private static boolean isNumber(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber();
    }

    public static void update(PhysicsParams next) {
        current = next.sanitized();
    }

    // The block table has no place on the tuning screen, so resetting the screen leaves it as the file has it.
    public static void reset() {
        current = PhysicsParams.DEFAULT;
        save();
    }

    public static void save() {
        try {
            Path file = path();
            Files.createDirectories(file.getParent());
            Files.writeString(file, toJson(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    public static String toJson() {
        JsonObject tree = GSON.toJsonTree(current).getAsJsonObject();
        tree.add("blockSurfaces", GSON.toJsonTree(new TreeMap<>(surfaces)));
        tree.addProperty("schemaVersion", SCHEMA_VERSION);
        return GSON.toJson(tree);
    }
}
