package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.marulabs.potsledge.physics.HammerPhysics.*;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.*;

class InclineTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;
    private static final double HALF = WIDTH / 2;
    private static final double[] GRADES = {-.25, .25, -.5, .5, -1, 1, -2, 2};

    private static Box plate(double grade) {
        return new Box(-8, -8 * abs(grade), 8, 8 * abs(grade), .175, 6.5, 71).withRises(16 * grade, 16 * grade);
    }

    @Test
    void extremaDoNotFillTheSpaceOnEitherSideOfTheFace() {
        for (double grade : GRADES) {
            Box plate = plate(grade);
            var clip = new TerrainClip();
            for (int x = -7; x <= 7; x++) {
                double y = x == 0 ? 0 : x * grade;
                assertEquals(y, plate.topAt(x));
                assertEquals(y, plate.bottomAt(x));
                assertTrue(clip.separation(plate, x - HEAD, y + .5, x + HEAD, y + .8) > 0);
                assertTrue(clip.separation(plate, x - HEAD, y - .8, x + HEAD, y - .5) > 0);
                assertTrue(clip.separation(plate, x - HEAD, y - HEAD, x + HEAD, y + HEAD) < 0);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> new Box(1, 0, 1, 1, .2, 6, 1).withRises(1, 1));
    }

    @Test
    void neitherMassPassesThroughEitherSideOfAZeroThicknessInclineAtFullSpeed() {
        for (double g : GRADES) {
            for (int side : new int[]{-1, 1}) {
                var terrain = List.of(plate(g));
                for (boolean head : new boolean[]{false, true}) {
                    for (double gap : new double[]{.001, .04, .23}) {
                        double r = head ? 1.35 : -1.35;
                        double x = r * side * signum(g);
                        double y = head ? -1.5 * side : 0;
                        double v = head ? g * x + side * (HEAD * (1 + abs(g)) + gap) - SHOULDER - y
                                : side > 0 ? HALF * abs(g) + gap : -TORSO_TOP - abs(g) * TORSO_WIDTH / 2 - gap;
                        var s = new PotPhysicsState(0, v, 0, 0);
                        s.setHeadOffset(x, y);
                        s.aim(x, y);
                        s.vv = -side * MAX_POT_SPEED;
                        var context = "grade=" + g + " side=" + side + " head=" + head + " gap=" + gap;
                        var solver = HammerPhysics.substepWithSolver(s, terrain, 0, 0, P);
                        SolverTest.assertWithinBudget(solver, context);
                        SolverTest.assertFrictionWithinCoulombCone(solver, context);
                        if (head) {
                            assertEquals(71, solver.impact.strikeBlock(), context);
                            assertTrue(solver.impact.speed() > 40, context);
                        } else {
                            assertTrue(solver.impact.potSpeed() > 40, context);
                        }
                        for (int i = 0; i < 8; i++) {
                            assertTrue(side * (s.headV() - g * s.headU()) >= HEAD * (1 + abs(g)) - 1e-6, context);
                            if (side > 0) {
                                assertTrue(s.v >= g * s.u + HALF * abs(g) - 1e-6, context);
                            } else {
                                assertTrue(s.v + TORSO_TOP <= g * s.u - abs(g) * TORSO_WIDTH / 2 + 1e-6, context);
                                assertTrue(s.v + HEIGHT <= g * s.u - abs(g) * HALF + 1e-6, context);
                            }
                            HammerPhysics.substep(s, terrain, 0, 0, P);
                        }
                    }
                }
            }
        }
    }

    private static PotPhysicsState pressDown(double grade) {
        var floor = new Box(-3, -1, .6, 0, 0, P.gripSpeed(), 2);
        var ramp = new Box(.75, -2, 2.25, .75 * grade, P.stoneFriction(), P.gripSpeed(), 1).withRises(0, 1.5 * grade);
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1.5 - HEAD, HEAD - SHOULDER);
        s.aim(s.headRelU() + .5, s.headRelV() - .25);
        HammerPhysics.substep(s, List.of(floor, ramp), 0, 0, P);
        return s;
    }

    @Test
    void aNearlySidewaysCrossingStillAllowsAPushOffTheFloor() {
        var flat = pressDown(0);
        assertTrue(flat.vv > .1);
        assertTrue(pressDown(.25).vv > 0);
        assertTrue(pressDown(.5).vv > 0);
        assertEquals(0, pressDown(1).vv, 1e-8);
        for (double grade : new double[]{1e-9, 1e-7, 1e-6}) {
            var crossing = pressDown(grade);
            assertEquals(flat.vu, crossing.vu, 1e-5);
            assertEquals(flat.vv, crossing.vv, 1e-5);
        }
    }

    @Test
    void pressingAHammerAgainstASteepRampUsesTheGroundedWallResponse() {
        var floor = new Box(-9, -1, 9, 0, 0, P.gripSpeed(), 1);
        for (int side : new int[]{-1, 1}) {
            var wall = new Box(side > 0 ? 1.5 : -3, -1, side > 0 ? 3 : -1.5, 4, P.stoneFriction(), P.gripSpeed(), 2);
            var ramp = new Box(side > 0 ? .75 : -3,
                               -1,
                               side > 0 ? 3 : -.75,
                               SHOULDER - HEAD + 3,
                               P.stoneFriction(),
                               P.gripSpeed(),
                               2).withRises(0, 4.5 * side);
            for (double push : new double[]{.01, .1, .5, 1}) {
                var s = new PotPhysicsState(0, 0, 0, 0);
                s.setHeadOffset(side * (1.5 - HEAD), 0);
                s.aim(s.headRelU() + side * push, 0);
                var reference = s.copy();
                HammerPhysics.substep(reference, List.of(floor, wall), 0, 0, P);
                var solver = HammerPhysics.substepWithSolver(s, List.of(floor, ramp), 0, 0, P);
                var context = "side=" + side + " push=" + push;
                SolverTest.assertWithinBudget(solver, context);
                SolverTest.assertFrictionWithinCoulombCone(solver, context);
                assertTrue(side * s.vu < 0, context);
                assertEquals(reference.vu, s.vu, 1e-8, context);
                assertEquals(reference.load, s.load, 1e-6, context);
                assertEquals(reference.headU(), s.headU(), 1e-8, context);
                assertEquals(reference.headV(), s.headV(), 1e-8, context);
            }
        }
    }

    @Test
    void downhillDragCannotReverseTheSupportAngleAtTheFootOfASteepRamp() {
        var floor = new Box(-8, -2, 8, 0, P.stoneFriction(), P.gripSpeed(), 1);
        for (int sign : new int[]{1, -1}) {
            var ramp = new Box(-4, -10, 4, 8, P.stoneFriction(), P.gripSpeed(), 2).withRises(0, sign * 16);
            var moving = new PotPhysicsState(0, 2 * HALF, 0, 0);
            moving.vu = 5 * sign;
            moving.vv = 10;
            moving.setHeadOffset(-sign, 1);
            moving.aim(-sign, 1);
            var entering = moving.copy();
            entering.u = -sign * (HALF + .002 * sqrt(5) / 2);
            entering.v = entering.vv = 0;
            entering.vu = sign * 10;
            HammerPhysics.substep(entering, List.of(floor, ramp), 0, 0, P);
            assertTrue(entering.load > 0);
            assertEquals(0, entering.slopeAngle, 1e-10);
            HammerPhysics.substep(moving, List.of(ramp), 0, 0, P);
            assertTrue(moving.vv > 0);
            assertEquals(0, moving.load, 1e-10);
        }
    }

    @Test
    void aSidewaysSweepAlsoStopsAtAPlate() {
        for (double grade : GRADES) {
            var s = new PotPhysicsState(0, HALF * abs(grade) + .01, 0, 0);
            s.setHeadOffset(-signum(grade), 1);
            s.aim(s.headRelU(), s.headRelV());
            s.vu = copySign(MAX_POT_SPEED, grade);
            var hit = HammerPhysics.substep(s, List.of(plate(grade)), 0, 0, P);
            assertTrue(hit.potSpeed() > 25, "grade=" + grade);
            assertTrue(s.v >= grade * s.u + HALF * abs(grade) - 1e-6);
            assertTrue(hypot(s.u, s.v - HALF * abs(grade) - .01) <= MAX_POT_SPEED * STEP_DT + 1e-7);
        }
    }

    @Test
    void recoveringATurnOverlapFollowsTheNormalAndNeverLaunchesThePot() {
        for (double grade : GRADES) {
            var s = new PotPhysicsState(0, abs(grade) * HALF - .015, 0, 0);
            s.setHeadOffset(-signum(grade), 1);
            s.aim(s.headRelU(), s.headRelV());
            s.vv = P.gravity() * STEP_DT;
            double y = s.v;
            HammerPhysics.substep(s, List.of(plate(grade)), 0, 0, P);
            assertTrue(s.u * grade < 0 && s.v > y);
            assertEquals(0, s.u + grade * (s.v - y), 1e-6);
            assertTrue(hypot(s.vu, s.vv) < .1);
            assertEquals(s.u * grade + abs(grade) * HALF, s.v, 1e-7);
        }
    }

    @Test
    void fittingTheHeadIgnoresTheEmptyPortionOfTheEnvelope() {
        var ramp = new Box(0, 0, 3, 3, .175, 6.5, 1).withRises(0, 3);
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1, 1);
        s.extensionSpeed = 2;
        HammerPhysics.fitToPlane(s, pose -> List.of(ramp));
        assertEquals(2, s.extensionSpeed);
        assertEquals(1, s.headU(), 1e-9);
        s.setHeadOffset(2, 0);
        HammerPhysics.fitToPlane(s, pose -> List.of(ramp));
        assertEquals(0, s.extensionSpeed);
        assertTrue(s.headV() - HEAD >= s.headU() + HEAD - 1e-7);
    }

    @Test
    void currentGradeIsReprojectedWhenThePlaneTurns() {
        var s = new PotPhysicsState(0, HALF * .5, 0, 0);
        CollisionWorld ridge = pose -> {
            double grade = .5 * pose.plane.ux();
            double height = HALF * (.5 - abs(grade));
            return List.of(new Box(-4, -4, 4, height + 4 * abs(grade), .175, 6.5, 1).withRises(0, 8 * grade));
        };
        HammerPhysics.substep(s, ridge.slice(s), 0, 0, P);
        assertEquals(.5, tan(s.slopeAngle), 1e-10);
        for (double yaw : new double[]{60, 150, 90, 0, -135, 180}) {
            PotDrive.turnTo(s, yaw, ridge);
            assertEquals(.5 * cos(toRadians(yaw)), tan(s.slopeAngle), 1e-10, "yaw=" + yaw);
        }
    }
}
