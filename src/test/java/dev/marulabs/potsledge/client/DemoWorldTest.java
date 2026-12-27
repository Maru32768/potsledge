package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.stage.Stage;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.storage.LevelSummary;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DemoWorldTest {
    @TempDir
    Path saves;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private LevelSummary world(String id) throws IOException {
        var folder = Files.createDirectory(saves.resolve(id));
        return new LevelSummary.CorruptedLevelSummary(id, folder.resolve("icon.png"), 0);
    }

    @Test
    void theDemoComesLastUntilItsWorldExists() throws IOException {
        var own = world("New World");
        var offered = DemoWorld.offer(List.of(own));
        assertEquals(2, offered.size());
        assertSame(own, offered.getFirst());
        assertInstanceOf(DemoWorld.Summary.class, offered.getLast());

        var namesake = List.of(world(DemoWorld.ID), own);
        assertEquals(3,
                     DemoWorld.offer(namesake)
                              .size(),
                     "a player's own world of the demo's name is not the demo");
        Files.createFile(saves.resolve(DemoWorld.ID)
                              .resolve(DemoWorld.ID));
        assertSame(namesake, DemoWorld.offer(namesake));
        assertInstanceOf(DemoWorld.Summary.class,
                         DemoWorld.offer(List.of())
                                  .getFirst());
    }

    @Test
    void theDemoCanOnlyBePlayed() {
        var demo = DemoWorld.offer(List.of())
                            .getFirst();
        assertTrue(demo.primaryActionActive());
        assertFalse(demo.shouldBackup());
        assertFalse(demo.canEdit() || demo.canRecreate() || demo.canDelete());
        assertEquals(-1, demo.getLastPlayed(), "a date would show in the row");
    }

    @Test
    void theModCarriesTheCourseOfTheRepository() throws IOException {
        assertEquals(Stage.parse(Files.readAllLines(Path.of("demo/stage.txt"))), DemoWorld.stage());
    }
}
