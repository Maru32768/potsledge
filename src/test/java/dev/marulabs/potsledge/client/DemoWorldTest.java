package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.stage.Stage;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.storage.LevelSummary;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DemoWorldTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static LevelSummary world(String id) {
        return new LevelSummary.CorruptedLevelSummary(id, Path.of("icon.png"), 0);
    }

    @Test
    void theDemoComesLastUntilItsWorldExists() {
        var own = world("New World");
        var offered = DemoWorld.offer(List.of(own));
        assertEquals(2, offered.size());
        assertSame(own, offered.getFirst());
        assertInstanceOf(DemoWorld.Summary.class, offered.getLast());

        var played = List.of(world(DemoWorld.ID), own);
        assertSame(played, DemoWorld.offer(played));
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
