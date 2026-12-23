package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.ToDoubleFunction;

import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static org.junit.jupiter.api.Assertions.*;

class AdversarialPhysicsTest {
    private static final boolean STRESS = Boolean.getBoolean("potsledge.stress");
    private static final PhysicsParams P = PhysicsParams.DEFAULT;

    private static List<PotPhysicsState> frontierSearch(PotPhysicsState start,
                                                        List<Box> terrain,
                                                        int budget,
                                                        long seed,
                                                        ToDoubleFunction<PotPhysicsState> score) {
        var random = new Random(seed);
        var pool = new ArrayList<PotPhysicsState>();
        pool.add(start.copy());
        var best = start.copy();
        double bestScore = score.applyAsDouble(best);
        var visited = new ArrayList<PotPhysicsState>();
        visited.add(best);

        for (int trial = 0; trial < budget; trial++) {
            PotPhysicsState parent = (trial % 4 == 0 ? best : pool.get(random.nextInt(pool.size()))).copy();
            int counts = 200 * (1 + random.nextInt(4));
            double angle = random.nextDouble(-Math.PI, Math.PI);
            int movingTicks = 1 + random.nextInt(4);
            int holdTicks = random.nextInt(4);
            int moveSteps = movingTicks * HammerPhysics.STEPS;
            int totalSteps = moveSteps + holdTicks * HammerPhysics.STEPS;
            double stepU = counts * Math.cos(angle) / moveSteps;
            double stepV = counts * Math.sin(angle) / moveSteps;
            for (int step = 0; step < totalSteps; step++) {
                HammerPhysics.substep(parent, terrain, step < moveSteps ? stepU : 0, step < moveSteps ? stepV : 0, P);
                assertTrue(Double.isFinite(parent.u) && Double.isFinite(parent.v),
                           "Non-finite state at trial " + trial);
                assertTrue(Double.isFinite(parent.vu) && Double.isFinite(parent.vv),
                           "Non-finite speed at trial " + trial);
                assertTrue(Math.hypot(parent.vu, parent.vv) <= HammerPhysics.MAX_POT_SPEED + 1e-6,
                           "Speed cap exceeded: " + Math.hypot(parent.vu, parent.vv));
                assertTrue(parent.length >= MIN - 1e-6 && parent.length <= MAX + 1e-6,
                           "Shaft length escaped travel: " + parent.length);
            }
            visited.add(parent);
            double candidateScore = score.applyAsDouble(parent);
            if (candidateScore > bestScore) {
                bestScore = candidateScore;
                best = parent;
            }
            if (pool.size() < 64) {
                pool.add(parent);
            } else if (candidateScore >= bestScore * .8 || random.nextInt(4) == 0) {
                pool.set(random.nextInt(pool.size()), parent);
            }
        }
        return visited;
    }

    @Test
    void searchCannotEscapeClosedStoneOrIceEnclosures() {
        int trials = STRESS ? 2500 : 250;
        double[] frictions = {P.stoneFriction(), 0.01};
        double[][] rooms = {{-3, 3, 4}, {-2.2, 2.2, 3.2}, {-4, 4, 5}};
        for (int i = 0; i < rooms.length; i++) {
            double left = rooms[i][0];
            double right = rooms[i][1];
            double roof = rooms[i][2];
            double mu = frictions[i % frictions.length];
            var box = List.of(new Box(left - 1, -1, right + 1, 0, mu, P.gripSpeed(), 1),
                              new Box(left - 1, 0, left, roof, mu, P.gripSpeed(), 2),
                              new Box(right, 0, right + 1, roof, mu, P.gripSpeed(), 3),
                              new Box(left - 1, roof, right + 1, roof + 1, mu, P.gripSpeed(), 4));
            var start = new PotPhysicsState(0, 0, 0, 0);
            start.setHeadOffset(.2, HEAD - SHOULDER);
            start.aim(start.headRelU(), start.headRelV());
            var states = frontierSearch(start, box, trials, 100L + i, s -> Math.max(Math.abs(s.u), s.v));
            for (var s : states) {
                assertTrue(s.u >= left + WIDTH * .5 - 1e-4 && s.u <= right - WIDTH * .5 + 1e-4,
                           "Escaped horizontally: u=" + s.u + " room=[" + left + "," + right + "]");
                assertTrue(s.v >= -1e-4 && s.v <= roof - TORSO_TOP + 1e-4,
                           "Escaped vertically: v=" + s.v + " roof=" + roof);
            }
        }
    }

