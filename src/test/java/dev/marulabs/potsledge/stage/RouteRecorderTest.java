package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RouteRecorderTest {
    static final Stage PAD = Stage.parse(List.of("start 0 0", "turn 0 0 1 90", "goal 0 0"));
    private static final PotDrive.Events QUIET = new PotDrive.Events() {
    };

    private static final class Player {
        private final RouteRecorder recorder;
        private final StageTerrain terrain;
        private final PotDrive drive;

        Player(Stage stage) {
            recorder = new RouteRecorder(stage);
            terrain = StageTerrain.of(stage);
            drive = new PotDrive(terrain.start());
            drive.record(recorder);
            drive.reset(start(0), terrain);
        }

        private State start(double aside) {
            var start = terrain.start();
            start.u = aside;
            return new PotDrive(start).pose();
        }

        private void idle(double seconds) {
            for (int i = 0; i < seconds * 100; i++) {
                drive.advance(.01, true, 0, terrain, PhysicsParams.DEFAULT, QUIET);
            }
        }

        // Swings about with frames, counts and turns as uneven as a player's.
        private void play(double seconds, double fps, Random random) {
            double angle = 0, speed = 0, held = 0;
            for (double time = 0; time < seconds;) {
                double dt = Math.max(.0005, (1 + .4 * random.nextGaussian()) / fps);
                if (random.nextInt(20) == 0) {
                    angle = random.nextDouble() * 2 * Math.PI;
                    speed = random.nextInt(3) == 0 ? 0 : 6000 * random.nextDouble();
                    held = random.nextInt(4) == 0
                            ? PotPhysicsState.MAX_SMOOTH_TURN_DEG_PER_SEC * (random.nextInt(3) - 1) : 0;
                }
                if (random.nextInt(80) == 0) {
                    drive.snapCardinal(random.nextBoolean() ? 1 : -1, terrain);
                }
                // Some mice report fractions of a count.
                double part = random.nextInt(10) == 0 ? .3 : 0;
                drive.addMouse(Math.rint(speed * dt * Math.cos(angle)) + part,
                               -Math.rint(speed * dt * Math.sin(angle)));
                drive.advance(dt, random.nextInt(50) > 0, held, terrain, PhysicsParams.DEFAULT, QUIET);
                time += dt;
            }
        }
    }

    // Both kinds of turn and a nudge of the hammer, without leaving the pad. It ends between two video frames,
    // as most climbs do.
    static Path record(Stage stage, Path file) throws IOException {
        var player = new Player(stage);
        player.idle(.5);
        player.drive.snapCardinal(1, player.terrain);
        player.drive.addMouse(7, 31);
        player.drive.advance(.017, true, 0, player.terrain, PhysicsParams.DEFAULT, QUIET);
        player.drive.advance(.033, true, 120, player.terrain, PhysicsParams.DEFAULT, QUIET);
        assertFalse(player.recorder.save(file), "saved before the pot had rested");
        player.idle(1.51);
        assertTrue(player.recorder.save(file));
        return file;
    }

    @Test
    void savesARouteThatReplaysToTheSameState(@TempDir Path dir) throws IOException {
        var file = record(PAD, dir.resolve("climb.txt"));
        var moves = StageClimber.loadRoute(file);
        assertNotNull(moves);
        assertEquals(1 + 11,
                     moves.stream()
                          .filter(move -> move instanceof StageClimber.Yaw)
                          .count());
        var frames = DemoReplay.frames(PAD, StageTerrain.of(PAD), file);
        assertFalse(frames.isEmpty());
        assertEquals(90 + 11 * .375,
                     frames.getLast()
                           .yaw());
    }

    @ParameterizedTest
    @ValueSource(ints = {30, 60, 144, 240, 1000})
    void followsAPlayerExactlyAtAnyFrameRate(int fps) throws IOException {
        var course = new Player(Stage.parse(Files.readAllLines(Path.of("demo/stage.txt"))));
        course.play(30, fps, new Random(fps));
        assertTrue(course.recorder.recording(), "the twin parted from the pot");
    }

    @Test
    void readsBackEveryInputAsItWasPlayed() {
        for (var move : List.of(new StageClimber.Mouse(-3, 0, 3, 3),
                                new StageClimber.Mouse(1 / 3.0, -1e-9, 7, 2),
                                new StageClimber.Mouse(3e9, 1e300, 1, 1),
                                new StageClimber.Yaw(-90),
                                new StageClimber.Yaw(90 - .1))) {
            assertEquals(move, StageClimber.Move.parse(StageClimber.line(move)));
        }
        for (String invalid : List.of("mouse 1 2 3",
                                      "mouse 1 2 0 1",
                                      "mouse 1 2 1 0",
                                      "mouse NaN 2 1 1",
                                      "mouse 1 Infinity 1 1",
                                      "mouse 1 2 1 1 extra",
                                      "yaw",
                                      "yaw NaN",
                                      "yaw 90 extra")) {
            assertNull(StageClimber.Move.parse(invalid), invalid);
        }
    }

    @Test
    void stopsWhenTheReplayWouldPartFromThePotAndStartsAgainAtTheStart(@TempDir Path dir) throws IOException {
        var player = new Player(PAD);
        assertTrue(player.recorder.recording());
        player.drive.addMouse(300, 300);
        player.drive.advance(.05, true, 0, player.terrain, PhysicsParams.DEFAULT.with("swingForce", 100), QUIET);
        assertFalse(player.recorder.recording(), "other physics");
        player.idle(2);
        assertFalse(player.recorder.save(dir.resolve("climb.txt")));

        player.drive.reset(player.start(.25), player.terrain);
        assertFalse(player.recorder.recording(), "another start");
        player.drive.reset(player.start(0), player.terrain);
        assertTrue(player.recorder.recording());
    }

    @Test
    void goesBackToAFootholdAndForgetsWhatCameAfter(@TempDir Path dir) throws IOException {
        var stage = Stage.parse(List.of("start 0 0", "goal 0 0"));
        var player = new Player(stage);
        var random = new Random(3);
        player.idle(.503);
        var first = player.drive.state()
                                .copy();
        for (int round = 0; round < 5; round++) {
            for (int tries = 0; tries < 50 && apart(player.drive.state(), first) < 6; tries++) {
                player.play(1, 144, random);
            }
            player.drive.addMouse(3, 5);
            player.idle(1.2);
            goBackTo(first, player);
            assertTrue(player.recorder.recording());
            player.play(.3, 144, random);
        }
        goBackTo(first, player);
        player.idle(1.51);
        var file = dir.resolve("climb.txt");
        assertTrue(player.recorder.save(file));
        var frames = DemoReplay.frames(stage, StageTerrain.of(stage), file);
        assertTrue(frames.size() < 100, "kept " + frames.size() + " frames of what was cut");
        assertTrue(frames.stream()
                         .allMatch(frame -> Math.hypot(frame.x() - first.x(), frame.z() - first.z()) < .5));
    }

    private static void goBackTo(PotPhysicsState foothold, Player player) {
        PotPhysicsState to;
        do {
            to = player.recorder.goBack();
            assertNotNull(to);
            // A correction carries the pose in floats, and only roughly where the pot is to go.
            player.drive.reset(new PotDrive(to).pose(), player.terrain);
            assertEquals(to.targetU, player.drive.state().targetU);
        } while (apart(to, foothold) > .5);
    }

    private static double apart(PotPhysicsState a, PotPhysicsState b) {
        return Math.hypot(a.x() - b.x(), a.z() - b.z());
    }

    @Test
    void goesBackToTheClimbAfterMountingElsewhere() {
        var player = new Player(PAD);
        assertNull(player.recorder.goBack(), "nowhere to go back to yet");
        player.idle(1);
        player.drive.reset(player.start(.25), player.terrain);
        assertFalse(player.recorder.recording());
        assertNotNull(player.recorder.goBack());
        player.drive.reset(player.start(.25), player.terrain);
        assertTrue(player.recorder.recording());
        player.idle(1);
        assertTrue(player.recorder.recording());
    }

    @Test
    void aReturnWaitsForItsOwnReset() {
        var player = new Player(PAD);
        player.idle(1);
        assertNotNull(player.recorder.goBack());
        assertNull(player.recorder.goBack(), "a second press before the pot is back");
        player.drive.reset(player.start(4), player.terrain);
        assertFalse(player.recorder.recording(), "a reset elsewhere is not the return");
        assertEquals(4.5,
                     player.drive.state()
                                 .x());
        assertNotNull(player.recorder.goBack());
        player.drive.reset(player.start(0), player.terrain);
        assertTrue(player.recorder.recording());
    }

    @Test
    void savesNothingAwayFromTheSummit(@TempDir Path dir) throws IOException {
        var player = new Player(Stage.parse(List.of("start 0 0", "goal 4 0")));
        player.idle(2);
        assertTrue(player.recorder.recording());
        assertFalse(player.recorder.save(dir.resolve("climb.txt")));
        var near = new Player(Stage.parse(List.of("start 0 0", "goal 3 0")));
        near.idle(2);
        assertTrue(near.recorder.save(dir.resolve("climb.txt")));
    }
}
