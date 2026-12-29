package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FlatTrajectoryTest {
    // Keep transcendental intrinsics out of the reference so every platform sees the same bits.
    private static final PhysicsParams P = PhysicsParams.DEFAULT.with("airDrag", 0);
    private static final Box FLOOR = new Box(-10, -1, 10, 0, .175, 6.5, 1);
    private static final List<List<Box>> SCENES = List.of(List.of(),
                                                          List.of(FLOOR),
                                                          List.of(FLOOR, new Box(1.65, 0, 2.65, 4, .18, 7, 2)),
                                                          List.of(new Box(-10, -1, -.1875, 0, .175, 6.5, 3)),
                                                          List.of(new Box(-10, -1, 10, 0, .005, 2, 4),
                                                                  new Box(-2, 1.7, 2, 1.76, .19, 7, 5)),
                                                          List.of(FLOOR.asSpringy()),
                                                          List.of(FLOOR,
                                                                  new Box(-1.125, 1, -1.0625, 1.0625, .17, 6.5, 6),
                                                                  new Box(1.4, .125, 1.4125, .875, .05, 2, 7)));

    private static long fold(long h, double... values) {
        for (double v : values) {
            h = Long.rotateLeft(h, 17) * 31 + Double.doubleToRawLongBits(v);
        }
        return h;
    }

    private static long trajectory(int scene, List<Box> terrain) {
        double bodyX = 0, bodyY = scene == 5 ? 2 : 0;
        double headX = scene == 3 ? -.9 : 1.5, headY = bodyY + PotPhysicsState.SHOULDER + (scene == 3 ? .9 : 0);
        double bodyVx = scene == 4 ? -12 : 0, bodyVy = scene == 5 ? -15 : 0;
        double headVx = bodyVx, headVy = bodyVy;
        double dt = HammerPhysics.STEP_DT;
        long value = 0;
        for (int i = 0; i < 800; i++) {
            double x = headX - bodyX, y = headY - bodyY - PotPhysicsState.SHOULDER;
            double length = Math.hypot(x, y);
            double swing = i < 200 ? 0 : (i / 64 % 2 == 0 ? -14 : 22);
            double extend = i < 160 ? 0 : (i / 80 % 2 == 0 ? 20 : -35);
            var solver = new Solver(terrain, P.bodyMass(), P.hammerBalance(), 0, dt);
            solver.place(Solver.BODY, bodyX, bodyY, bodyVx, bodyVy);
            solver.place(Solver.HAMMER, headX, headY, headVx, headVy);
            solver.step(x / length,
                        y / length,
                        length,
                        swing,
                        P.swingForce() * dt,
                        extend,
                        P.extendForce() * dt,
                        extend,
                        .5,
                        P);
            bodyX = solver.px[Solver.BODY];
            bodyY = solver.py[Solver.BODY];
            headX = solver.px[Solver.HAMMER];
            headY = solver.py[Solver.HAMMER];
            bodyVx = solver.vx[Solver.BODY];
            bodyVy = solver.vy[Solver.BODY];
            headVx = solver.vx[Solver.HAMMER];
            headVy = solver.vy[Solver.HAMMER];
            var hit = solver.impact;
            value = fold(value,
                         bodyX,
                         bodyY,
                         headX,
                         headY,
                         bodyVx,
                         bodyVy,
                         headVx,
                         headVy,
                         solver.load,
                         solver.overhang,
                         hit.speed(),
                         hit.scrape(),
                         hit.potSpeed(),
                         hit.strikeBlock(),
                         hit.scrapeBlock());
        }
        return value;
    }

    @Test
    void flatContactTrajectoriesMatchTheBoxSolverBitForBit() {
        long[] reference = {1278457296579965460L, -1188088345992301523L, 2432772326296891845L, 4808989979218171640L, -3872876125602370922L, -1351519222257158438L, -6200663810421256652L};
        for (int i = 0; i < SCENES.size(); i++) {
            assertEquals(reference[i], trajectory(i, SCENES.get(i)), "scene " + i);
            var explicit = SCENES.get(i)
                                 .stream()
                                 .map(box -> box.withRises(0, 0))
                                 .toList();
            assertEquals(reference[i], trajectory(i, explicit), "zero rise " + i);
            var outside = new ArrayList<>(explicit);
            outside.add(new Box(55, -40, 56, -39, .2, 6, 30).withRises(0, .5));
            assertEquals(reference[i], trajectory(i, outside), "distant ramp " + i);
        }
    }
}
