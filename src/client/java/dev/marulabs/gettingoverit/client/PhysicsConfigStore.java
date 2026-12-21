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
    private static final int SCHEMA_VERSION = 9;
    // The schema version from which each parameter has meant what it means now. A file older than that loses
    // only that parameter to its default; one not listed has kept its meaning since OLDEST_MEANING.
    private static final Map<String, Integer> MEANING_SINCE = Map.of(
            "mouseSensitivity", 1, "cursorPin", 5, "cursorPinMoving", 5, "cameraFollow", 6, "tiltRock", 7,
            "tiltRighting", 7, "stoneFriction", 8, "gripSpeed", 8);
    private static final int OLDEST_MEANING = 4;
    // The ice rows every file older than version 9 was saved with, whether or not its player had touched them.
    private static final Map<String, Surface> ICE_BEFORE_9 = Map.of(
            "minecraft:ice", new Surface(.03, 2), "minecraft:packed_ice", new Surface(.015, 1));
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

    record Snapshot(PhysicsParams params, Map<String, Surface> surfaces, int schemaVersion) {}

    public static void load() {
        Path file = path();
        current = PhysicsParams.DEFAULT;
        surfaces = Surface.DEFAULTS;
        if (!Files.isRegularFile(file)) return;
        try {
            Snapshot parsed = parseJson(Files.readString(file, StandardCharsets.UTF_8));
            current = parsed.params();
            surfaces = parsed.surfaces();
            if (parsed.schemaVersion() < SCHEMA_VERSION) save();
        } catch (Exception ignored) {
            current = PhysicsParams.DEFAULT;
            surfaces = Surface.DEFAULTS;
        }
    }

    static Snapshot parseJson(String raw) {
        JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
        int ver = obj.has("schemaVersion") ? obj.get("schemaVersion").getAsInt() : 1;
        PhysicsParams parsed = PhysicsParams.DEFAULT;
        for (RecordComponent component : PhysicsParams.class.getRecordComponents()) {
            String name = component.getName();
            if (ver >= MEANING_SINCE.getOrDefault(name, OLDEST_MEANING) && isNumber(obj.get(name)))
                parsed = parsed.with(name, obj.get(name).getAsDouble());
        }
        PhysicsParams cleanParams = parsed.sanitized();
        Map<String, Surface> cleanSurfaces = obj.get("blockSurfaces") instanceof JsonObject table
                ? parseSurfaces(table, cleanParams, ver) : Surface.DEFAULTS;
        return new Snapshot(cleanParams, cleanSurfaces, ver);
    }

    // A row missing one of its numbers takes the global value; a row that is not an object is skipped.
    private static Map<String, Surface> parseSurfaces(JsonObject table, PhysicsParams fallback, int ver) {
        var parsed = new TreeMap<String, Surface>();
        for (var entry : table.entrySet()) {
            if (!(entry.getValue() instanceof JsonObject row)) continue;
            double friction = isNumber(row.get("friction")) ? row.get("friction").getAsDouble() : fallback.stoneFriction();
            double grip = isNumber(row.get("gripSpeed")) ? row.get("gripSpeed").getAsDouble() : fallback.gripSpeed();
            var surface = new Surface(friction, grip).sanitized();
            if (ver < 9 && surface.equals(ICE_BEFORE_9.get(entry.getKey()))) surface = Surface.DEFAULTS.get(entry.getKey());
            parsed.put(entry.getKey(), surface);
        }
        return Map.copyOf(parsed);
    }

    private static boolean isNumber(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber();
    }

    public static void update(PhysicsParams next) {
        current = next.sanitized();
    }

    public static synchronized void updateSurface(String blockId, Surface surface) {
        if (blockId == null || blockId.isBlank() || surface == null) return;
        var next = new TreeMap<>(surfaces);
        next.put(blockId, surface.sanitized());
        surfaces = Map.copyOf(next);
    }

    public static synchronized void removeSurface(String blockId) {
        if (blockId == null || !surfaces.containsKey(blockId)) return;
        var next = new TreeMap<>(surfaces);
        next.remove(blockId);
        surfaces = Map.copyOf(next);
    }

    public static synchronized void resetSurface(String blockId) {
        if (blockId == null) return;
        var fallback = Surface.DEFAULTS.get(blockId);
        if (fallback != null) {
            updateSurface(blockId, fallback);
        } else {
            removeSurface(blockId);
        }
    }

    public static synchronized void resetSurfaces() {
        surfaces = Surface.DEFAULTS;
    }

    // Resetting the physics tuning screen keeps per-block overrides intact; BlockSurfaceScreen resets them separately.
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
        return toJson(current, surfaces);
    }

    static String toJson(PhysicsParams params, Map<String, Surface> table) {
        JsonObject tree = GSON.toJsonTree(params).getAsJsonObject();
        tree.add("blockSurfaces", GSON.toJsonTree(new TreeMap<>(table)));
        tree.addProperty("schemaVersion", SCHEMA_VERSION);
        return GSON.toJson(tree);
    }
}
