package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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

    @ParameterizedTest
    @ValueSource(ints = {1, 4})
    void replaysRecordedRouteThroughPotDriveAndServerValidation(int framesPerTick) throws IOException {
        var stage = Stage.parse(Files.readAllLines(Path.of("demo/stage.txt")));
        var terrain = StageTerrain.of(stage);
        var route = Path.of("demo/climb.txt");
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
        int expectedTicks = 0;
        double frameDt = 0.05 / framesPerTick;
        for (int i = 0; i < moves.size(); i++) {
            var move = moves.get(i);
            if (move instanceof StageClimber.Turn turn) {
                int snaps = 0;
                while (Math.abs(Math.IEEEremainder(turn.yaw() - drive.state().plane.yawDeg(), 360)) > .5) {
                    assertTrue(++snaps <= 4, "Non-cardinal turn yaw: " + turn.yaw());
                    double delta = Math.IEEEremainder(turn.yaw() - drive.state().plane.yawDeg(), 360);
                    expectedTicks++;
                    drive.snapCardinal(delta > 0 ? 1 : -1, terrain);
                    // Wait one full tick after each snap so PacketValidation checks each 90° turn separately.
                    for (int f = 0; f < framesPerTick; f++) {
                        drive.advance(frameDt, true, 0, terrain, PhysicsParams.DEFAULT, events);
                    }
                }
            } else if (move instanceof StageClimber.Stroke stroke) {
                int totalTicks = stroke.moving() + stroke.hold();
                expectedTicks += totalTicks;
                for (int t = 0; t < totalTicks; t++) {
                    double du = t < stroke.moving() ? (double) stroke.u() / stroke.moving() : 0;
                    double dv = t < stroke.moving() ? (double) stroke.v() / stroke.moving() : 0;
                    for (int f = 0; f < framesPerTick; f++) {
                        drive.addMouse(du / framesPerTick, dv / framesPerTick);
                        drive.advance(frameDt, true, 0, terrain, PhysicsParams.DEFAULT, events);
                    }
                }
            }
            assertEquals(expectedTicks, syncTicks[0], "move=" + i);
        }
        assertEquals(2 * expectedTicks, recorded.size());
        assertTrue(syncTicks[0] > 100, "Expected substantial sync ticks, got " + syncTicks[0]);
        var s = drive.state();
        assertTrue(Double.isFinite(s.x()) && Double.isFinite(s.v) && Double.isFinite(s.z()));
        int goalZ = Stage.LANE / 2;
        assertTrue(Math.floor(s.x()) == stage.goal()
                                             .x()
                && Math.floor(s.z()) == goalZ && Math.abs(s.v - Stage.GROUND - stage.goal()
                                                                                    .y()) < .05,
                   "PotDrive replay missed summit: got (" + s.x() + "," + (s.v - Stage.GROUND) + "," + s.z()
                           + ") expected (" + stage.goal()
                                                   .x()
                           + "," + stage.goal()
                                        .y()
                           + "," + goalZ + ")");
    }
}
