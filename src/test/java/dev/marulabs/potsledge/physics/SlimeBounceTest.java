package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.marulabs.potsledge.physics.HammerPhysics.MAX_POT_SPEED;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static org.junit.jupiter.api.Assertions.*;

class SlimeBounceTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;
    private static final Box FLOOR = new Box(-4, -1, 4, 0, .17, 6.5, 1);
    private static final Box SLIME = FLOOR.asSpringy();

    private static PotPhysicsState drop(double height, double speed) {
        var state = new PotPhysicsState(0, height, 0, 0);
        state.setHeadOffset(1.5, 0);
        state.aim(1.5, 0);
        state.vv = -speed;
        return state;
    }

    @Test
    void fractionOfIncomingSpeedIsReturnedOnTheActualLandingOnly() {
        for (double speed : new double[]{10, 50, MAX_POT_SPEED}) {
            for (double fraction : new double[]{0, .25, .8, 1}) {
                var p = P.with("slimeBounce", fraction);
                for (double gap : new double[]{0, .01, .9 * speed * HammerPhysics.STEP_DT}) {
                    var state = drop(gap, speed);
                    var ordinary = state.copy();
                    HammerPhysics.substep(ordinary, List.of(FLOOR), 0, 0, p);
                    var hit = HammerPhysics.substep(state, List.of(SLIME), 0, 0, p);
                    assertEquals(speed, hit.potSpeed(), 1e-5);
                    assertEquals(0, state.v, 1e-8);
                    assertEquals(fraction == 0 ? ordinary.vv : fraction * speed, state.vv, 1e-7);
                    HammerPhysics.substep(state, List.of(SLIME), 0, 0, p);
                    if (fraction > 0) {
                        assertTrue(state.v > 0, "the pot must actually leave the surface");
                    }
                }
            }
        }
        var airborne = drop(.25, 10);
        HammerPhysics.substep(airborne, List.of(SLIME), 0, 0, P);
        assertTrue(airborne.vv < -9.9);
    }

    @Test
    void aTickOfGravitySeparatesSmallSettlingMotionsFromRebounds() {
        for (double gravity : new double[]{5, 22, 60}) {
            var p = P.with("gravity", gravity);
            double threshold = gravity * .05;
            for (double speed : new double[]{threshold / 2, threshold, threshold + .01}) {
                var state = drop(0, speed);
                HammerPhysics.substep(state, List.of(SLIME), 0, 0, p);
                assertEquals(speed > threshold ? speed * .8 : 0, state.vv, 1e-8);
            }
        }
    }

    @Test
    void aReboundPreservesHammerMassMomentum() {
        var state = drop(0, 20);
        var normal = HammerPhysics.substepWithSolver(state.copy(), List.of(FLOOR), 0, 0, P);
        var slime = HammerPhysics.substepWithSolver(state, List.of(SLIME), 0, 0, P);
        double balance = P.hammerBalance();
        assertEquals((1 - balance) * normal.vy[Solver.BODY] + balance * normal.vy[Solver.HAMMER],
                     (1 - balance) * slime.vy[Solver.BODY] + balance * slime.vy[Solver.HAMMER],
                     1e-8);
        assertEquals(16, slime.vy[Solver.BODY], 1e-8);
    }

    @Test
    void clearingAnOverlapAfterATurnIsNotALanding() {
        var state = drop(-.01, 10);
        var ordinary = state.copy();
        HammerPhysics.substep(ordinary, List.of(FLOOR), 0, 0, P);
        HammerPhysics.substep(state, List.of(SLIME), 0, 0, P);
        assertEquals(0, state.v, 1e-8);
        assertEquals(ordinary.vv, state.vv);
    }

    @Test
    void restingSlimeDoesNotLaunchThePot() {
        var state = drop(0, 0);
        var p = P.with("slimeBounce", 1);
        for (int step = 0; step < 1000; step++) {
            HammerPhysics.substep(state, List.of(SLIME), 0, 0, p);
            assertEquals(0, state.v, 1e-8);
            assertEquals(0, state.vv, 1e-8);
        }
    }

    @Test
    void aRealDropBouncesToAFiniteHeightAndSettlesAgain() {
        var state = drop(3, 0);
        double peak = 0;
        boolean bounced = false;
        for (int i = 0; i < 3200; i++) {
            HammerPhysics.substep(state, List.of(SLIME), 0, 0, P);
            if (state.vv > 0 && Math.abs(state.v) < 1e-8) {
                bounced = true;
            }
            if (bounced) {
                peak = Math.max(peak, state.v);
            }
            assertTrue(state.v >= -1e-8);
        }
        assertTrue(bounced);
        assertTrue(peak > .25 && peak < 3, "rebound height " + peak);
        assertEquals(0, state.v, 1e-7);
        assertEquals(0, state.vv, 1e-7);
    }

    @Test
    void brushingTheWallOrCeilingNeverTriggersTheBottomRebound() {
        var wall = new Box(WIDTH / 2, -2, 1, .7, .17, 6.5, 1);
        var ceiling = new Box(-.1, TORSO_TOP, .1, TORSO_TOP + .5, .17, 6.5, 1);
        for (var face : List.of(wall, ceiling)) {
            var plain = drop(0, face == wall ? 30 : -30);
            plain.vu = face == wall ? 14 : 0;
            var slime = plain.copy();
            HammerPhysics.substep(plain, List.of(face), 0, 0, P);
            HammerPhysics.substep(slime, List.of(face.asSpringy()), 0, 0, P);
            assertEquals(plain.vv, slime.vv);
            assertEquals(plain.vu, slime.vu);
        }
    }

    @Test
    void aHeadAlreadyOnAnotherBlockDoesNotStrikeItAgainWhenThePotBounces() {
        var slime = new Box(-4, -1, .6, 0, .17, 6.5, 1).asSpringy();
        var platform = new Box(.6, -1, 4, 0, .15, 6, 2);
        for (boolean resting : new boolean[]{true, false}) {
            var state = drop(0, 20);
            state.setHeadOffset(1.2, HEAD - SHOULDER);
            state.aim(state.headRelU(), state.headRelV());
            if (resting) {
                state.omega = -state.vv * Math.cos(state.angle) / state.length;
                state.extensionSpeed = -state.vv * Math.sin(state.angle);
            }
            var terrain = List.of(slime, platform);
            var first = HammerPhysics.substep(state, terrain, 0, 0, P);
            assertEquals(resting ? 0 : 20, first.speed(), 1e-6);
            assertTrue(state.vv > 0);
            assertEquals(HEAD, state.headV(), 1e-8);
            var next = HammerPhysics.substep(state, terrain, 0, 0, P);
            assertEquals(0, next.speed(), 1e-6, "the rebound alone should not activate the platform");
        }
    }

    @Test
    void landingTheHeadOnSlimeHasExactlyTheSameResponseAsOrdinaryGround() {
        var floor = new Box(1, -1, 2, 0, .17, 6.5, 1);
        var plain = drop(HEAD + .01 - SHOULDER, 20);
        var slime = plain.copy();
        for (int step = 0; step < 16; step++) {
            var normal = HammerPhysics.substep(plain, List.of(floor), 0, 0, P);
            var bounced = HammerPhysics.substep(slime, List.of(floor.asSpringy()), 0, 0, P);
            if (step == 0) {
                assertTrue(bounced.speed() > 19);
            }
            assertEquals(normal, bounced);
            assertEquals(plain.v, slime.v);
            assertEquals(plain.vv, slime.vv);
            assertEquals(plain.headV(), slime.headV());
            assertEquals(plain.omega, slime.omega);
        }
    }

    @Test
    void contactAcrossASeamDoesNotDependOnBoxOrderOrOverrideFriction() {
        var right = new Box(0, -1, 2, 0, 0, 1, 1).asSpringy();
        var left = new Box(-2, -1, 0, 0, .4, 12, 2);
        for (var terrain : List.of(List.of(left, right), List.of(right, left), List.of(SLIME))) {
            var state = drop(.01, 10);
            HammerPhysics.substep(state, terrain, 0, 0, P);
            assertEquals(8, state.vv, 1e-8);
        }
    }
}
