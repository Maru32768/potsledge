package dev.marulabs.gettingoverit.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.marulabs.gettingoverit.physics.PhysicsParams;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

public final class PhysicsConfigStore {
    private static final int SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile PhysicsParams current = PhysicsParams.DEFAULT;

    private PhysicsConfigStore() {}

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("getting-over-it-with-minecraft.json");
    }

    public static PhysicsParams current() {
        return current;
    }

    public static void load() {
        Path file = path();
        if (!Files.isRegularFile(file)) {
            current = PhysicsParams.DEFAULT;
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
            int ver = obj.has("schemaVersion") ? obj.get("schemaVersion").getAsInt() : 1;
            PhysicsParams parsed = GSON.fromJson(obj, PhysicsParams.class);
            if (parsed == null) {
                current = PhysicsParams.DEFAULT;
                return;
            }
            if (ver < SCHEMA_VERSION) {
                current = PhysicsParams.DEFAULT;
                save();
                return;
            }
            current = parsed.sanitized();
        } catch (Exception ignored) {
            current = PhysicsParams.DEFAULT;
        }
    }

    public static void update(PhysicsParams next) {
        current = next.sanitized();
    }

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
        tree.addProperty("schemaVersion", SCHEMA_VERSION);
        return GSON.toJson(tree);
    }
}
