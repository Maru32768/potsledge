package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PhysicsRules;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class WorldRulesTest {
    @TempDir
    Path dir;
    private Path world, config;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void paths() {
        world = dir.resolve("world.json");
        config = dir.resolve("config.json");
    }

    @Test
    void aWorldTakesTheConfigsRulesOnceAndThenKeepsItsOwn() throws IOException {
        Files.writeString(config, "{\"schemaVersion\":9,\"mouseSensitivity\":3,\"gravity\":40}");
        assertEquals(PhysicsParams.DEFAULT.with("gravity", 40),
                     WorldRules.load(world, config)
                               .params());
        assertFalse(Files.readString(world)
                         .contains("mouseSensitivity"));

        Files.writeString(config, "{\"schemaVersion\":9,\"gravity\":50}");
        assertEquals(40,
                     WorldRules.load(world, config)
                               .params()
                               .gravity());
    }

    @Test
    void aChangeIsSavedAndUnknownBlocksAndMalformedPatchesAreNot() throws IOException {
        WorldRules.load(world, config);
        assertTrue(WorldRules.patch("{\"schemaVersion\":9,\"gravity\":30,\"blockSurfaces\":{"
                + "\"minecraft:stone\":{\"friction\":1,\"gripSpeed\":5},\"nomod:nothing\":{\"friction\":1,\"gripSpeed\":5}}}",
                                    world));
        var saved = PhysicsRules.parse(Files.readString(world));
        assertEquals(30,
                     saved.params()
                          .gravity());
        assertEquals(new Surface(1, 5),
                     saved.surfaces()
                          .get("minecraft:stone"));
        assertFalse(saved.surfaces()
                         .containsKey("nomod:nothing"));

        for (String patch : new String[]{"{}", "", "[]", "null", "{\"gravity\":", "{\"schemaVersion\":9,\"gravity\":30}"}) {
            assertFalse(WorldRules.patch(patch, world), patch);
        }
        assertEquals(saved, PhysicsRules.parse(Files.readString(world)));
    }

    @Test
    void aFailedWriteLeavesTheSamePatchAvailableForRetry() throws IOException {
        var initial = WorldRules.load(world, config);
        String patch = "{\"schemaVersion\":9,\"gravity\":30}";
        var temporary = Files.createDirectory(dir.resolve("world.json.tmp"));
        assertFalse(WorldRules.patch(patch, world));
        assertEquals(initial, PhysicsRules.parse(Files.readString(world)));

        Files.delete(temporary);
        assertTrue(WorldRules.patch(patch, world));
        assertEquals(30,
                     PhysicsRules.parse(Files.readString(world))
                                 .params()
                                 .gravity());
    }

    private static String rulesWithBlock(String id) {
        return "{\"schemaVersion\":9,\"blockSurfaces\":{\"" + id + "\":{}}}";
    }

    @Test
    void oversizedWorldRulesAreKeptAside() throws IOException {
        String oversized = rulesWithBlock("a".repeat(PhysicsRulesS2CPayload.MAX_LENGTH));
        Files.writeString(world, oversized);
        assertEquals(PhysicsRules.DEFAULT, WorldRules.load(world, config));
        assertEquals(oversized, Files.readString(dir.resolve("potsledge.json.broken")));
        assertEquals(PhysicsRules.DEFAULT, PhysicsRules.parse(Files.readString(world)));
    }

    @Test
    void aFailedBackupPreventsSubsequentPatchesFromOverwritingTheOriginalFile() throws IOException {
        String oversized = rulesWithBlock("a".repeat(PhysicsRulesS2CPayload.MAX_LENGTH));
        Files.writeString(world, oversized);
        var backup = dir.resolve("potsledge.json.broken");
        Files.createDirectories(backup);
        Files.writeString(backup.resolve("keep"), "keep");

        assertEquals(PhysicsRules.DEFAULT, WorldRules.load(world, config));
        assertFalse(WorldRules.patch("{\"schemaVersion\":9,\"gravity\":30}", world));
        assertEquals(oversized, Files.readString(world));
    }

    @Test
    void oversizedFallbackRulesAreIgnored() throws IOException {
        String oversized = rulesWithBlock("a".repeat(PhysicsRulesS2CPayload.MAX_LENGTH));
        Files.writeString(config, oversized);
        assertEquals(PhysicsRules.DEFAULT, WorldRules.load(world, config));
        assertEquals(oversized, Files.readString(config));
        assertEquals(PhysicsRules.DEFAULT, PhysicsRules.parse(Files.readString(world)));
    }

    @Test
    void thePacketLimitCountsUtf8Bytes() throws IOException {
        String id = "é".repeat(PhysicsRulesS2CPayload.MAX_LENGTH / 2);
        String json = rulesWithBlock(id);
        assertTrue(PhysicsRules.parse(json)
                               .toTree()
                               .toString()
                               .length() <= PhysicsRulesS2CPayload.MAX_LENGTH);
        Files.writeString(world, json);
        assertEquals(PhysicsRules.DEFAULT, WorldRules.load(world, config));
        assertEquals(json, Files.readString(dir.resolve("potsledge.json.broken")));
    }

    @Test
    void rulesThatWouldNotFitInAPacketAreNotTaken() throws IOException {
        // Rows of a block no mod here has, as a file from another set of mods may hold.
        var table = new StringBuilder();
        for (int i = 0; table.length() < PhysicsRulesS2CPayload.MAX_LENGTH - 2000; i++) {
            table.append(i == 0 ? "" : ",")
                 .append("\"m:")
                 .append(i)
                 .append("\":{\"friction\":1.0,\"gripSpeed\":5.0}");
        }
        String full = "{\"schemaVersion\":9,\"blockSurfaces\":{" + table + "}}";
        Files.writeString(world, full);
        WorldRules.load(world, config);
        assertTrue(WorldRules.patch("{\"schemaVersion\":9,\"gravity\":30}", world));

        var rows = new StringBuilder();
        for (var id : BuiltInRegistries.BLOCK.keySet()) {
            rows.append(rows.isEmpty() ? "" : ",")
                .append('"')
                .append(id)
                .append("\":{\"friction\":1,\"gripSpeed\":5}");
        }
        assertFalse(WorldRules.patch("{\"schemaVersion\":9,\"blockSurfaces\":{" + rows + "}}", world));
        assertEquals(30,
                     PhysicsRules.parse(Files.readString(world))
                                 .params()
                                 .gravity());
        assertTrue(WorldRules.patch("{\"schemaVersion\":9,\"gravity\":31}", world));
    }

    @Test
    void anUnreadableFileIsKeptAside() throws IOException {
        Files.writeString(world, "{\"gravity\": 40,,");
        assertEquals(PhysicsRules.DEFAULT, WorldRules.load(world, config));
        try (var files = Files.list(dir)) {
            assertTrue(files.anyMatch(file -> file.toString()
                                                  .endsWith(".broken")));
        }
        assertEquals(PhysicsRules.DEFAULT, PhysicsRules.parse(Files.readString(world)));
    }
}
