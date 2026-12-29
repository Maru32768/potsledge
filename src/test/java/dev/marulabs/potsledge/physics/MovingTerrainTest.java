package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Belt;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static dev.marulabs.potsledge.physics.Solver.*;
import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.*;

final class MovingTerrainTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;
    private static final Box DECK = new Box(-6, -.125, 6, 0, .6, 12, 17);

    private static PotPhysicsState upright(double y) {
        var pose = new PotPhysicsState(0, y, 0, 0);
        pose.setHeadOffset(0, 1.2);
        pose.aim(0, 1.2);
        return pose;
    }

    private static Solver step(PotPhysicsState pose, List<Box> terrain) {
        var solver = HammerPhysics.substepWithSolver(pose, terrain, 0, 0, P);
        SolverTest.assertWithinBudget(solver, "moving terrain");
        SolverTest.assertFrictionWithinCoulombCone(solver, "moving terrain");
        return solver;
    }

    @Test
    void anApproachingLiftCanHitARestingPotBeforeTheEndOfTheStep() {
        var pose = upright(.005);
        var solver = step(pose, List.of(DECK.withVelocity(0, 4)));
        assertEquals(4 * STEP_DT, pose.v, 1e-8);
        assertEquals(4, pose.vv, 1e-8);
        assertEquals(4, solver.impact.potSpeed(), .1);
        assertEquals(0, solver.impact.speed());
        for (int i = 1; i <= 64; i++) {
            step(pose,
                 List.of(DECK.withVelocity(0, 4)
                             .at(i * STEP_DT)));
            assertEquals((i + 1) * 4 * STEP_DT, pose.v, 1e-7);
            assertTrue(pose.load > 0);
        }
    }

    @Test
    void aCleatCanCatchAStillHeadAndItsOwnSpeedCountsTowardImpact() {
        for (int sign : new int[]{1, -1}) {
            double x = sign * 1.4, edge = x + sign * (HEAD + .004);
            var cleat = new Box(min(edge, edge + sign * .125),
                                SHOULDER - .2,
                                max(edge, edge + sign * .125),
                                SHOULDER + .2,
                                .6,
                                12,
                                27).withVelocity(-4 * sign, 0);
            var solver = new Solver(List.of(cleat), P.bodyMass(), 1, 0, STEP_DT);
            solver.place(BODY, 0, 0, 0, 0);
            solver.place(HAMMER, x, SHOULDER, 0, 0);
            solver.step(sign, 0, 1.4, 0, 0, 0, 0, 0, 0, P);
            assertEquals(x + sign * (.004 - 4 * STEP_DT), solver.px[HAMMER], 1e-8);
            assertEquals(-4 * sign, solver.vx[HAMMER], 1e-8);
            assertEquals(4, solver.impact.speed(), 1e-6);
            assertEquals(27, solver.impact.strikeBlock());
            SolverTest.assertWithinBudget(solver, "cleat");
        }
    }

    @Test
    void aHorizontalDeckCarriesThePotLikeABeltAtTheSameSpeed() {
        for (int speed : new int[]{-4, -1, 1, 4}) {
            var belt = List.of(DECK.withBelt(new Belt(Belt.Face.TOP, speed)));
            var deck = DECK.withVelocity(speed, 0);
            var riding = upright(0);
            var expected = riding.copy();
            for (int i = 0; i < 240; i++) {
                step(riding, List.of(deck.at(i * STEP_DT)));
                step(expected, belt);
                assertEquals(expected.u, riding.u, 1e-8);
                assertEquals(expected.v, riding.v, 1e-8);
                assertEquals(expected.vu, riding.vu, 1e-8);
            }
            assertEquals(speed, riding.vu, 1e-7);
        }
    }

    @Test
    void aFullSpeedFallCannotCrossAMovingPlateOfZeroThickness() {
        for (double grade : new double[]{0, .25, -.5, 1, -2}) {
            for (int direction : new int[]{-1, 1}) {
                double vu = direction * 3, vv = direction * 4;
                var plate = new Box(-6, -6 * abs(grade), 6, 6 * abs(grade), .25, 6, 1).withRises(12 * grade, 12 * grade)
                                                                                      .withVelocity(vu, vv);
                for (double gap : new double[]{.001, .02, .1, .25}) {
                    var pose = upright(WIDTH / 2 * abs(grade) + gap);
                    pose.vv = -HammerPhysics.MAX_POT_SPEED;
                    var solver = step(pose, List.of(plate));
                    double level = grade * (pose.u - vu * STEP_DT) + abs(grade) * WIDTH / 2 + vv * STEP_DT;
                    assertTrue(pose.v >= level - 1e-7, "crossed " + grade + " at " + gap);
                    assertTrue(solver.impact.potSpeed() > 10);
                    assertTrue(hypot(pose.vu, pose.vv) <= HammerPhysics.MAX_POT_SPEED + 1e-6);
                }
            }
        }
    }

    @Test
    void aCleatCannotPushThePotThroughAStaticWall() {
        var wall = new Box(.4, 0, .41, 4, .15, 6, 21);
        var cleat = new Box(-.55, 0, -.38, .25, .6, 12, 3).withVelocity(4, 0);
        var pose = upright(0);
        boolean pressed = false;
        for (int i = 0; i < 100; i++) {
            step(pose, List.of(DECK, wall, cleat.at(i * STEP_DT)));
            assertTrue(pose.u + WIDTH / 2 <= wall.left() + 1e-7);
            assertTrue(pose.v >= -1e-7);
            pressed |= abs(pose.u + WIDTH / 2 - wall.left()) < 1e-7;
        }
        assertTrue(pressed);
    }

    @Test
    void closingGapsDoNotMultiplyPressureOrPreventSidewaysEscape() {
        for (boolean lift : new boolean[]{true, false}) {
            for (int mass : new int[]{BODY, HAMMER}) {
                double bottom = mass == BODY ? 0 : SHOULDER - HEAD;
                double top = mass == BODY ? TORSO_TOP : SHOULDER + HEAD;
                double x = mass == BODY ? 0 : 1.4;
                for (double clearance : new double[]{0, .005}) {
                    var floor = new Box(x - .5,
                                        bottom - .125,
                                        x + .5,
                                        bottom - (lift ? clearance : 0),
                                        .6,
                                        12,
                                        17).withVelocity(0, lift ? 4 : 0);
                    var roof = new Box(x - .5,
                                       top + (lift ? 0 : clearance),
                                       x + .5,
                                       top + .125,
                                       .6,
                                       12,
                                       13).withVelocity(0, lift ? 0 : -4);
                    for (var terrain : List.of(List.of(floor, roof), List.of(roof, floor))) {
                        var solver = new Solver(terrain, P.bodyMass(), 1, 0, STEP_DT);
                        solver.place(BODY, 0, 0, 3, 0);
                        solver.place(HAMMER, 1.4, SHOULDER, 3, 0);
                        solver.step(1, 0, 1.4, 0, 0, 0, 0, 0, 0, P);
                        var context = "lift " + lift + " mass " + mass + " gap " + clearance;
                        assertTrue(solver.totalPasses < 32, context + " passes " + solver.totalPasses);
                        double pressure = solver.normalImpulse[slot(mass, FLOOR)]
                                + solver.normalImpulse[slot(mass, CEILING)];
                        assertTrue(pressure <= P.bodyMass() * P.gravity() * STEP_DT + 1e-7, context);
                        assertEquals(mass == BODY ? 0 : SHOULDER, solver.py[mass], 1e-7, context);
                        assertEquals(0, solver.vy[mass], 1e-7, context);
                        assertTrue(solver.vx[mass] > 2, context);
                        assertEquals(x + STEP_DT * solver.vx[mass], solver.px[mass], 1e-7, context);
                        SolverTest.assertFrictionWithinCoulombCone(solver, context);
                    }
                }
            }
        }
    }

    @Test
    void aMovingInclineHasTheSameResponseWhenCutIntoPiecesOrReordered() {
        for (double grade : new double[]{-1, -.5, .25, 2}) {
            for (int sign : new int[]{-1, 1}) {
                var ramp = new Box(-4, -4 * abs(grade), 4, 4 * abs(grade), .6, 12, 9).withRises(8 * grade, 8 * grade)
                                                                                     .withVelocity(2 * sign, 3);
                var pieces = new ArrayList<Box>();
                for (int i = -16; i < 16; i++) {
                    double a = i * .25, b = a + .25;
                    pieces.add(new Box(a,
                                       min(a * grade, b * grade),
                                       b,
                                       max(a * grade, b * grade),
                                       .6,
                                       12,
                                       9).withRises(.25 * grade, .25 * grade)
                                         .withVelocity(2 * sign, 3));
                }
                var expected = upright(abs(grade) * WIDTH / 2 + .07);
                expected.vv = -12;
                var actual = expected.copy();
                var reversed = expected.copy();
                for (int i = 0; i < 36; i++) {
                    double time = i * STEP_DT;
                    var cuts = pieces.stream()
                                     .map(b -> b.at(time))
                                     .toList();
                    var impact = step(expected, List.of(ramp.at(time))).impact;
                    for (var pose : List.of(actual, reversed)) {
                        var hit = step(pose, pose == actual ? cuts : cuts.reversed()).impact;
                        assertEquals(impact.potSpeed(), hit.potSpeed(), 1e-5);
                        assertEquals(expected.u, pose.u, 1e-7);
                        assertEquals(expected.v, pose.v, 1e-7);
                        assertEquals(expected.vu, pose.vu, 1e-7);
                        assertEquals(expected.vv, pose.vv, 1e-7);
                    }
                }
            }
        }
    }

    private static final class Elevator implements CollisionWorld {
        private final List<Double> times = new ArrayList<>();
        private double frameEnd;
        private double time;

        @Override
        public void beginStep(double secondsBeforeFrameEnd) {
            time = frameEnd - secondsBeforeFrameEnd;
            times.add(time);
        }

        @Override
        public List<Box> slice(PotPhysicsState pose) {
            double height = sin(2 * time);
            double v = (sin(2 * (time + STEP_DT)) - height) / STEP_DT;
            return List.of(new Box(-2, height - .125, 2, height, .6, 12, 1).withVelocity(0, v));
        }
    }

    @Test
    void anElevatorFollowsTheSameCurveRegardlessOfFrameBoundaries() {
        for (int frames : new int[]{24, 60, 144, 360}) {
            var lift = new Elevator();
            var pose = upright(0);
            var drive = new PotDrive(pose);
            for (int i = 1; i <= frames * 4; i++) {
                lift.frameEnd = (double) i / frames;
                drive.advance(1.0 / frames, true, 0, lift, P, new PotDrive.Events() {
                });
                assertEquals(sin(2 * lift.times.size() * STEP_DT), pose.v, 1e-7, "frame " + i + " at " + frames);
                double drawnAt = max(0, lift.frameEnd - PotDrive.POSE_DELAY_TICKS / 20);
                assertEquals(sin(2 * drawnAt),
                             drive.pose()
                                  .y(),
                             5e-6,
                             "rendered deck at " + frames + " FPS");
            }
            assertEquals(1280, lift.times.size());
            for (int i = 0; i < lift.times.size(); i++) {
                assertEquals(i * STEP_DT, lift.times.get(i), 1e-12);
            }
        }
    }
}
