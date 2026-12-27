package dev.marulabs.potsledge.stage;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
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
        var stage = Stage.parse(List.of("start 0 0", "goal 0 0"));
        var terrain = StageTerrain.of(stage);
        var climber = StageClimber.forStage(stage, terrain, 1, 0);
        for (String invalid : List.of("",
                                      "# no moves\n",
                                      "0 0 0 20\n# saved pause\n0 0 0 bad",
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
            assertFalse(climber.replay(route, terrain, frame -> fail("Partial replay of " + invalid)), invalid);
        }
    }

    @Test
    void chargesEveryQuarterTurnBeforePlayingAnyFrames(@TempDir Path dir) throws IOException {
        var route = dir.resolve("climb.txt");
        Files.writeString(route, "0 0 0 71998\nturn 180\n");
        assertNotNull(StageClimber.loadRoute(route));
        for (String invalid : List.of("0 0 0 71999\nturn 180\n",
                                      "0 0 0 71998\nturn 90\nturn -90\n",
                                      "0 0 0 20\nturn 45\n",
                                      "0 0 0 20\nturn 2147483647\n")) {
            Files.writeString(route, invalid);
            assertNull(StageClimber.loadRoute(route), invalid);
        }
    }

    @Test
    void partialReplayChargesTheFirstTurnFromItsStartingWaypoint(@TempDir Path dir) throws IOException {
        var stage = Stage.parse(List.of("start 0 0", "turn 0 0 1 90", "turn 0 0 1 -90", "goal 0 0"));
        var terrain = StageTerrain.of(stage);
        var route = Files.writeString(dir.resolve("climb.txt"), "0 0 0 71999\nturn -90\n");
        assertNotNull(StageClimber.loadRoute(route));
        var rest = StageClimber.forStage(stage, terrain, 1, 1);
        assertFalse(rest.replay(route, terrain, frame -> fail("A partial replay exceeded its tick budget")));
    }

    @Test
    void rejectsOversizedFilesEvenWhenTheMovesFitTheTickBudget(@TempDir Path dir) throws IOException {
        var route = dir.resolve("climb.txt");
        var suffix = "\n0 0 0 20\n";
        var comment = "#".repeat(32 * 1024 * 1024 - suffix.length());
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
    void captureRequiresTrackedChunksForImplicitGroundSceneryAndTheDisplay(@TempDir Path dir) throws IOException {
        var route = Files.writeString(dir.resolve("climb.txt"), "0 0 0 20\n");
        var near = Stage.parse(List.of("start -1 0", "goal -1 0"));
        var terrain = StageTerrain.of(near);
        var frames = DemoReplay.frames(near, terrain, route);
        var origin = new ChunkPos(0, 0);
        var view = ChunkTrackingView.of(origin, 8);
        var chunks = DemoReplay.captureChunks(terrain, frames, view);
        assertTrue(chunks.contains(new ChunkPos(-1, 0)));
        assertTrue(chunks.contains(new ChunkPos(-1, 1)));
        assertTrue(chunks.contains(new ChunkPos(0, 2)));

        var remote = Stage.parse(List.of("start 1024 0", "goal 1024 0"));
        var flat = StageTerrain.of(remote);
        var far = DemoReplay.frames(remote, flat, route);
        assertEquals(40, far.size());
        assertThrows(IllegalStateException.class, () -> DemoReplay.captureChunks(flat, far, view));
        var remoteView = ChunkTrackingView.of(new ChunkPos(64, 0), 8);
        assertThrows(IllegalStateException.class, () -> DemoReplay.captureChunks(flat, far, remoteView));

        var scenery = Stage.parse(List.of("S minecraft:stone", "@ -1024 0", "|S|", "start -1 0", "goal -1 0"));
        var distantBlock = StageTerrain.of(scenery);
        assertThrows(IllegalStateException.class, () -> DemoReplay.captureChunks(distantBlock, frames, view));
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
