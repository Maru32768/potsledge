package dev.marulabs.potsledge.client;

import com.google.gson.JsonParser;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PhysicsRules;
import dev.marulabs.potsledge.physics.Surface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsConfigStoreTest {
    private final List<String> sent = new ArrayList<>();
    private int lastId;

    @BeforeEach
    void start() {
        PhysicsConfigStore.readConfig("{}");
        PhysicsConfigStore.leave();
        PhysicsConfigStore.patchSender = (id, patch) -> {
            sent.add(patch);
            lastId = id;
        };
    }

    @AfterEach
    void restore() {
        start();
        PhysicsConfigStore.patchSender = (id, patch) -> {
        };
    }

    private static String rules(double gravity) {
        return new PhysicsRules(PhysicsParams.DEFAULT.with("gravity", gravity), Surface.DEFAULTS).toTree()
                                                                                                 .toString();
    }

    @Test
    void aPersonalEditKeepsTheMalformedFileAside(@TempDir Path dir) throws IOException {
        var file = Files.writeString(dir.resolve("settings.json"), "{broken");
        PhysicsConfigStore.load(file);
        PhysicsConfigStore.update("soundVolume", 40);
        PhysicsConfigStore.save(file);

        assertEquals("{broken", Files.readString(dir.resolve("settings.json.broken")));
        PhysicsConfigStore.load(file);
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .soundVolume());
    }

    @Test
    void aReadFailureBlocksOnlyDiskWritesUntilReload(@TempDir Path dir) throws IOException {
        var file = Files.createDirectory(dir.resolve("settings.json"));
        PhysicsConfigStore.load(file);
        Files.delete(file);
        String original = "{\"schemaVersion\":9,\"gravity\":40}";
        Files.writeString(file, original);
        PhysicsConfigStore.receive(0, true, rules(10));
        PhysicsConfigStore.update("gravity", 30);
        PhysicsConfigStore.update("soundVolume", 40);
        PhysicsConfigStore.save(file);
        assertEquals(original, Files.readString(file));
        assertEquals(List.of("{\"schemaVersion\":10,\"gravity\":30.0}"), sent);

        PhysicsConfigStore.load(file);
        PhysicsConfigStore.update("soundVolume", 50);
        PhysicsConfigStore.save(file);
        PhysicsConfigStore.load(file);
        assertEquals(50,
                     PhysicsConfigStore.current()
                                       .soundVolume());
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .gravity());
    }

    @Test
    void aFailedMoveProtectsTheMalformedFile(@TempDir Path dir) throws IOException {
        var file = Files.writeString(dir.resolve("settings.json"), "{broken");
        var blocked = Files.createDirectory(dir.resolve("settings.json.broken"));
        Files.writeString(blocked.resolve("keep"), "occupied");
        PhysicsConfigStore.load(file);
        PhysicsConfigStore.update("soundVolume", 40);
        PhysicsConfigStore.save(file);
        assertEquals("{broken", Files.readString(file));
    }

    @Test
    void aFailedPersonalSaveRetriesWithoutAnotherEdit(@TempDir Path dir) throws IOException {
        var file = dir.resolve("settings.json");
        PhysicsConfigStore.load(file);
        PhysicsConfigStore.update("soundVolume", 40);
        Files.createDirectory(file);
        PhysicsConfigStore.save(file);
        Files.delete(file);
        PhysicsConfigStore.save(file);
        PhysicsConfigStore.load(file);
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .soundVolume());
    }

    @Test
    void theServersRulesReplaceAllButThePlayersOwnSettings() {
        PhysicsConfigStore.readConfig("{\"schemaVersion\":9,\"mouseSensitivity\":3,\"gravity\":40}");
        PhysicsConfigStore.leave();
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .gravity());

        PhysicsConfigStore.receive(0, false, rules(10));
        assertEquals(PhysicsParams.DEFAULT.with("gravity", 10)
                                          .with("mouseSensitivity", 3),
                     PhysicsConfigStore.current());

        PhysicsConfigStore.leave();
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .gravity());
        assertFalse(PhysicsConfigStore.canEdit());
    }

    @Test
    void withoutPermissionOnlyThePlayersOwnSettingsMove() {
        PhysicsConfigStore.receive(0, false, rules(10));
        PhysicsConfigStore.update("gravity", 30);
        PhysicsConfigStore.updateSurface("minecraft:stone", new Surface(1, 5));
        PhysicsConfigStore.resetSurfaces();
        PhysicsConfigStore.update("mouseSensitivity", 4);
        assertEquals(PhysicsParams.DEFAULT.with("gravity", 10)
                                          .with("mouseSensitivity", 4),
                     PhysicsConfigStore.current());
        assertEquals(Surface.DEFAULTS, PhysicsConfigStore.surfaces());
        assertEquals(List.of(), sent);
    }

    @Test
    void anEditShowsAtOnceAndTheServersAnswerStands() {
        PhysicsConfigStore.receive(0, true, rules(10));
        PhysicsConfigStore.update("gravity", 30);
        PhysicsConfigStore.updateSurface("minecraft:stone", new Surface(1, 5));
        assertEquals(30,
                     PhysicsConfigStore.current()
                                       .gravity());
        assertEquals(new Surface(1, 5),
                     PhysicsConfigStore.surfaces()
                                       .get("minecraft:stone"));
        assertEquals(List.of(), sent);

        // Someone else's change arrives in the middle of this one.
        PhysicsConfigStore.receive(0, true, rules(12));
        assertEquals(30,
                     PhysicsConfigStore.current()
                                       .gravity());

        PhysicsConfigStore.save();
        PhysicsConfigStore.save();
        assertEquals(1, sent.size());
        assertEquals(JsonParser.parseString("{\"schemaVersion\":10,\"gravity\":30.0,"
                + "\"blockSurfaces\":{\"minecraft:stone\":{\"friction\":1.0,\"gripSpeed\":5.0}}}"),
                     JsonParser.parseString(sent.getFirst()));
        assertEquals(30,
                     PhysicsConfigStore.current()
                                       .gravity());

        PhysicsConfigStore.receive(0, false, rules(12));
        assertEquals(12,
                     PhysicsConfigStore.current()
                                       .gravity());
        assertEquals(Surface.DEFAULTS, PhysicsConfigStore.surfaces());
    }

    @Test
    void aWordFromBeforeAnEditReachedTheServerDoesNotUndoIt() {
        PhysicsConfigStore.receive(0, true, rules(10));
        PhysicsConfigStore.update("gravity", 30);
        PhysicsConfigStore.save();
        int first = lastId;
        PhysicsConfigStore.update("gravity", 40);
        PhysicsConfigStore.save();
        int second = lastId;

        PhysicsConfigStore.receive(0, true, rules(12));
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .gravity());
        PhysicsConfigStore.receive(first, true, rules(30));
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .gravity());
        PhysicsConfigStore.receive(second, true, rules(35));
        assertEquals(35,
                     PhysicsConfigStore.current()
                                       .gravity());
    }

    @Test
    void resettingBlocksSendsTheirDefaultsBack() {
        PhysicsConfigStore.receive(0, true, rules(10));
        PhysicsConfigStore.updateSurface("minecraft:ice", new Surface(.5, 4));
        PhysicsConfigStore.updateSurface("mymod:rubber", new Surface(1.6, 10));
        PhysicsConfigStore.resetSurface("minecraft:ice");
        assertEquals(Surface.DEFAULTS.get("minecraft:ice"),
                     PhysicsConfigStore.surfaces()
                                       .get("minecraft:ice"));
        assertEquals(new Surface(1.6, 10),
                     PhysicsConfigStore.surfaces()
                                       .get("mymod:rubber"));
        PhysicsConfigStore.resetSurface("mymod:rubber");
        assertEquals(Surface.DEFAULTS, PhysicsConfigStore.surfaces());

        PhysicsConfigStore.updateSurface("mymod:rubber", new Surface(1.6, 10));
        PhysicsConfigStore.resetSurfaces();
        assertEquals(Surface.DEFAULTS, PhysicsConfigStore.surfaces());
        assertEquals(List.of("{\"schemaVersion\":10,\"blockSurfaces\":null}"), sent);
    }

    @Test
    void theSoundVolumeIsThePlayersOwnAndIsSaved() {
        assertEquals(100,
                     PhysicsConfigStore.current()
                                       .soundVolume());
        PhysicsConfigStore.readConfig("{\"schemaVersion\":9,\"mouseSensitivity\":3,\"soundVolume\":400}");
        PhysicsConfigStore.receive(0, false, rules(10));
        assertEquals(100,
                     PhysicsConfigStore.current()
                                       .soundVolume());

        PhysicsConfigStore.update("soundVolume", 40);
        PhysicsConfigStore.receive(0, false, "{\"schemaVersion\":9,\"soundVolume\":70}");
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .soundVolume());
        assertEquals(3,
                     PhysicsConfigStore.current()
                                       .mouseSensitivity());
        assertFalse(PhysicsConfigStore.toJson()
                                      .contains("soundVolume"));

        PhysicsConfigStore.readConfig(PhysicsConfigStore.configJson());
        PhysicsConfigStore.leave();
        assertEquals(40,
                     PhysicsConfigStore.current()
                                       .soundVolume());
        assertEquals(3,
                     PhysicsConfigStore.current()
                                       .mouseSensitivity());
    }

    @Test
    void savingAnOwnSettingKeepsTheRulesThatNewWorldsStartFrom() {
        String file = "{\"schemaVersion\":%d,\"mouseSensitivity\":3,\"gravity\":40,"
                + "\"blockSurfaces\":{\"mymod:rubber\":{\"friction\":1.6,\"gripSpeed\":10}}}";
        for (int version : new int[]{8, 9, 10}) {
            PhysicsConfigStore.readConfig(file.formatted(version));
            PhysicsConfigStore.leave();
            PhysicsConfigStore.receive(0, true, rules(10));
            PhysicsConfigStore.update("mouseSensitivity", 4);
            var saved = JsonParser.parseString(PhysicsConfigStore.configJson())
                                  .getAsJsonObject();
            assertEquals(4,
                         saved.get("mouseSensitivity")
                              .getAsDouble());
            assertEquals(PhysicsRules.parse(file.formatted(version)), PhysicsRules.parse(saved));
        }
    }

    @Test
    void versionNineWorldCanAdoptAndAcknowledgeTheNewBounceSetting() {
        PhysicsConfigStore.receive(0, true, "{\"schemaVersion\":9,\"gravity\":30}");
        assertEquals(.8,
                     PhysicsConfigStore.current()
                                       .slimeBounce());
        PhysicsConfigStore.update("slimeBounce", .35);
        PhysicsConfigStore.save();
        assertEquals(List.of("{\"schemaVersion\":10,\"slimeBounce\":0.35}"), sent);
        assertEquals(.35,
                     PhysicsConfigStore.current()
                                       .slimeBounce());
        PhysicsConfigStore.receive(lastId, true, "{\"schemaVersion\":10,\"slimeBounce\":0.4,\"gravity\":30}");
        assertEquals(.4,
                     PhysicsConfigStore.current()
                                       .slimeBounce());
        assertEquals(30,
                     PhysicsConfigStore.current()
                                       .gravity());
    }

    @Test
    void switchingServersClearsUnconfirmedPendingEditsFromPreviousServer() {
        PhysicsConfigStore.receive(0, true, rules(10));
        PhysicsConfigStore.update("gravity", 35);
        PhysicsConfigStore.save();
        assertEquals(1, sent.size());

        // Joining Server B triggers leave() before receiving Server B's rules.
        PhysicsConfigStore.leave();
        assertFalse(PhysicsConfigStore.canEdit());
        PhysicsConfigStore.receive(0, true, rules(20));
        assertEquals(20,
                     PhysicsConfigStore.current()
                                       .gravity());
        PhysicsConfigStore.save();
        assertEquals(1, sent.size(), "stale pending edit must not be resent to new server");
    }
}
