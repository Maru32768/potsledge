package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.Random;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static org.junit.jupiter.api.Assertions.*;

class SolverTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;

    private static double[] momentum(PotPhysicsState s, PhysicsParams p) {
        double c = p.hammerBalance();
        double headVu = s.vu + s.extensionSpeed * Math.cos(s.angle) - s.omega * s.length * Math.sin(s.angle);
        double headVv = s.vv + s.extensionSpeed * Math.sin(s.angle) + s.omega * s.length * Math.cos(s.angle);
        double hammerVu = (1 - c) * s.vu + c * headVu;
        double hammerVv = (1 - c) * s.vv + c * headVv;
        return new double[]{p.bodyMass() * s.vu + hammerVu, p.bodyMass() * s.vv + hammerVv};
    }

    static void assertWithinBudget(Solver solver, String context) {
        assertTrue(solver.outerLoops > 0 && solver.outerLoops <= 25, context + " outerLoops=" + solver.outerLoops);
        assertTrue(solver.totalPasses > 0 && solver.totalPasses <= 10_000,
                   context + " totalPasses=" + solver.totalPasses);
    }

    static void assertFrictionWithinCoulombCone(Solver solver, String context) {
        for (int slot = 0; slot < solver.normalImpulse.length; slot++) {
            double normal = solver.normalImpulse[slot];
            double tangent = Math.abs(solver.tangentImpulse[slot]);
            assertTrue(Double.isFinite(normal) && normal >= 0, context + " invalid normal at slot " + slot);
            double limit = solver.passing[slot] ? 0 : solver.friction[slot] * normal;
            if (normal <= 1e-10) {
                assertTrue(tangent <= 1e-8,
                           context + " slot " + slot + " kept tangent " + tangent + " with normal " + normal);
            }
            assertTrue(tangent <= limit + 1e-6,
                       context + " slot " + slot + " tangent " + tangent + " exceeded Coulomb limit " + limit
                               + " (normal=" + normal + ", mu=" + solver.friction[slot] + ")");
        }
    }

    // Reproduces the tilted pull where frictionless solving loads the head onto a ledge, while full friction
    // lifts the head off the face: the resolved contact must stay inside its Coulomb cone without collapsing
    // stone friction to zero.
    @Test
    void tiltedPullOffALedgeObeysCoulombFrictionWithoutCollapsingToZero() {
        double angle = Math.toRadians(20), length = 1.8;
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(length * Math.cos(angle), length * Math.sin(angle));
        s.aim(1.125, .5);
        double ledgeTop = s.headV() - HEAD;
        var ledge = new Box(s.headU() - 1, ledgeTop - 1, s.headU() + 1, ledgeTop, P.stoneFriction(), P.gripSpeed(), 1);

        // The solver of the very substep that the public contract is then checked on.
        double[] before = momentum(s, P);
        Solver solver = HammerPhysics.substepWithSolver(s, List.of(ledge), 0, 0, P);
        double[] after = momentum(s, P);
        assertFrictionWithinCoulombCone(solver, "tilted pull");

        int headFloor = Solver.slot(Solver.HAMMER, Solver.FLOOR);
        assertTrue(solver.normalImpulse[headFloor] > .1,
                   "expected settled positive normal load on stone ledge, got " + solver.normalImpulse[headFloor]);
        assertTrue(Math.abs(solver.tangentImpulse[headFloor]) > .1,
                   "expected stone ledge to keep real friction instead of dropping to zero, got "
                           + solver.tangentImpulse[headFloor]);

        // Cross-check through the public HammerPhysics contract via total external impulse.
        double keep = Math.exp(-P.airDrag() * STEP_DT);
        double expectedPx = before[0] * keep;
        double expectedPy = (before[1] - (P.bodyMass() + 1) * P.gravity() * STEP_DT) * keep;
        double jx = after[0] - expectedPx, jy = after[1] - expectedPy;
        double mu = P.stoneFriction() * P.headGrip();
        assertTrue(jy > .1, "external normal impulse should remain positive, got " + jy);
        assertTrue(Math.abs(jx) <= mu * jy + 1e-4, "external tangent impulse " + jx + " exceeded " + (mu * jy));
        assertTrue(Math.abs(jx) > .1, "external tangent impulse collapsed to " + jx);
    }

    @Test
    void diagonalWallBraceAndCornerReleaseObeyCoulombFriction() {
        var floor = new Box(-50, -1, 50, 0, P.stoneFriction(), P.gripSpeed(), 1);
        var wall = new Box(1.5, 0, 3, 3, P.stoneFriction(), P.gripSpeed(), 2);
        // Pulling up or down while braced against a wall unloads either the wall or the floor past the
        // frictionless Coulomb bound on the first substep.
        for (double[] target : new double[][]{{1.6, .4}, {2.0, -1.2}}) {
            var s = new PotPhysicsState(0, 0, 0, 0);
            s.setHeadOffset(1.5 - HEAD, -.8);
            for (int i = 0; i < 32; i++) {
                s.aim(target[0], target[1]);
                var solver = HammerPhysics.substepWithSolver(s, List.of(floor, wall), 0, 0, P);
                assertFrictionWithinCoulombCone(solver, "wall brace (" + target[0] + "," + target[1] + ") step=" + i);
                if (i == 0) {
                    boolean pullUp = target[1] > 0;
                    int unloaded = pullUp ? Solver.slot(Solver.HAMMER, Solver.RIGHT)
                            : Solver.slot(Solver.BODY, Solver.FLOOR);
                    double mu = P.stoneFriction() * (pullUp ? P.headGrip() : P.potGrip());
                    double cap = mu * solver.normalImpulse[unloaded];
                    assertTrue(cap > .1, "unloaded contact lost all pressure");
                    assertEquals(cap, Math.abs(solver.tangentImpulse[unloaded]), .001 * cap);
                    if (pullUp) {
                        assertEquals(0, s.vu, 1e-6);
                        assertTrue(s.headV() > SHOULDER - .8);
                    } else {
                        assertTrue(s.vu < -.1);
                        assertEquals(1.5 - HEAD, s.headU(), 1e-6);
                    }
                }
            }
        }

        // Head barely on the left edge of a ledge while moving swiftly past its corner.
        var corner = new Box(1.0, 0, 3.0, 1.0, P.stoneFriction(), P.gripSpeed(), 3);
        var edge = new PotPhysicsState(0, .5, 0, 0);
        edge.setHeadOffset(1.0 - HEAD + .002, 1.0 + HEAD - (.5 + SHOULDER));
        edge.vu = -6;
        edge.aim(edge.headRelU(), edge.headRelV());
        Solver edgeSolver = HammerPhysics.solveSubstep(edge, List.of(floor, corner), 0, 0, P);
        assertTrue(edgeSolver.passing[Solver.slot(Solver.HAMMER, Solver.FLOOR)],
                   "expected head floor contact to release past corner");
        assertFrictionWithinCoulombCone(edgeSolver, "corner release");
    }

    // Releasing a brushed wall via passing must rebuild remaining friction limits from the frictionless solve,
    // rather than inheriting a limit shrunk while that wall temporarily unloaded the floor.
    @Test
    void releasingAPassedWallRestoresFrictionOnRemainingFloor() {
        var wall = new Box(1.643125, 3.199, 3, 4, P.stoneFriction(), P.gripSpeed(), 1);
        var floor = new Box(1, 2, 3, 2.92 - .021875, P.stoneFriction(), P.gripSpeed(), 2);

        var floorOnlyState = new PotPhysicsState(0, 2, 0, 0);
        floorOnlyState.setHeadOffset(1.5, 0);
        floorOnlyState.vu = 6;
        floorOnlyState.vv = -9;
        floorOnlyState.aim(1.5, 0);

        var withWallState = new PotPhysicsState(0, 2, 0, 0);
        withWallState.setHeadOffset(1.5, 0);
        withWallState.vu = 6;
        withWallState.vv = -9;
        withWallState.aim(1.5, 0);

        Solver floorOnly = HammerPhysics.solveSubstep(floorOnlyState, List.of(floor), 0, 0, P);
        Solver withWall = HammerPhysics.solveSubstep(withWallState, List.of(wall, floor), 0, 0, P);

        assertTrue(withWall.passing[Solver.slot(Solver.HAMMER, Solver.RIGHT)],
                   "expected brushed wall contact to release via passing");
        assertFrictionWithinCoulombCone(floorOnly, "floor only");
        assertFrictionWithinCoulombCone(withWall, "passed wall + floor");

        int headFloor = Solver.slot(Solver.HAMMER, Solver.FLOOR);
        assertEquals(floorOnly.normalImpulse[headFloor], withWall.normalImpulse[headFloor], 1e-6);
        assertEquals(floorOnly.tangentImpulse[headFloor], withWall.tangentImpulse[headFloor], 1e-6);
        assertEquals(floorOnly.vx[Solver.HAMMER], withWall.vx[Solver.HAMMER], 1e-6);
    }

    // Closing a small floor gap while the head is also on the floor must not lose landing friction to a
    // solver-tolerance overshoot in the sweep.
    @Test
    void landingAcrossSubstepGapPhasesKeepsConsistentFriction() {
        double speed = 5.4;
        int base = Solver.slot(Solver.BODY, Solver.FLOOR);
        for (PhysicsParams params : List.of(P, AcceptanceTest.MEASURED)) {
            var floor = new Box(-50, -1, 50, 0, params.stoneFriction(), params.gripSpeed(), 1);
            double friction = floor.friction() * params.potGrip();
            var smooth = new Box(-50, -1, 50, 0, 0, params.gripSpeed(), 1);
            var coast = new DoubleSummaryStatistics();
            for (int phase = 2; phase <= 15; phase++) {
                double gap = phase / 1000.0;
                String context = (params.equals(P) ? "default" : "measured") + " gap=" + gap;
                var s = new PotPhysicsState(0, gap, 0, 0);
                s.vu = speed;
                s.vv = -4.9;
                s.setHeadOffset(-1.5, HEAD - (gap + SHOULDER));
                s.aim(s.headRelU(), s.headRelV());
                var free = HammerPhysics.substepWithSolver(s.copy(), List.of(smooth), 0, 0, params);
                var landing = HammerPhysics.substepWithSolver(s, List.of(floor), 0, 0, params);
                assertEquals(0, s.v, 1e-8, context);
                assertEquals(-gap / STEP_DT, s.vv, 1e-6, context);
                // Sliding can use the frictionless load at most. Comparing with the final load alone
                // would overstate the grip when braking shifts weight from the head to the pot.
                double grip = friction * Math.min(free.normalImpulse[base], landing.normalImpulse[base]);
                assertTrue(grip > 0 && s.vu > 0, context);
                assertEquals(grip, landing.tangentImpulse[base], .001 * grip, context);
                assertFrictionWithinCoulombCone(landing, context);
                var settled = HammerPhysics.substepWithSolver(s, List.of(floor), 0, 0, params);
                assertFrictionWithinCoulombCone(settled, context);
                assertTrue(settled.tangentImpulse[base] > 0, context);
                assertTrue(s.vu > .8 && s.vu < 1.7, context + " speed after landing=" + s.vu);
                for (int step = 2; step < 160; step++) {
                    HammerPhysics.substep(s, List.of(floor), 0, 0, params);
                }
                assertTrue(s.u > .03 && s.u < .09, context + " coast=" + s.u);
                coast.accept(s.u);
            }
            assertTrue(coast.getMax() - coast.getMin() < 2 * speed * STEP_DT, coast::toString);
        }
    }

    @Test
    void aGlancingBlowGetsTheSameWallFrictionAcrossSubstepGaps() {
        double speed = 4.9;
        for (var profile : List.of(P, AcceptanceTest.MEASURED)) {
            var p = profile.with("airDrag", 0)
                           .with("swingForce", 0)
                           .with("extendForce", 0);
            for (int side : new int[]{-1, 1}) {
                for (int phase = 1; phase <= 15; phase++) {
                    double gap = phase / 1000.0;
                    var s = new PotPhysicsState(0, 0, 0, 0);
                    s.setHeadOffset(side * 1.5, 0);
                    s.aim(side * 1.5, 0);
                    s.vu = side * speed;
                    s.vv = -3;
                    double x = s.headU() + side * (HEAD + gap);
                    var wall = new Box(x, -1, x, 3, .03, p.gripSpeed(), 1);
                    var landing = HammerPhysics.substepWithSolver(s, List.of(wall), 0, 0, p);
                    assertEquals(x, s.headU() + side * HEAD, 1e-10);
                    assertEquals(side * gap / STEP_DT, landing.vx[Solver.HAMMER], 1e-9);
                    var settled = HammerPhysics.substepWithSolver(s, List.of(wall), 0, 0, p);
                    assertEquals(0, settled.vx[Solver.HAMMER], 1e-9);
                    // With the motors off, both impulses act on the same mass. Splitting the normal
                    // speed loss over two contacts must not change how much the wall brakes the fall.
                    double friction = wall.friction() * p.headGrip();
                    double fall = -3 - 2 * p.gravity() * STEP_DT;
                    assertEquals(fall + friction * speed, settled.vy[Solver.HAMMER], 1e-9, "gap=" + gap);
                }
            }
        }
    }

    @Test
    void aBracedHeadLeavesTheWholeWeightOnTheFloorAndOnlyFloorFrictionOpposesThePush() {
        var p = P.with("airDrag", 2)
                 .with("swingForce", 400)
                 .with("extendForce", 400)
                 .with("extendReach", 1)
                 .with("extendSpeed", 20);
        double drag = Math.exp(-p.airDrag() * STEP_DT);
        // Each motor must reserve enough force to support the hammer before pushing sideways.
        double horizontal = 1.5 - HEAD, vertical = .8;
        double length = Math.hypot(horizontal, vertical);
        double weight = p.hammerBalance() * p.gravity() * drag;
        double extensionLimit = (p.extendForce() * length - vertical * weight) / horizontal;
        var weakSwing = p.with("swingForce", 120);
        double swingLimit = (weakSwing.swingForce() * length - horizontal * weight) / vertical;
        for (double side : new double[]{-1, 1}) {
            for (double friction : new double[]{.005, p.stoneFriction()}) {
                assertBrace(p, side, friction, 0, 1, p.extendForce());
                // Half the reach requests a quarter of the extension speed, below both force limits.
                double force = p.bodyMass() * (5 - 2 * drag) / .075;
                for (double height : new double[]{-vertical, vertical}) {
                    assertBrace(p, side, friction, height, .5, force);
                    assertBrace(p, side, friction, height, 1, extensionLimit);
                    assertBrace(weakSwing, side, friction, height, 1, swingLimit);
                }
            }
        }
    }

    private static void assertBrace(PhysicsParams p,
                                    double side,
                                    double friction,
                                    double height,
                                    double gap,
                                    double force) {
        var floor = new Box(-10, -1, 10, 0, friction, p.gripSpeed(), 1);
        var wall = new Box(side > 0 ? 1.5 : -2.5, 0, side > 0 ? 2.5 : -1.5, 4, 2, p.gripSpeed(), 2);
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(side * (1.5 - HEAD), height);
        s.vu = -side * 2;
        s.extensionSpeed = -s.vu * Math.cos(s.angle);
        s.omega = s.vu * Math.sin(s.angle) / s.length;
        s.aim(s.headRelU() + side * gap, s.headRelV());
        var solver = HammerPhysics.substepWithSolver(s, List.of(floor, wall), 0, 0, p);

        // With the head fixed, the hammer mass moves at the body's speed times the remaining arm.
        // As speed rises by delta, the motor gives up bodyMass * delta / .075 of its force.
        double drag = Math.exp(-p.airDrag() * STEP_DT);
        double mass = p.bodyMass(), arm = 1 - p.hammerBalance();
        double load = (mass + 1) * p.gravity() * drag;
        double net = force - load * friction * p.potGrip();
        double gain = net * STEP_DT / (mass + arm * arm + mass * STEP_DT / .075);
        assertEquals(load, solver.load, 1e-6);
        assertEquals(0, solver.vx[Solver.HAMMER], 1e-8);
        assertEquals(0, solver.vy[Solver.HAMMER], 1e-8);
        assertEquals(2 * drag + gain, -side * s.vu, 1e-8);
        assertEquals(s.vu * STEP_DT, s.u, 1e-9);
    }

    @Test
    void aGroundedPushWithTheShaftFullyRetractedCannotUseWallGripToBrake() {
        var weak = P.with("headGrip", .01)
                    .with("headSlip", 0);
        var ice = Surface.DEFAULTS.get("minecraft:ice");
        for (var params : List.of(P, weak)) {
            var s = new PotPhysicsState(0, 0, 0, 0);
            s.setHeadOffset(Math.sqrt(MIN * MIN - .25 * .25), .25);
            s.aim(s.headRelU(), s.headRelV());
            s.vu = 3;
            double face = s.headU() + HEAD;
            var floor = new Box(-4, -1, 4, 0, params.stoneFriction(), params.gripSpeed(), 1);
            var stoneWall = new Box(face, 0, face + 1, 3, params.stoneFriction(), params.gripSpeed(), 2);
            var iceWall = new Box(face, 0, face + 1, 3, ice.friction(), ice.gripSpeed(), 3);
            var other = s.copy();
            var stone = HammerPhysics.substepWithSolver(s, List.of(floor, stoneWall), 50, 0, params);
            var slippery = HammerPhysics.substepWithSolver(other, List.of(floor, iceWall), 50, 0, params);
            int base = Solver.slot(Solver.BODY, Solver.FLOOR);
            int wall = Solver.slot(Solver.HAMMER, Solver.RIGHT);
            assertTrue(stone.normalImpulse[wall] > 1 && stone.normalImpulse[base] > .1);
            assertTrue(s.vu > 0 && s.vu < 3);
            assertEquals(stone.normalImpulse[base], slippery.normalImpulse[base], 1e-8);
            assertEquals(s.vu, other.vu, 1e-8);
            assertEquals(s.u, other.u, 1e-10);
        }
    }

    @Test
    void aSlidingHeadUsesTheAvailableLedgeGripBeforeTheBracketBudgetRunsOut() {
        assertSlidingGrip(2.1, 1.3, .25, .4);
        assertSlidingGrip(1.7, .8, .2, .02);
    }

    @Test
    void aSlidingHeadRetainsGripThroughTheLastFrictionRetries() {
        var falling = new PotPhysicsState(0, 0, 0, 0);
        falling.setHeadOffset(1.4, -1.4);
        falling.omega = -2;
        falling.aim(-.4, -1.1);
        assertSlidingGrip(falling, P, 2, 2, 1);

        var reversing = new PotPhysicsState(0, 0, 0, 0);
        reversing.setHeadOffset(1.6, .4);
        reversing.vu = 2;
        reversing.omega = 1;
        reversing.aim(.3, .1);
        assertSlidingGrip(reversing, P.with("bodyMass", 2), 1, .8, 2);
    }

    private static void assertSlidingGrip(double x, double aimX, double aimY, double minCap) {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(x, .3);
        s.aim(aimX, aimY);
        assertSlidingGrip(s, P, P.stoneFriction(), minCap, 4);
    }

    private static void assertSlidingGrip(PotPhysicsState s,
                                          PhysicsParams params,
                                          double friction,
                                          double minCap,
                                          double minSpeed) {
        double x = s.headU(), top = s.headV() - HEAD;
        var ledge = new Box(x - .32, top - 1, x + .32, top, friction, params.gripSpeed(), 1);
        var solver = HammerPhysics.substepWithSolver(s, List.of(ledge), 0, 0, params);
        int floor = Solver.slot(Solver.HAMMER, Solver.FLOOR);
        double cap = friction * params.headGrip() * solver.normalImpulse[floor];
        assertTrue(cap > minCap, "cap=" + cap);
        assertTrue(solver.vx[Solver.HAMMER] < -minSpeed);
        assertEquals(-cap, solver.tangentImpulse[floor], .001 * cap);
        assertTrue(solver.totalPasses > 0 && solver.totalPasses <= 1200, "totalPasses=" + solver.totalPasses);
    }

    @Test
    void slowConvergenceOnALedgeBoundsInnerPassesWithoutDroppingGrip() {
        var params = AcceptanceTest.MEASURED;
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1.4, .2);
        s.aim(1.2, .2);
        double top = s.headV() - HEAD;
        var ledge = new Box(1.2, top - 1, 1.6, top, params.stoneFriction(), params.gripSpeed(), 1);
        var solver = HammerPhysics.substepWithSolver(s, List.of(ledge), 0, 0, params);
        assertTrue(solver.totalPasses > 0 && solver.totalPasses <= 3000, "totalPasses=" + solver.totalPasses);
        assertTrue(solver.outerLoops > 0 && solver.outerLoops <= 8, "outerLoops=" + solver.outerLoops);
        int floor = Solver.slot(Solver.HAMMER, Solver.FLOOR);
        assertTrue(solver.normalImpulse[floor] > .25);
        assertTrue(Math.abs(solver.tangentImpulse[floor]) > 1);
        assertFrictionWithinCoulombCone(solver, "slow ledge pull");
    }

    @Test
    void landingMidBraceKeepsTheSamePassBudgetEvenWhenTheHeadSlidesOff() {
        for (boolean slidesOff : new boolean[]{false, true}) {
            var s = new PotPhysicsState(0, .0027, 0, 0);
            s.angle = Math.toRadians(-148);
            s.length = MIN;
            s.vu = .75;
            s.vv = -.7;
            s.omega = -1.6;
            s.aim(0, 2);
            double left = s.headU() - HEAD;
            double top = slidesOff ? s.headV() - HEAD + .0002 : 5;
            var floor = new Box(-4, -1, 4, 0, 2, P.gripSpeed(), 1);
            var wall = new Box(left - 1, 0, left, top, 2, P.gripSpeed(), 2);
            var solver = HammerPhysics.substepWithSolver(s, List.of(floor, wall), 0, 0, P);
            assertWithinBudget(solver, "slidesOff=" + slidesOff);
            int base = Solver.slot(Solver.BODY, Solver.FLOOR);
            int brace = Solver.slot(Solver.HAMMER, Solver.LEFT);
            assertTrue(solver.normalImpulse[base] > .1);
            assertEquals(slidesOff, solver.passing[brace]);
            if (slidesOff) {
                assertEquals(0, solver.tangentImpulse[brace], 1e-8);
                assertTrue(Math.abs(solver.tangentImpulse[base]) > 1);
            } else {
                assertTrue(Math.abs(solver.tangentImpulse[brace]) > .5);
            }
            assertFrictionWithinCoulombCone(solver, "mid-brace landing, wall top=" + top);
        }
    }

    @Test
    void releasingTwoFacesCannotRenewTheTotalPassBudget() {
        var params = P.with("swingForce", 700);
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.length = MAX;
        s.angle = Math.toRadians(-30);
        s.vu = -1;
        s.vv = -2.4;
        s.omega = 7;
        s.extensionSpeed = 7;
        s.aim(-1, -3);
        double x = s.headU(), y = s.headV();
        var floor = new Box(-2, -1, -WIDTH / 2 + .01, -.007, 2, 40, 1);
        var wall = new Box(x + HEAD + .009, y - 2, x + 1, y - HEAD + .01, 2, 40, 2);
        var ceiling = new Box(x - 1, y + HEAD + .01, x - HEAD + .005, y + 1, 0, 40, 3);
        var solver = HammerPhysics.substepWithSolver(s, List.of(floor, wall, ceiling), 0, 0, params);

        assertWithinBudget(solver, "two released faces");
        assertTrue(solver.passing[Solver.slot(Solver.HAMMER, Solver.RIGHT)]);
        assertTrue(solver.passing[Solver.slot(Solver.HAMMER, Solver.CEILING)]);
        assertTrue(s.headV() - HEAD >= wall.top());
        assertTrue(s.headU() - HEAD >= ceiling.right());
        assertEquals(floor.top(), s.v, 1e-12);
        assertTrue(Math.abs(solver.tangentImpulse[Solver.slot(Solver.BODY, Solver.FLOOR)]) > 1);
        assertFrictionWithinCoulombCone(solver, "double release");
    }

    @Test
    void aPotSlidingUnderACeilingCanKeepFullReachWithTheHeadInACorner() {
        var p = P.with("airDrag", 0)
                 .with("swingForce", 0)
                 .with("extendForce", 0);
        for (int side : new int[]{-1, 1}) {
            var s = new PotPhysicsState(0, 0, 0, 0);
            s.setHeadOffset(side * .6 * MAX, .8 * MAX);
            s.aim(s.headRelU(), s.headRelV());
            // The relative velocity is tangent to the fully extended shaft.
            // The head drops straight into the corner, leaving only the pot free to slide.
            s.vu = -side * 8;
            s.vv = p.gravity() * STEP_DT;
            s.omega = -side * 10 / MAX;
            double x = s.headU(), y = s.headV() - 6 * STEP_DT;
            double top = y - HEAD, edge = x - side * HEAD;
            var ceiling = new Box(-.5, TORSO_TOP, .5, 2, 0, p.gripSpeed(), 1);
            var shelf = new Box(x - .5, top - .5, x + .5, top, 0, p.gripSpeed(), 2);
            var wall = new Box(side > 0 ? edge - .125
                    : edge, top, side > 0 ? edge : edge + .125, top + .5, 0, p.gripSpeed(), 3);

            HammerPhysics.substep(s, List.of(ceiling, shelf, wall), 0, 0, p);
            double height = y - SHOULDER;
            double reach = Math.sqrt(MAX * MAX - height * height);
            assertEquals(x, s.headU(), 1e-10);
            assertEquals(y, s.headV(), 1e-10);
            assertEquals(x - side * reach, s.u, 1e-10);
            assertEquals(0, s.v, 1e-10);
            assertEquals(-side * 8, s.vu, 1e-9);
        }
    }

    @Test
    void aWedgedSubstepRestoresThePoseAndStopsBothMasses() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(MAX, 0);
        s.aim(MAX, 0);
        s.vu = 40;
        s.vv = -80;
        var wall = new Box(WIDTH / 2, .625, .875, .875, 0, P.gripSpeed(), 1);
        var shelf = new Box(2.25, .125, 2.375, .875, 0, P.gripSpeed(), 2);
        assertTrue(s.headV() - HEAD > shelf.top());

        // The falling pot cannot follow the head through the wall or pull it back through the shelf.
        var solver = HammerPhysics.substepWithSolver(s, List.of(wall, shelf), 0, 0, P);
        assertTrue(solver.impact.potSpeed() > 0);
        assertTrue(solver.normalImpulse[Solver.slot(Solver.HAMMER, Solver.FLOOR)] > 0);
        assertEquals(0, s.u, 1e-10);
        assertEquals(0, s.v, 1e-10);
        assertEquals(MAX, s.headU(), 1e-10);
        assertEquals(SHOULDER, s.headV(), 1e-10);
        assertEquals(0, s.vu, 1e-10);
        assertEquals(0, s.vv, 1e-10);
        assertEquals(0, s.omega, 1e-10);
        assertEquals(0, s.extensionSpeed, 1e-10);
    }

    @Test
    void restoringFullReachUnderAHeldHeadPaysForTheLiftFromKineticEnergy() {
        var p = P.with("airDrag", 0)
                 .with("hammerBalance", .5)
                 .with("bodyMass", 4);
        double fall = p.gravity() * STEP_DT;

        double top = SHOULDER + MAX;
        var shelf = new Box(-.25, top - HEAD - .25, .25, top - HEAD, 0, p.gripSpeed(), 1);
        var vertical = new Solver(List.of(shelf), p.bodyMass(), p.hammerBalance(), 0, STEP_DT);
        vertical.place(Solver.BODY, 0, 0, 4, fall);
        vertical.place(Solver.HAMMER, 0, top, -6, -1 + fall);
        vertical.step(0, 1, MAX, 0, 0, 0, 0, 0, 0, p);
        // The shelf and a taut vertical shaft stop both vertical speeds without a horizontal impulse.
        assertLiftEnergy(vertical, p, 0, top, midpointKinetic(4, 0, -6, 0));

        double x = .6 * MAX, y = SHOULDER + .8 * MAX;
        var wall = new Box(x + HEAD, 2, x + HEAD + .25, 4, 0, p.gripSpeed(), 1);
        var diagonal = new Solver(List.of(wall), p.bodyMass(), p.hammerBalance(), 0, STEP_DT);
        diagonal.place(Solver.BODY, 0, 0, 3, 5 + fall);
        diagonal.place(Solver.HAMMER, x, y, 17, 8 + fall);
        diagonal.step(.6, .8, MAX, 0, 0, 0, 0, 0, 0, p);
        // A four-unit wall impulse leaves the relative velocity (-4, 3) tangent to the arc.
        assertLiftEnergy(diagonal, p, 5 * STEP_DT, y + 8 * STEP_DT, midpointKinetic(4, 5, 0, 8));
    }

    private static void assertLiftEnergy(Solver solver, PhysicsParams p, double bodyY, double headY, double before) {
        double lift = solver.py[Solver.BODY] - bodyY;
        assertTrue(lift > 1e-6);
        assertEquals(headY, solver.py[Solver.HAMMER], 1e-9);
        assertEquals(MAX,
                     Math.hypot(solver.px[Solver.HAMMER] - solver.px[Solver.BODY],
                                solver.py[Solver.HAMMER] - solver.py[Solver.BODY] - SHOULDER),
                     1e-9);
        double after = midpointKinetic(solver.vx[Solver.BODY],
                                       solver.vy[Solver.BODY],
                                       solver.vx[Solver.HAMMER],
                                       solver.vy[Solver.HAMMER]);
        assertEquals(before, after + (p.bodyMass() + .5) * p.gravity() * lift, 1e-7);
    }

    private static double midpointKinetic(double vx, double vy, double hx, double hy) {
        double midpointSpeed = Math.hypot(vx + hx, vy + hy) / 2;
        return .5 * (4 * (vx * vx + vy * vy) + midpointSpeed * midpointSpeed);
    }

    @Test
    void aDiagonalCornerImpactStopsOnlyThePointThatHitAndTransfersTheImpulse() {
        var p = P.with("airDrag", 0);
        double c = p.hammerBalance(), mass = p.bodyMass();
        for (boolean torso : new boolean[]{false, true}) {
            for (double side : new double[]{-1, 1}) {
                var s = new PotPhysicsState(0, 0, 0, 0);
                s.setHeadOffset(side * (torso ? -1.5 : 1.5), 0);
                s.aim(s.headRelU(), 0);
                s.vu = side * 30;
                s.vv = 25;
                double x = (torso ? TORSO_WIDTH / 2 : 1.5 + HEAD) + .04;
                double y = (torso ? TORSO_TOP : s.headV() + HEAD) + .03;
                double left = side > 0 ? x : -x - .0625;
                var corner = new Box(left, y, left + .0625, y + .125, 0, p.gripSpeed(), 9);
                var solver = HammerPhysics.solveSubstep(s, List.of(corner), 0, 0, p);
                int hit = torso ? Solver.BODY : Solver.HAMMER;
                int free = torso ? Solver.HAMMER : Solver.BODY;
                assertEquals(torso ? 0 : 9, solver.impact.strikeBlock());
                assertEquals(30, torso ? solver.impact.potSpeed() : solver.impact.speed(), 1e-5);
                assertEquals((torso ? s.u : s.headU()) + side * .04, solver.px[hit], 1e-9);
                assertEquals(0, solver.vx[hit], 1e-8);
                // The unstruck point receives no external impulse. Its generalized momentum is conserved.
                double hammer = (1 - c) * solver.vx[Solver.BODY] + c * solver.vx[Solver.HAMMER];
                if (torso) {
                    assertEquals(s.vu, hammer, 1e-8);
                } else {
                    assertEquals((mass + 1 - c) * s.vu, mass * solver.vx[free] + (1 - c) * hammer, 1e-8);
                }
                assertEquals(s.vv - p.gravity() * STEP_DT, solver.vy[hit], 1e-8);
                assertEquals(solver.vy[hit], solver.vy[free], 1e-8);
            }
        }
    }

    @Test
    void aSecondStepBeyondTheLipStillStopsTheHeadVertically() {
        var p = P.with("airDrag", 0);
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1.5, 0);
        s.aim(1.5, 0);
        s.vu = 30;
        s.vv = -20;
        double lip = s.headV() - HEAD;
        var upper = new Box(1, 0, s.headU() - HEAD + .02, lip, 0, p.gripSpeed(), 1);
        var lower = new Box(s.headU() + HEAD + .02, 0, 3, lip - .01, 0, p.gripSpeed(), 2);
        var missed = HammerPhysics.solveSubstep(s, List.of(upper), 0, 0, p);
        var caught = HammerPhysics.solveSubstep(s, List.of(upper, lower), 0, 0, p);
        double speed = s.vv - p.gravity() * STEP_DT;
        assertEquals(speed, missed.vy[Solver.HAMMER], 1e-8);
        assertEquals(0, missed.impact.speed());
        assertEquals(-speed, caught.impact.speed(), 1e-5);
        assertEquals(0, caught.vy[Solver.HAMMER], 1e-8);
        assertEquals(s.vu, caught.vx[Solver.HAMMER], 1e-8);
        double c = p.hammerBalance(), m = p.bodyMass();
        assertEquals((m + 1 - c) * speed, (m + (1 - c) * (1 - c)) * caught.vy[Solver.BODY], 1e-8);
    }

    @Property(tries = 80)
    void everyContactObeysItsFinalNormalImpulse(@ForAll long seed) {
        var random = new Random(seed);
        var s = new PotPhysicsState(0, random.nextDouble(0, 4), 0, 0);
        double angle = random.nextDouble(-Math.PI, Math.PI), length = random.nextDouble(MIN, MAX);
        s.setHeadOffset(length * Math.cos(angle), length * Math.sin(angle));
        s.vu = random.nextDouble(-10, 10);
        s.vv = random.nextDouble(-10, 10);
        s.omega = random.nextDouble(-10, 10);
        s.extensionSpeed = random.nextDouble(-10, 10);

        var boxes = new ArrayList<Box>();
        boxes.add(new Box(-50, -1, 50, 0, P.stoneFriction(), P.gripSpeed(), 1));
        if (random.nextBoolean()) {
            double top = s.headV() - HEAD;
            boxes.add(new Box(s.headU() - 1.5, top - 1, s.headU() + 1.5, top, P.stoneFriction(), P.gripSpeed(), 2));
        }
        for (int i = 0; i < 6; i++) {
            double left = random.nextDouble(-4, 4), bottom = random.nextDouble(0, 4);
            boxes.add(new Box(left,
                              bottom,
                              left + random.nextDouble(.2, 2),
                              bottom + random.nextDouble(.2, 2),
                              random.nextBoolean() ? P.stoneFriction() : .03,
                              P.gripSpeed(),
                              i + 3));
        }
        PhysicsParams params = random.nextBoolean() ? P : AcceptanceTest.MEASURED;
        for (int step = 0; step < 32; step++) {
            if (step % 8 == 0) {
                s.aim(random.nextDouble(-CONTROL, CONTROL), random.nextDouble(-CONTROL, CONTROL));
            }
            Solver solver = HammerPhysics.substepWithSolver(s, boxes, 0, 0, params);
            String context = "seed=" + seed + " step=" + step;
            assertFrictionWithinCoulombCone(solver, context);
            assertWithinBudget(solver, context);
        }
    }

    @Test
    void freeFlightNeedsNoFrictionRetries() {
        for (var params : List.of(P,
                                  P.with("bodyMass", 2)
                                   .with("hammerBalance", .5),
                                  P.with("bodyMass", 20)
                                   .with("hammerBalance", 1))) {
            var s = new PotPhysicsState(0, 0, 0, 0);
            s.setHeadOffset(1.4, .2);
            s.aim(1.2, .2);
            var solver = HammerPhysics.substepWithSolver(s, List.of(), 0, 0, params);
            assertTrue(solver.outerLoops > 0 && solver.outerLoops <= 2, "outerLoops=" + solver.outerLoops);
            // With no contact or travel limit, the two orthogonal motors settle in a single update.
            // Each solve needs at most one more pass to see that the impulses have stopped changing.
            assertTrue(solver.totalPasses > 0 && solver.totalPasses <= 1 + solver.outerLoops,
                       "passes=" + solver.totalPasses);
            for (int slot = 0; slot < 8; slot++) {
                assertEquals(0, solver.normalImpulse[slot]);
                assertEquals(0, solver.tangentImpulse[slot]);
            }
        }
    }

    @Test
    void solverPassCountStaysBoundedAcrossFlatCornerAndHangingPoses() {
        var flatFloor = List.of(new Box(-50, -1, 50, 0, P.stoneFriction(), P.gripSpeed(), 1));
        var flat = new PotPhysicsState(0, 0, 0, 0);
        flat.setHeadOffset(.2, HEAD - SHOULDER);
        flat.aim(flat.headRelU(), flat.headRelV());
        int flatMax = maxPasses(flat, flatFloor, 64, 0, 0);
        assertTrue(flatMax <= 500, "flat max totalPasses=" + flatMax);

        var cornerTerrain = List.of(new Box(-50, -1, 50, 0, P.stoneFriction(), P.gripSpeed(), 1),
                                    new Box(1.2, 0, 3.2, 2.0, P.stoneFriction(), P.gripSpeed(), 2));
        var corner = new PotPhysicsState(0, 0, 0, 0);
        corner.setHeadOffset(1.2 - HEAD, .5);
        corner.aim(1.5, 1.0);
        int cornerMax = maxPasses(corner, cornerTerrain, 64, 5, 2);
        assertTrue(cornerMax <= 4_000, "corner max totalPasses=" + cornerMax);

        var hangingTerrain = List.of(new Box(1.0, 2.0, 4.0, 3.0, P.stoneFriction(), P.gripSpeed(), 1));
        var hanging = new PotPhysicsState(0, 1.0, 0, 0);
        hanging.setHeadOffset(1.0 + HEAD, 3.0 + HEAD - (1.0 + SHOULDER));
        hanging.aim(hanging.headRelU(), hanging.headRelV() - .5);
        int hangMax = maxPasses(hanging, hangingTerrain, 64, 0, -2);
        assertTrue(hangMax <= 10_000, "hanging max totalPasses=" + hangMax);
    }

    private static int maxPasses(PotPhysicsState s, List<Box> boxes, int steps, double mu, double mv) {
        int worst = 0;
        for (int i = 0; i < steps; i++) {
            Solver solver = HammerPhysics.substepWithSolver(s, boxes, mu, mv, P);
            assertTrue(solver.outerLoops <= 25, "outerLoops=" + solver.outerLoops + " at step " + i);
            worst = Math.max(worst, solver.totalPasses);
        }
        return worst;
    }
}
