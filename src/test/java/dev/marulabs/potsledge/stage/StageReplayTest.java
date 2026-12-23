package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StageReplayTest {
    private static final StageClimber.Stroke SETTLE = new StageClimber.Stroke(0, 0, 0, 12);

    private static List<StageClimber.Move> loadMoves(Path file) throws IOException {
        var moves = new ArrayList<StageClimber.Move>();
        for (String line : Files.readAllLines(file)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] word = line.split(" ", -1);
            if (word[0].equals("turn")) {
                moves.add(new StageClimber.Turn(Integer.parseInt(word[1])));
            } else {
                moves.add(new StageClimber.Stroke(Integer.parseInt(word[0]),
                                                  Integer.parseInt(word[1]),
                                                  Integer.parseInt(word[2]),
                                                  Integer.parseInt(word[3])));
            }
        }
        return moves;
    }

    private static boolean staysAt(PotPhysicsState s, CollisionWorld terrain, int x, int y, int z) {
        var next = s.copy();
        for (int i = 0; i < SETTLE.hold() * HammerPhysics.STEPS; i++) {
            HammerPhysics.substep(next, terrain.slice(next), 0, 0, PhysicsParams.DEFAULT);
            boolean atTarget = Math.floor(next.x()) == x && Math.floor(next.z()) == z
                    && Math.abs(next.v - Stage.GROUND - y) < .001 && next.load > 0
                    && Math.hypot(next.vu, next.vv) < .05;
            if (!atTarget) {
                return false;
            }
        }
        return true;
    }

    @Test
    void replaysRecordedRouteToSummit() throws IOException {
        var stage = Stage.parse(Files.readAllLines(Path.of("demo/stage.txt")));
        var terrain = StageTerrain.of(stage);
        var moves = loadMoves(Path.of("demo/climb.txt"));
        var state = terrain.start();
        var targets = new ArrayList<int[]>();
        for (var turn : stage.turns()) {
            targets.add(new int[]{turn.x(), turn.y(), turn.z()});
        }
        targets.add(new int[]{stage.goal()
                                   .x(), stage.goal()
                                              .y(), Stage.LANE / 2});
        int leg = 0;
        for (int i = 0; i < moves.size(); i++) {
            var move = moves.get(i);
            if (move instanceof StageClimber.Turn turn) {
                int[] target = targets.get(leg);
                assertTrue(staysAt(state, terrain, target[0], target[1], target[2]),
                           "Move " + i + ": turn before resting at leg " + leg + " pos=(" + state.x() + ","
                                   + (state.v - Stage.GROUND) + "," + state.z() + ")");
                turn.play(state, terrain);
                leg++;
            } else {
                move.play(state, terrain);
            }
        }
        assertEquals(targets.size() - 1, leg, "Expected to complete every turn leg");
        int[] goal = targets.get(leg);
        assertTrue(staysAt(state, terrain, goal[0], goal[1], goal[2]),
                   "Final pose missed summit (" + goal[0] + "," + goal[1] + "," + goal[2] + "): got (" + state.x() + ","
                           + (state.v - Stage.GROUND) + "," + state.z() + ")");
    }

    @Test
    void replaysRecordedRouteThroughPotDriveAndServerValidation() throws IOException {
        var stage = Stage.parse(Files.readAllLines(Path.of("demo/stage.txt")));
        var terrain = StageTerrain.of(stage);
        var moves = loadMoves(Path.of("demo/climb.txt"));
        var drive = new PotDrive(terrain.start());
        State[] last = {drive.pose()};
        int[] syncTicks = {0};
        var events = new PotDrive.Events() {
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
        double frameDt = 0.05 / 4.0;
        for (int i = 0; i < moves.size(); i++) {
            var move = moves.get(i);
            if (move instanceof StageClimber.Turn turn) {
                int snaps = 0;
                while (Math.abs(Math.IEEEremainder(turn.yaw() - drive.state().plane.yawDeg(), 360)) > .5) {
                    assertTrue(++snaps <= 4, "Non-cardinal turn yaw: " + turn.yaw());
                    double delta = Math.IEEEremainder(turn.yaw() - drive.state().plane.yawDeg(), 360);
                    drive.snapCardinal(delta > 0 ? 1 : -1, terrain);
                    // Wait one full tick after each snap so PacketValidation checks each 90° turn separately.
                    for (int f = 0; f < 4; f++) {
                        drive.advance(frameDt, true, 0, terrain, PhysicsParams.DEFAULT, events);
                    }
                }
            } else if (move instanceof StageClimber.Stroke stroke) {
                int totalTicks = stroke.moving() + stroke.hold();
                for (int t = 0; t < totalTicks; t++) {
                    double du = t < stroke.moving() ? (double) stroke.u() / stroke.moving() : 0;
                    double dv = t < stroke.moving() ? (double) stroke.v() / stroke.moving() : 0;
                    for (int f = 0; f < 4; f++) {
                        drive.addMouse(du / 4.0, dv / 4.0);
                        drive.advance(frameDt, true, 0, terrain, PhysicsParams.DEFAULT, events);
                    }
                }
            }
        }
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
