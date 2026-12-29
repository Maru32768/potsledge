package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Belt;
import dev.marulabs.potsledge.physics.CollisionWorld.Belt.Face;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static dev.marulabs.potsledge.physics.Solver.*;
import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.*;

class ConveyorTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;

    private static Box floor(double left, double right, int id, double speed) {
        return new Box(left, -1, right, 0, .6, 12, id).withBelt(new Belt(Face.TOP, speed));
    }

    private static PotPhysicsState riding(double u) {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.u = u;
        s.setHeadOffset(0, 1.25);
        s.aim(0, 1.25);
        return s;
    }

    private static Solver step(PotPhysicsState s, List<Box> world) {
        Solver solver = HammerPhysics.substepWithSolver(s, world, 0, 0, P);
        SolverTest.assertWithinBudget(solver, "conveyor");
        SolverTest.assertFrictionWithinCoulombCone(solver, "conveyor");
        return solver;
    }

    @Test
    void thePotAcceleratesByFrictionUntilItMatchesTheBelt() {
        for (int speed : new int[]{-4, -1, 1, 4}) {
            var belt = floor(-12, 12, 1, speed);
            var s = riding(0);
            var terrain = List.of(belt);
            step(s, terrain);
            assertTrue(s.vu * speed > 0 && abs(s.vu) < abs(speed));
            for (int i = 1; i < 240; i++) {
                step(s, terrain);
                assertEquals(0, s.v, 1e-9);
                assertTrue(abs(s.vu) <= abs(speed) + 1e-8);
            }
            assertEquals(speed, s.vu, 1e-8);
            assertTrue(s.u * signum(speed) > .6 * abs(speed));
            var frictionless = riding(0);
            var ice = new Box(-12, -1, 12, 0, 0, 12, 1).withBelt(belt.belt());
            for (int i = 0; i < 80; i++) {
                step(frictionless, List.of(ice));
            }
            assertEquals(0, frictionless.u, 1e-9);
        }
    }

    @Test
    void equalGripAtAJoinUsesTheTileUnderThePotRegardlessOfOrder() {
        var left = floor(-3, 0, 2, -2);
        var right = floor(0, 3, 1, 2);
        var pieces = List.of(left, right);
        for (double u : new double[]{-.2, 0, .2}) {
            var s = riding(u);
            var reverse = s.copy();
            var whole = s.copy();
            step(s, pieces);
            step(reverse, pieces.reversed());
            step(whole, List.of(u < 0 ? left : right));
            assertTrue(u < 0 ? s.vu < 0 : s.vu > 0);
            assertEquals(s.vu, reverse.vu);
            assertEquals(s.vu, whole.vu);
        }
    }

    @Test
    void theSameSurfaceSpeedCarriesThePotUpAndDownEachGradeWithoutLiftingIt() {
        for (double g : new double[]{.25, .5, 1, 2}) {
            for (int speed : new int[]{-4, -2, 2, 4}) {
                for (int sign : new int[]{1, -1}) {
                    var belt = new Belt(Face.TOP, speed * sign);
                    var slope = new Box(-20, -42, 20, 20 * g, .6, 12, 71).withBelt(belt)
                                                                         .withRises(0, 40 * g * sign)
                                                                         .clipSides(-20, 20);
                    var s = new PotPhysicsState(0, g * WIDTH / 2, 0, 0);
                    s.setHeadOffset(-sign, .95);
                    s.aim(-sign, .95);
                    var terrain = List.of(slope);
                    String context = "grade=" + g + " speed=" + speed + " sign=" + sign;
                    for (int i = 0; i < 320; i++) {
                        step(s, terrain);
                        assertEquals(g * (sign * s.u + WIDTH / 2), s.v, 1e-8, context);
                    }
                    assertEquals(speed, sign * s.vu * hypot(1, g), 1e-7, context);
                    assertTrue(sign * signum(speed) * s.u * hypot(1, g) > .7 * abs(speed), context);
                    assertTrue(sign * s.tilt < 0, context);
                }
            }
        }
    }

    @Test
    void aLevelBeltTakesOverAsSoonAsThePotClearsTheTopOfAnIncline() {
        for (double grade : new double[]{.25, .5, 1, 2}) {
            for (int sign : new int[]{1, -1}) {
                for (int speed : new int[]{1, 2, 4}) {
                    var ramp = new Box(sign > 0 ? -3
                            : 0, -3 * grade, sign > 0 ? 0 : 3, 0, .6, 12, 1).withRises(0, sign * 3 * grade)
                                                                            .withBelt(new Belt(Face.TOP, sign * speed));
                    var deck = floor(sign > 0 ? 0 : -6, sign > 0 ? 6 : 0, 2, sign * speed);
                    var world = List.of(ramp, deck);
                    var pose = riding(-sign * (WIDTH / 2 + .25));
                    pose.v = -.25 * grade;
                    pose.setHeadOffset(-sign, .95);
                    pose.aim(-sign, .95);
                    var reversed = pose.copy();
                    var reverseOrder = world.reversed();
                    for (int i = 0; i < 416; i++) {
                        step(pose, world);
                        step(reversed, reverseOrder);
                        assertEquals(pose.u, reversed.u, 1e-8);
                        assertEquals(pose.v, reversed.v, 1e-8);
                    }
                    assertTrue(sign * pose.u > 0, "stuck at grade=" + grade + " speed=" + speed);
                    assertEquals(0, pose.v, 1e-8);
                    assertEquals(sign * speed, pose.vu, 1e-7);
                }
            }
        }
    }

    private static Solver skim(double initial, double speed) {
        var ledge = new Box(.5, 0, 3, SHOULDER - HEAD, .6, 1, 37).withBelt(new Belt(Face.TOP, speed));
        Solver solver = new Solver(List.of(ledge), P.bodyMass(), 1, 0, STEP_DT);
        solver.place(BODY, 0, 0, 0, 0);
        solver.place(HAMMER, 1.25, SHOULDER, initial, 0);
        solver.step(1, 0, 1.25, 0, 0, 0, 0, 0, 0, P);
        SolverTest.assertFrictionWithinCoulombCone(solver, "skim");
        return solver;
    }

    @Test
    void headGripAndScrapeUseRelativeSpeedWhileStrikesUseOnlyTheNormal() {
        for (int speed : new int[]{-4, 4}) {
            int contact = slot(HAMMER, FLOOR);
            var gripping = skim(speed, speed);
            assertEquals(.6 * P.headGrip(), gripping.friction[contact], 1e-10);
            assertEquals(speed, gripping.vx[HAMMER], 1e-9);
            assertEquals(0, gripping.impact.scrape(), 1e-9);
            var sliding = skim(0, speed);
            assertEquals(.6 * P.headSlip(), sliding.friction[contact], 1e-10);
            assertEquals((float) abs(speed - sliding.vx[HAMMER]), sliding.impact.scrape());
            assertEquals(37, sliding.impact.scrapeBlock());
            assertEquals(0, sliding.impact.speed());
        }
    }

    @Test
    void aCeilingBeltCarriesTheHeadWithoutChangingTheNormalStrike() {
        for (double grade : new double[]{-.25, .25, -.5, .5, -1, 1, -2, 2}) {
            for (double speed : new double[]{-4, 4}) {
                double x = copySign(1.5, grade), y = SHOULDER + 1;
                double bottom = y + HEAD - abs(grade) * (.4 - HEAD);
                var roof = new Box(x - .4, bottom, x + .4, 8, .6, 12, 23).withRises(.8 * grade, 0)
                                                                         .withBelt(new Belt(Face.BOTTOM, speed));
                var solver = new Solver(List.of(roof), P.bodyMass(), 1, 0, STEP_DT);
                double norm = hypot(1, grade), length = hypot(x, 1);
                solver.place(BODY, 0, 0, 0, 0);
                solver.place(HAMMER, x, y, -10 * grade / norm, 10 / norm);
                solver.step(x / length, 1 / length, length, 0, 0, 0, 0, 0, 0, P);
                assertEquals(10, solver.impact.speed());
                assertEquals(23, solver.impact.strikeBlock());
                assertEquals(0, solver.impact.scrape(), 1e-7);
                assertEquals(speed / norm, solver.vx[HAMMER], 1e-8);
                assertEquals(speed * grade / norm, solver.vy[HAMMER], 1e-8);
                SolverTest.assertFrictionWithinCoulombCone(solver, "ceiling belt");
            }
        }
    }

    @Test
    void aWallBeltOnlyPullsTheHeadWhenPressedAgainstItsFront() {
        var ground = new Box(-4, -1, 4, 0, .175, 6.5, 1);
        for (int face : new int[]{-1, 1}) {
            var wall = new Box(face > 0 ? -2 : 1.5, 0, face > 0 ? -1.5 : 2, 4, .6, 12, 2);
            for (int speed : new int[]{-2, 2}) {
                var belt = wall.withBelt(new Belt(face > 0 ? Face.RIGHT : Face.LEFT, speed));
                var back = wall.withBelt(new Belt(face > 0 ? Face.LEFT : Face.RIGHT, speed));
                var s = riding(0);
                s.setHeadOffset(-face * (1.5 - HEAD), 0);
                s.aim(s.headRelU() - face * .6, 0);
                var initial = s.copy();
                var reference = step(s.copy(), List.of(ground, wall));
                var passive = step(s.copy(), List.of(ground, back));
                var solver = step(s, List.of(ground, belt));
                int contact = slot(HAMMER, face > 0 ? LEFT : RIGHT);
                assertTrue(solver.normalImpulse[contact] > 0);
                assertEquals(reference.vy[HAMMER], passive.vy[HAMMER], 1e-12);
                assertTrue(solver.vy[HAMMER] * speed > 0);
                assertTrue((solver.vy[HAMMER] - passive.vy[HAMMER]) * speed > 0);
                assertTrue(abs(solver.vy[HAMMER]) <= abs(speed) + 1e-8);
                initial.u += face * .3;
                initial.aim(initial.headRelU(), 0);
                var free = step(initial, List.of(ground, belt));
                assertEquals(0, abs(free.tangentImpulse[contact]));
            }
        }
    }
}
