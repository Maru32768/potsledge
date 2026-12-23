package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static org.junit.jupiter.api.Assertions.*;

class RobustnessTest {
    private static final PhysicsParams RECORDED = AcceptanceTest.MEASURED.with("mouseSensitivity", 1.926);
    private static final PhysicsParams DEFAULT = PhysicsParams.DEFAULT;

    private static double launchApex(PhysicsParams params,
                                     double counts,
                                     double seconds,
                                     double startOffset,
                                     int shift) {
        var floor = List.of(new Box(-100, -1, 100, 0, params.stoneFriction(), params.gripSpeed(), 1));
        var s = new PotPhysicsState(startOffset, 0, 0, 0);
        double len = .94;
        double ang = Math.toRadians(-78);
        s.setHeadOffset(len * Math.cos(ang), len * Math.sin(ang));
        s.aim(s.headRelU(), s.headRelV());
        for (int i = 0; i < 160; i++) {
            HammerPhysics.substep(s, floor, 0, 0, params);
        }
        int moving = Math.max(1, (int) Math.round(seconds / STEP_DT) + shift);
        double peak = s.v;
        for (int i = 0; i < moving + 320; i++) {
            double mv = i < moving ? -counts / moving : 0;
            HammerPhysics.substep(s, floor, 0, mv, params);
            peak = Math.max(peak, s.v);
        }
        return peak;
    }

    private static double rowDistance(PhysicsParams params,
                                      double counts,
                                      double seconds,
                                      double startOffset,
                                      int shift) {
        var floor = List.of(new Box(-100, -1, 100, 0, params.stoneFriction(), params.gripSpeed(), 1));
        var s = new PotPhysicsState(startOffset, 0, 0, 0);
        double len = 1.55;
        double ang = Math.toRadians(-35);
        s.setHeadOffset(len * Math.cos(ang), len * Math.sin(ang));
        s.aim(s.headRelU(), s.headRelV());
        for (int i = 0; i < 160; i++) {
            HammerPhysics.substep(s, floor, 0, 0, params);
        }
        int moving = Math.max(1, (int) Math.round(seconds / STEP_DT) + shift);
        double initialU = s.u;
        for (int i = 0; i < moving + 320; i++) {
            double mu = i < moving ? -counts / moving : 0;
            HammerPhysics.substep(s, floor, mu, 0, params);
        }
        return s.u - initialU;
    }

    @Test
    void downwardLaunchKeepsHighMarginUnderSmallPerturbations() {
        int passed = 0;
        int trials = 25;
        var random = new Random(17);
        for (int i = 0; i < trials; i++) {
            double countScale = 1.0 + random.nextDouble(-.03, .03);
            double offset = random.nextDouble(-.02, .02);
            int shift = random.nextInt(-2, 3);
            double apex = launchApex(RECORDED, 830 * countScale, .125, offset, shift);
            assertTrue(Double.isFinite(apex));
            if (apex > 3.2) {
                passed++;
            }
        }
        assertTrue(passed >= 23, "Only " + passed + "/" + trials + " perturbed launches stayed above 3.2 blocks");
    }

    @Test
    void floorRowStaysConsistentUnderSmallPerturbations() {
        int passed = 0;
        int trials = 25;
        var random = new Random(29);
        for (int i = 0; i < trials; i++) {
            double countScale = 1.0 + random.nextDouble(-.03, .03);
            double offset = random.nextDouble(-.02, .02);
            int shift = random.nextInt(-2, 3);
            double dist = rowDistance(RECORDED, 400 * countScale, .1, offset, shift);
            assertTrue(Double.isFinite(dist));
            if (dist > 1.5 && dist < 3.8) {
                passed++;
            }
        }
        assertTrue(passed >= 22, "Only " + passed + "/" + trials + " perturbed rows landed in (1.5, 3.8)");
    }

    @Test
    void boundaryStrokesFromSpecStayFiniteAndBoundedOnMeasuredAndDefault() {
        double[][] boundaries = {{415, .125}, {830, .375}, {600, .3}, {600, .5}};
        for (PhysicsParams params : List.of(RECORDED, DEFAULT)) {
            for (double[] spec : boundaries) {
                for (double scale : new double[]{.95, 1.0, 1.05}) {
                    double apex = launchApex(params, spec[0] * scale, spec[1], 0, 0);
                    assertTrue(Double.isFinite(apex) && apex >= 0 && apex < 12,
                               "Unstable apex=" + apex + " for counts=" + spec[0] + " s=" + spec[1] + " scale="
                                       + scale);
                }
            }
        }
    }
}
