package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.SolverBudget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StageReplayTest {
    @Test
    void replaysRecordedRouteToSummit() throws IOException {
        var stage = Stage.parse(Files.readAllLines(Path.of("demo/stage.txt")));
        var terrain = StageTerrain.of(stage);
        assertTrue(StageClimber.forStage(stage, terrain, 1, 0)
                               .replay(Path.of("demo/climb.txt"), terrain, null),
                   "Recorded climb missed a turn or the summit");
    }

    @Test
    void recordedRouteSettlesWithinTheSolverBudget(@TempDir Path dir) throws IOException {
        settlesWithinTheSolverBudget(Stage.parse(Files.readAllLines(Path.of("demo/stage.txt"))),
                                     Path.of("demo/climb.txt"));
        settlesWithinTheSolverBudget(RouteRecorderTest.PAD,
                                     RouteRecorderTest.record(RouteRecorderTest.PAD, dir.resolve("climb.txt")));
    }

    private static void settlesWithinTheSolverBudget(Stage stage, Path route) throws IOException {
        var terrain = StageTerrain.of(stage);
        var moves = StageClimber.loadRoute(route);
        assertNotNull(moves, "Recorded climb contains malformed lines");
        var s = terrain.start();
        int spare = Integer.MAX_VALUE, played = 0;
        State sampled = null;
        for (var move : moves) {
            var parts = mouse(move);
            if (parts.isEmpty()) {
                move.play(s, terrain);
            }
            for (var part : parts) {
                for (int i = 0; i < part.substeps(); i++) {
                    spare = Math.min(spare,
                                     SolverBudget.substep(s,
                                                          terrain.slice(s),
                                                          part.u() / part.shares(),
                                                          part.v() / part.shares(),
                                                          PhysicsParams.DEFAULT));
                    if (++played % (HammerPhysics.STEPS / 2) == 0) {
                        sampled = new PotDrive(s).pose();
                    }
                }
            }
        }
        // The loop above repeats Mouse.play, so it has to pass through the last frame of the recording.
        assertEquals(DemoReplay.frames(stage, terrain, route)
                               .getLast(),
                     sampled);
        assertTrue(spare >= 2, "A substep of the recorded climb left only " + spare + " solves");
    }

    private static List<StageClimber.Mouse> mouse(StageClimber.Move move) {
        return switch (move) {
            case StageClimber.Stroke stroke -> stroke.parts();
            case StageClimber.Mouse mouse -> List.of(mouse);
            case StageClimber.Turn turn -> List.of();
            case StageClimber.Yaw yaw -> List.of();
        };
    }

    @Test
    void replaysAPlayersClimbThroughPotDriveAndServerValidation(@TempDir Path dir) throws IOException {
        var stage = RouteRecorderTest.PAD;
        replayWithDriver(stage, RouteRecorderTest.record(stage, dir.resolve("climb.txt")), 1);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 4})
    void replaysRecordedRouteThroughPotDriveAndServerValidation(int framesPerTick) throws IOException {
        var stage = Stage.parse(Files.readAllLines(Path.of("demo/stage.txt")));
        int ticks = replayWithDriver(stage, Path.of("demo/climb.txt"), framesPerTick);
        assertTrue(ticks > 100, "Expected substantial sync ticks, got " + ticks);
    }

    @Test
    void halfTurnsVisitTheIntermediatePlaneAndRepeatedYawWaitsOneTick(@TempDir Path dir) throws IOException {
        var stage = Stage.parse(List.of("start 0 0", "turn 0 0 1 180", "turn 0 0 1 0", "turn 0 0 1 0", "goal 0 0"));
        var route = Files.writeString(dir.resolve("climb.txt"),
                                      "0 0 0 20\nturn 180\n0 0 0 10\nturn 0\n0 0 0 10\nturn 0\n0 0 0 10\n");
        var frames = DemoReplay.frames(stage, StageTerrain.of(stage), route);
        assertEquals(110, frames.size());
        assertEquals(90,
                     frames.get(40)
                           .yaw());
        assertEquals(180,
                     frames.get(42)
                           .yaw());
        assertEquals(90,
                     frames.get(64)
                           .yaw());
        assertEquals(0,
                     frames.get(66)
                           .yaw());
        assertEquals(55, replayWithDriver(stage, route, 4));
    }

    private static int replayWithDriver(Stage stage, Path route, int framesPerTick) throws IOException {
        var terrain = StageTerrain.of(stage);
        var moves = StageClimber.loadRoute(route);
        assertNotNull(moves, "Recorded climb contains malformed lines");
        var recorded = DemoReplay.frames(stage, terrain, route);
        assertFalse(recorded.isEmpty());
        var drive = new PotDrive(terrain.start());
        State[] last = {drive.pose()};
        int[] syncTicks = {0};
        var events = new PotDrive.Events() {
            @Override
            public void onSubstep(PotPhysicsState now, HammerPhysics.Impact hit, int stepOfTick) {
                if (stepOfTick == HammerPhysics.STEPS / 2 || stepOfTick == HammerPhysics.STEPS) {
                    int frame = syncTicks[0] * 2 + (stepOfTick == HammerPhysics.STEPS ? 1 : 0);
                    assertEquals(recorded.get(frame), new PotDrive(now).pose(), "frame=" + frame);
                }
            }

            @Override
            public void onSyncTick(State synced) {
                String at = "syncTick=" + syncTicks[0] + " " + last[0] + " -> " + synced;
                assertTrue(PacketValidation.valid(synced, true, last[0].x(), last[0].y(), last[0].z(), last[0].yaw()),
                           at);
                if (synced.strike() != null) {
                    assertTrue(synced.strike()
                                     .matchesPose(last[0].yaw(), synced),
                               at);
                }
                last[0] = synced;
                syncTicks[0]++;
            }
        };
        int expectedSubsteps = 0;
        double smoothTurn = 0;
        double frameDt = 0.05 / framesPerTick;
        for (int i = 0; i < moves.size(); i++) {
            var move = moves.get(i);
            if (move instanceof StageClimber.Turn turn) {
                int snaps = 0;
                do {
                    double delta = Math.IEEEremainder(turn.yaw() - drive.state().plane.yawDeg(), 360);
                    if (Math.abs(delta) > .5) {
                        assertTrue(++snaps <= 4, "Non-cardinal turn yaw: " + turn.yaw());
                        drive.snapCardinal(delta > 0 ? 1 : -1, terrain);
                    }
                    // Wait one full tick after each snap so PacketValidation checks each 90° turn separately.
                    // A repeated heading marks a waypoint without sending another snap.
                    expectedSubsteps += HammerPhysics.STEPS;
                    for (int f = 0; f < framesPerTick; f++) {
                        drive.advance(frameDt, true, 0, terrain, PhysicsParams.DEFAULT, events);
                    }
                } while (Math.abs(Math.IEEEremainder(turn.yaw() - drive.state().plane.yawDeg(), 360)) > .5);
            } else if (move instanceof StageClimber.Stroke stroke) {
                int totalTicks = stroke.moving() + stroke.hold();
                expectedSubsteps += totalTicks * HammerPhysics.STEPS;
                for (int t = 0; t < totalTicks; t++) {
                    double du = t < stroke.moving() ? (double) stroke.u() / stroke.moving() : 0;
                    double dv = t < stroke.moving() ? (double) stroke.v() / stroke.moving() : 0;
                    for (int f = 0; f < framesPerTick; f++) {
                        drive.addMouse(du / framesPerTick, dv / framesPerTick);
                        drive.advance(frameDt, true, 0, terrain, PhysicsParams.DEFAULT, events);
                    }
                }
            } else if (move instanceof StageClimber.Yaw yaw) {
                double delta = Math.IEEEremainder(yaw.degrees() - drive.state().plane.yawDeg(), 360);
                // A held key turns the plane by less than half a degree a substep, and a quarter-turn key by more.
                if (Math.abs(delta) < .5) {
                    smoothTurn = Math.copySign(PotPhysicsState.MAX_SMOOTH_TURN_DEG_PER_SEC, delta);
                } else {
                    drive.snapCardinal(delta > 0 ? 1 : -1, terrain);
                }
            } else if (move instanceof StageClimber.Mouse mouse) {
                expectedSubsteps += mouse.substeps();
                for (int substep = 0; substep < mouse.substeps(); substep++) {
                    drive.addMouse(mouse.u() / mouse.shares(), mouse.v() / mouse.shares());
                    drive.advance(HammerPhysics.STEP_DT, true, smoothTurn, terrain, PhysicsParams.DEFAULT, events);
                    smoothTurn = 0;
                }
            }
            assertEquals(expectedSubsteps / HammerPhysics.STEPS, syncTicks[0], "move=" + i);
        }
        assertEquals(expectedSubsteps / (HammerPhysics.STEPS / 2), recorded.size());
        var s = drive.state();
        assertTrue(Double.isFinite(s.x()) && Double.isFinite(s.v) && Double.isFinite(s.z()));
        int goalZ = Stage.LANE / 2;
        boolean atSummit = StageClimber.recorded(moves) ? StageClimber.forStage(stage, terrain, 1, 0)
                                                                      .forPlayer()
                                                                      .atGoal(s)
                : Math.floor(s.x()) == stage.goal()
                                            .x()
                        && Math.floor(s.z()) == goalZ;
        assertTrue(atSummit && Math.abs(s.v - Stage.GROUND - stage.goal()
                                                                  .y()) < .05,
                   "PotDrive replay missed summit: got (" + s.x() + "," + (s.v - Stage.GROUND) + "," + s.z()
                           + ") expected (" + stage.goal()
                                                   .x()
                           + "," + stage.goal()
                                        .y()
                           + "," + goalZ + ")");
        return syncTicks[0];
    }
}
