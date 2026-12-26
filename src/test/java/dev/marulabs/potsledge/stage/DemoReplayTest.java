package dev.marulabs.potsledge.stage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DemoReplayTest {
    @Test
    void skipsBrokenRecordingsBeforeTryingTheNextCandidate(@TempDir Path root) throws Exception {
        var demo = Files.createDirectory(root.resolve("demo"));
        var build = Files.createDirectory(root.resolve("build"));
        Files.writeString(demo.resolve("stage.txt"), "start 0 0\ngoal 0 0\n");
        Files.writeString(build.resolve("climb.txt"), "0 0 0 20\n");
        for (var broken : List.of("0 0", "0 0 0 bad", "0 0 -1 20", "0 0 0 10 extra", "turn")) {
            Files.writeString(demo.resolve("climb.txt"), broken);
            DemoReplay.prepare(root, 0);
            assertEquals("0 0 0 20\n", Files.readString(build.resolve("demo-replay/climb.txt")));
        }
        var broken = Files.write(demo.resolve("climb.txt"), new byte[]{(byte) 0xc3, 0x28});
        DemoReplay.prepare(root, 0);
        assertEquals("0 0 0 20\n", Files.readString(build.resolve("demo-replay/climb.txt")));
        assertArrayEquals(new byte[]{(byte) 0xc3, 0x28}, Files.readAllBytes(broken));
        assertThrows(IOException.class, () -> StageClimber.loadRoute(root.resolve("absent.txt")));
    }

    @Test
    void boundsTheWholeReplayBeforeSimulatingAnyMove(@TempDir Path dir) throws IOException {
        var route = dir.resolve("climb.txt");
        var hour = "# one hour\n\n10 -20 10 9\nturn 90\n0 0 0 71980\n";
        Files.writeString(route, hour);
        assertEquals(List.of(new StageClimber.Stroke(10, -20, 10, 9),
                             new StageClimber.Turn(90),
                             new StageClimber.Stroke(0, 0, 0, 71980)),
                     StageClimber.loadRoute(route));
        for (String invalid : List.of("",
                                      "# no moves\n",
                                      hour + "turn 0\n",
                                      hour + "0 0 1 0\n",
                                      "0 0 0 72001",
                                      "0 0 0 134217727",
                                      "0 0 2147483647 1",
                                      "0 0 1 2147483647",
                                      "0 0 0 0",
                                      "1 0 0 20",
                                      "0 -1 0 20")) {
            Files.writeString(route, invalid);
            assertNull(StageClimber.loadRoute(route), invalid);
        }
    }

    @Test
    void rejectsOversizedFilesEvenWhenTheMovesFitTheTickBudget(@TempDir Path dir) throws IOException {
        var route = dir.resolve("climb.txt");
        var suffix = "\n0 0 0 20\n";
        var comment = "#".repeat(4 * 1024 * 1024 - suffix.length());
        Files.writeString(route, comment + suffix);
        assertNotNull(StageClimber.loadRoute(route));
        Files.writeString(route, comment + "#" + suffix);
        assertNull(StageClimber.loadRoute(route));
    }

    @Test
    void replacesAStaleRouteOnlyInTheCaptureDirectory(@TempDir Path root) throws Exception {
        var demo = Files.createDirectory(root.resolve("demo"));
        var stage = List.of("S minecraft:stone", "@ 2 0", "|SSSSSSSSSS|", "|SSSSSSSSSS|", "start 0 0", "goal 3 2");
        Files.write(demo.resolve("stage.txt"), stage);
        var saved = Files.writeString(demo.resolve("climb.txt"), "0 0 0 20\n");
        DemoReplay.prepare(root, 4096);
        var route = root.resolve("build/demo-replay/climb.txt");
        var course = Stage.parse(stage);
        assertFalse(DemoReplay.frames(course, StageTerrain.of(course), route)
                              .isEmpty());
        assertEquals("0 0 0 20\n", Files.readString(saved));
        assertFalse(Files.exists(root.resolve("build/climb.txt")));
    }

    @Test
    void samplesEveryHalfTickAndDiscardsFailedClimbs(@TempDir Path dir) throws IOException {
        var stage = Stage.parse(List.of("start 0 0", "goal 0 0"));
        var terrain = StageTerrain.of(stage);
        var route = dir.resolve("climb.txt");
        Files.writeString(route, "0 0 0 20\n");
        var frames = DemoReplay.frames(stage, terrain, route);
        assertEquals(40, frames.size());
        assertEquals(.5,
                     frames.getLast()
                           .x(),
                     .001);
        assertEquals(Stage.GROUND,
                     frames.getLast()
                           .y(),
                     .001);
        var moved = Stage.parse(List.of("start 0 0", "goal 1 0"));
        assertTrue(DemoReplay.frames(moved, StageTerrain.of(moved), route)
                             .isEmpty());
    }

    @Test
    void rejectsMissingExtraAndChangedTurns(@TempDir Path dir) throws IOException {
        var stage = Stage.parse(List.of("start 0 0", "turn 0 0 1 90", "goal 0 0"));
        var terrain = StageTerrain.of(stage);
        var route = dir.resolve("climb.txt");
        for (var turns : List.of("", "turn -90\n", "turn 90\nturn 90\n")) {
            Files.writeString(route, "0 0 0 20\n" + turns + "0 0 0 10\n");
            assertTrue(DemoReplay.frames(stage, terrain, route)
                                 .isEmpty(),
                       turns);
        }
        Files.writeString(route, "0 0 0 20\nturn 90\n0 0 0 10\n");
        var frames = DemoReplay.frames(stage, terrain, route);
        assertEquals(62, frames.size());
        assertEquals(0,
                     frames.getFirst()
                           .yaw());
        assertEquals(90,
                     frames.getLast()
                           .yaw());
    }
}