    @Test
    void searchCannotShiftCentreOfMassInOpenAir() {
        int steps = STRESS ? 1200 : 240;
        var random = new Random(77);
        double c = P.hammerBalance();
        double massTotal = P.bodyMass() + 1;
        var s = new PotPhysicsState(0, 50, 0, 0);
        s.vu = 2.0;
        s.vv = 6.0;
        s.setHeadOffset(1.0, .5);
        s.aim(1.0, .5);

        double comU = comU(s, c, massTotal);
        double comV = comV(s, c, massTotal);
        double comVu = comVu(s, c, massTotal);
        double comVv = comVv(s, c, massTotal);
        double dt = HammerPhysics.STEP_DT;
        double keep = Math.exp(-P.airDrag() * dt);

        for (int i = 0; i < steps; i++) {
            double mu = random.nextDouble(-80, 80);
            double mv = random.nextDouble(-80, 80);
            HammerPhysics.substep(s, List.of(), mu, mv, P);
            comVu *= keep;
            comVv = (comVv - P.gravity() * dt) * keep;
            comU += comVu * dt;
            comV += comVv * dt;
            assertEquals(comU, comU(s, c, massTotal), 1e-5, "air comU drift at step " + i);
            assertEquals(comV, comV(s, c, massTotal), 1e-5, "air comV drift at step " + i);
        }
    }

    @Test
    void searchStaysBoundedAcrossComplexMultiLedgeTerrain() {
        int trials = STRESS ? 2000 : 250;
        var terrain = List.of(new Box(-20, -1, 20, 0, P.stoneFriction(), P.gripSpeed(), 1),
                              new Box(1.5, 0, 4.5, 2.0, P.stoneFriction(), P.gripSpeed(), 2),
                              new Box(3.0, 2.0, 6.0, 3.0, .02, 2.0, 3),
                              new Box(-3.0, 1.5, -1.0, 3.5, P.stoneFriction(), P.gripSpeed(), 4),
                              new Box(-0.5, 3.0, 1.5, 3.2, P.stoneFriction(), P.gripSpeed(), 5));
        var start = new PotPhysicsState(0, 0, 0, 0);
        start.setHeadOffset(.2, HEAD - SHOULDER);
        start.aim(start.headRelU(), start.headRelV());
        var states = frontierSearch(start, terrain, trials, 999L, s -> s.v + Math.hypot(s.vu, s.vv) * .1);
        assertTrue(states.size() >= trials);
    }

    private static double comU(PotPhysicsState s, double c, double total) {
        double headU = s.headU();
        double hammerU = (1 - c) * s.u + c * headU;
        return (P.bodyMass() * s.u + hammerU) / total;
    }

    private static double comV(PotPhysicsState s, double c, double total) {
        double headV = s.headV();
        double hammerV = (1 - c) * s.v + c * headV;
        return (P.bodyMass() * s.v + hammerV) / total;
    }

    private static double comVu(PotPhysicsState s, double c, double total) {
        double headVu = s.vu + s.extensionSpeed * Math.cos(s.angle) - s.omega * s.length * Math.sin(s.angle);
        double hammerVu = (1 - c) * s.vu + c * headVu;
        return (P.bodyMass() * s.vu + hammerVu) / total;
    }

    private static double comVv(PotPhysicsState s, double c, double total) {
        double headVv = s.vv + s.extensionSpeed * Math.sin(s.angle) + s.omega * s.length * Math.cos(s.angle);
        double hammerVv = (1 - c) * s.vv + c * headVv;
        return (P.bodyMass() * s.vv + hammerVv) / total;
    }
}
