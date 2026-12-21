package dev.marulabs.gettingoverit;

import static org.junit.jupiter.api.Assertions.*;

import dev.marulabs.gettingoverit.physics.PhysicsParams;
import dev.marulabs.gettingoverit.physics.PhysicsRules;
import dev.marulabs.gettingoverit.physics.Surface;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorldRulesTest {
    @TempDir Path dir;
    private Path world, config;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach void paths() {
        world = dir.resolve("world.json");
        config = dir.resolve("config.json");
    }

    @Test void aWorldTakesTheConfigsRulesOnceAndThenKeepsItsOwn() throws IOException {
        Files.writeString(config, "{\"schemaVersion\":9,\"mouseSensitivity\":3,\"gravity\":40}");
        assertEquals(PhysicsParams.DEFAULT.with("gravity", 40), WorldRules.load(world, config).params());
        assertFalse(Files.readString(world).contains("mouseSensitivity"));

        Files.writeString(config, "{\"schemaVersion\":9,\"gravity\":50}");
        assertEquals(40, WorldRules.load(world, config).params().gravity());
    }

    @Test void aChangeIsSavedAndUnknownBlocksAndMalformedPatchesAreNot() throws IOException {
        WorldRules.load(world, config);
        assertTrue(WorldRules.patch("{\"schemaVersion\":9,\"gravity\":30,\"blockSurfaces\":{"
                + "\"minecraft:stone\":{\"friction\":1,\"gripSpeed\":5},\"nomod:nothing\":{\"friction\":1,\"gripSpeed\":5}}}", world));
        var saved = PhysicsRules.parse(Files.readString(world));
        assertEquals(30, saved.params().gravity());
        assertEquals(new Surface(1, 5), saved.surfaces().get("minecraft:stone"));
        assertFalse(saved.surfaces().containsKey("nomod:nothing"));

        for (String patch : new String[]{"{}", "", "[]", "null", "{\"gravity\":", "{\"schemaVersion\":9,\"gravity\":30}"})
            assertFalse(WorldRules.patch(patch, world), patch);
        assertEquals(saved, PhysicsRules.parse(Files.readString(world)));
    }

    @Test void anUnreadableFileIsKeptAside() throws IOException {
        Files.writeString(world, "{\"gravity\": 40,,");
        assertEquals(PhysicsRules.DEFAULT, WorldRules.load(world, config));
        try (var files = Files.list(dir)) {
            assertTrue(files.anyMatch(file -> file.toString().endsWith(".broken")));
        }
        assertEquals(PhysicsRules.DEFAULT, PhysicsRules.parse(Files.readString(world)));
    }
}
