package dev.marulabs.gettingoverit.physics;

import static dev.marulabs.gettingoverit.physics.HammerPhysics.STEP_DT;
import static org.junit.jupiter.api.Assertions.*;
import dev.marulabs.gettingoverit.physics.CollisionWorld.Box;
import java.util.List;
import org.junit.jupiter.api.Test;

// The behaviour docs/physics-spec.md requires, checked only through the public contract.
class AcceptanceTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;
    // The mouse sensitivity the reference recordings were taken at.
    private static final PhysicsParams RECORDED = P.with("mouseSensitivity", 1.926);
    private static final double GRIP = P.stoneFriction();
    private static final Box STONE = new Box(-100, -1, 100, 0, GRIP);
    private static final Box STEP = new Box(1.5, 0, 30, 2, GRIP);
    private static final double HEAD_ON_FLOOR = PotPhysicsState.HEAD - PotPhysicsState.SHOULDER;
    private final PotPhysicsState s = new PotPhysicsState(0, 0, 0, 0);

    private static int steps(double seconds) {
        return (int) Math.round(seconds / STEP_DT);
    }

    private static void idle(PotPhysicsState st, double seconds, List<Box> terrain, PhysicsParams p) {
        for (int i = 0; i < steps(seconds); i++) HammerPhysics.substep(st, terrain, 0, 0, p);
    }

    // Raw mouse counts spread evenly over the stroke (screen up is +V), then no input.
    private static void stroke(PotPhysicsState st, double countsU, double countsV, double seconds,
                               double thenSeconds, List<Box> terrain, PhysicsParams p) {
        int moving = steps(seconds);
        for (int i = 0; i < moving; i++) HammerPhysics.substep(st, terrain, countsU / moving, countsV / moving, p);
        idle(st, thenSeconds, terrain, p);
    }

    private void holdShoulderTarget(double relU, double relV, double seconds, Box... boxes) {
        for (int i = 0; i < steps(seconds); i++) {
            s.aim(relU, relV);
            HammerPhysics.substep(s, List.of(boxes), 0, 0, P);
        }
    }

    private void holdWorldTarget(double worldU, double worldV, double seconds, Box... boxes) {
        for (int i = 0; i < steps(seconds); i++) {
            s.aim(worldU - s.u, worldV - (s.v + PotPhysicsState.SHOULDER));
            HammerPhysics.substep(s, List.of(boxes), 0, 0, P);
        }
    }

    @Test void quickSidewaysFlickExtendsTheHammerOnTheFarSide() {
        s.setHeadOffset(1.0, 1.0);
        s.aim(1.0, 1.0);
        idle(s, .5, List.of(STONE), RECORDED);
        stroke(s, -900, 0, .12, .28, List.of(STONE), RECORDED);
        assertTrue(Math.cos(s.angle) < -.95 && s.length > .95 * PotPhysicsState.MAX,
                "angle=" + Math.toDegrees(s.angle) + " length=" + s.length);
    }

    @Test void slowSidewaysStrokeDoesNotSwingAcross() {
        s.setHeadOffset(2.3, 0);
        s.aim(2.3, 0);
        idle(s, .5, List.of(STONE), RECORDED);
        stroke(s, -900, 0, .6, .3, List.of(STONE), RECORDED);
        assertTrue(Math.cos(s.angle) > .9, "swung across to angle=" + Math.toDegrees(s.angle));
    }

    @Test void raisingTheMouseLiftsARestingHammer() {
        s.setHeadOffset(1.3, HEAD_ON_FLOOR);
        s.aim(1.3, HEAD_ON_FLOOR);
        idle(s, .5, List.of(STONE), RECORDED);
        stroke(s, 0, 700, .35, .5, List.of(STONE), RECORDED);
        double deg = Math.toDegrees(s.angle);
        assertTrue(deg > 15 && deg < 60, "angle=" + deg);
    }

    @Test void swingingUnderThePotOnFlatGroundBarelyMovesIt() {
        s.setHeadOffset(-2.3, 0);
        s.aim(-2.3, 0);
        idle(s, .5, List.of(STONE), RECORDED);
        double startU = s.u, peak = s.v;
        int moving = steps(.12);
        for (int i = 1; i <= steps(1); i++) {
            HammerPhysics.substep(s, List.of(STONE), i <= moving ? 900.0 / moving : 0, 0, RECORDED);
            peak = Math.max(peak, s.v);
            if (i == steps(.45)) {
                assertTrue(Math.cos(s.angle) > .95 && s.length > .95 * PotPhysicsState.MAX,
                        "at 0.45 s angle=" + Math.toDegrees(s.angle) + " length=" + s.length);
            }
        }
        assertTrue(Math.abs(s.u - startU) < .5 && peak < .3, "pot moved by " + (s.u - startU) + ", rose to " + peak);
    }

    @Test void rowingAlongTheFloorMovesAtAWalkingPace() {
        s.setHeadOffset(1.3, HEAD_ON_FLOOR);
        double fastest = 0;
        for (int i = 0; i < 4 * steps(.8); i++) {
            boolean reach = i % steps(.8) < steps(.4);
            s.aim(reach ? 1.3 : -.4, HEAD_ON_FLOOR - .1);
            HammerPhysics.substep(s, List.of(STONE), 0, 0, P);
            fastest = Math.max(fastest, Math.hypot(s.vu, s.vv));
        }
        assertTrue(s.u > 3 && s.u < 7 && fastest < 11, "rowed to u=" + s.u + " at up to " + fastest + " blocks/s");
    }

    @Test void pullingUpOntoAStepLandsNearItsEdge() {
        double fastest = 0;
        double[][] targets = {{.5, 3.6}, {2.0, 2.6}, {2.0, 2.0}, {2.2, .2}};
        for (double[] target : targets) {
            for (int i = 0; i < steps(.5); i++) {
                s.aim(target[0] - s.u, target[1] - (s.v + PotPhysicsState.SHOULDER));
                HammerPhysics.substep(s, List.of(STONE, STEP), 0, 0, P);
                fastest = Math.max(fastest, Math.hypot(s.vu, s.vv));
            }
        }
        for (int i = 0; i < steps(1.5); i++) {
            s.aim(i < steps(.5) ? -.6 : 1.0, i < steps(.5) ? -1.4 : 0);
            HammerPhysics.substep(s, List.of(STONE, STEP), 0, 0, P);
            fastest = Math.max(fastest, Math.hypot(s.vu, s.vv));
        }
        assertEquals(2.0, s.v, .001, "pot did not climb onto the step: u=" + s.u);
        assertTrue(s.u < 5 && fastest < 12, "landed at u=" + s.u + " after moving at up to " + fastest + " blocks/s");
    }

    @Test void quickDownwardPushLaunchesHigh() {
        double peak = mousePush(-533, .0625);
        assertTrue(peak > 3.5, "quick push peak " + peak);
    }

    @Test void sensitivityMultipliesRawCounts() {
        var doubled = new PotPhysicsState(0, 0, 0, 0);
        var plain = new PotPhysicsState(0, 0, 0, 0);
        for (var st : List.of(doubled, plain)) {
            st.setHeadOffset(1.5, 0);
            st.aim(1.5, 0);
        }
        for (int i = 0; i < steps(.3); i++) {
            HammerPhysics.substep(doubled, List.of(STONE), -3, 2, P.with("mouseSensitivity", 2.0));
            HammerPhysics.substep(plain, List.of(STONE), -6, 4, P.with("mouseSensitivity", 1.0));
        }
        assertEquals(plain.targetU, doubled.targetU, 1e-9);
        assertEquals(plain.targetV, doubled.targetV, 1e-9);
        assertEquals(plain.angle, doubled.angle, 1e-9);
        assertEquals(plain.length, doubled.length, 1e-9);
    }

    @Test void fasterFlickLaunchesHigherForTheSameMouseTravel() {
        double slow = mousePush(-533, .375), fast = mousePush(-533, .0625);
        assertTrue(fast > slow + .3, "fast flick peak " + fast + " vs slow push " + slow);
    }

    private static double mousePush(double counts, double seconds) {
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.setHeadOffset(.15, HEAD_ON_FLOOR);
        st.aim(st.headRelU(), st.headRelV());
        int moving = steps(seconds);
        double peak = 0;
        for (int i = 0; i < steps(1.5); i++) {
            HammerPhysics.substep(st, List.of(STONE), 0, i < moving ? counts / moving : 0, P);
            peak = Math.max(peak, st.v);
        }
        return peak;
    }

    @Test void frameRateDoesNotChangeTheOutcome() {
        for (double[] push : new double[][]{{5333, .15, .6}, {2160, .3, 1}}) {
            double at60 = gestureAt(60, push[0], push[1], push[2]);
            for (int fps : new int[]{30, 120, 144, 240}) {
                assertEquals(at60, gestureAt(fps, push[0], push[1], push[2]), Math.max(.1, Math.abs(at60) * .08),
                        "diverged at " + fps + " FPS for " + push[0] + " counts/s");
            }
        }
    }

    // Mirrors the client: each frame's counts are spread evenly over the substeps that frame runs.
    private static double gestureAt(int fps, double countsPerSecond, double pushSeconds, double seconds) {
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.setHeadOffset(.15, HEAD_ON_FLOOR);
        st.aim(st.headRelU(), st.headRelV());
        double frameDt = 1.0 / fps, acc = 0, peak = 0;
        for (int f = 0; f < Math.round(seconds * fps); f++) {
            double counts = f < pushSeconds * fps ? -countsPerSecond * frameDt : 0;
            acc += frameDt;
            int n = (int) (acc / STEP_DT);
            for (int i = 0; i < n; i++) {
                acc -= STEP_DT;
                HammerPhysics.substep(st, List.of(STONE), 0, counts / n, P);
                peak = Math.max(peak, st.v);
            }
        }
        return peak;
    }

    @Test void pogoLaunchesThePot() {
        s.setHeadOffset(.2, HEAD_ON_FLOOR);
        double peak = 0;
        for (int i = 0; i < steps(2); i++) {
            if (i < steps(.5)) s.aim(.2, -PotPhysicsState.CONTROL);
            HammerPhysics.substep(s, List.of(STONE), 0, 0, P);
            peak = Math.max(peak, s.v);
        }
        assertTrue(peak > 1.5, "pogo height was " + peak);
    }

    @Test void slowGroundPressHoistsWithoutLiftingTheHead() {
        s.setHeadOffset(.15, HEAD_ON_FLOOR);
        double maxHeadLift = 0;
        for (int i = 0; i < steps(2); i++) {
            s.aim(s.headRelU(), s.headRelV() - .25);
            HammerPhysics.substep(s, List.of(STONE), 0, 0, P);
            maxHeadLift = Math.max(maxHeadLift, s.headV() - PotPhysicsState.HEAD);
        }
        assertTrue(s.v > .6, "hoist height was only " + s.v);
        assertTrue(maxHeadLift <= .02, "hammer bounced off floor by " + maxHeadLift);
    }

    @Test void hookAndPullUpAStep() {
        holdWorldTarget(.5, 3.6, .5, STONE, STEP);
        holdWorldTarget(2.0, 2.6, .5, STONE, STEP);
        holdWorldTarget(2.0, 2.0, .5, STONE, STEP);
        assertTrue(s.headU() > 1.5 && s.headV() >= 2.0 + PotPhysicsState.HEAD - .01,
                "hook pose head=(" + s.headU() + "," + s.headV() + ")");
        for (int i = 0; i < 4; i++) {
            holdWorldTarget(2.2, .2, .5, STONE, STEP);
            holdShoulderTarget(-.6, -1.4, .5, STONE, STEP);
            if (s.v > 1.99) break;
            holdWorldTarget(2.0 + s.u, 2.6, .5, STONE, STEP);
            holdWorldTarget(2.0 + s.u, 2.0, .5, STONE, STEP);
        }
        holdShoulderTarget(1.0, 0, 1, STONE, STEP);
        assertEquals(2.0, s.v, .001, "pot did not climb onto the step: u=" + s.u);
    }

    @Test void hangingFromALedgeHoldsForAMinute() {
        Box ledge = new Box(1.9, 1.8, 5, 2, GRIP);
        s.setHeadOffset(2.0, 2.0 + PotPhysicsState.HEAD - PotPhysicsState.SHOULDER);
        s.aim(s.headRelU(), s.headRelV());
        idle(s, 1, List.of(ledge), P);
        double settledHeadU = s.headU(), settledPotV = s.v;
        idle(s, 59, List.of(ledge), P);
        assertEquals(2.0 + PotPhysicsState.HEAD, s.headV(), .01);
        assertEquals(settledHeadU, s.headU(), .02);
        assertEquals(settledPotV, s.v, .05);
        assertTrue(s.v < .5, "pot should hang below the ledge: v=" + s.v);
    }

    @Test void fastHeadLandingOnALedgeDoesNotBounceOrSlip() {
        Box cliff = new Box(1.2, -10, 8.0, 2.0, GRIP);
        for (double fallSpeed : new double[]{-8.0, -14.0, -20.0}) {
            var drop = new PotPhysicsState(0, 1.4, 0, 0);
            drop.vv = fallSpeed;
            drop.setHeadOffset(1.65, .05);
            drop.aim(drop.headRelU(), drop.headRelV());
            boolean touched = false;
            double maxRebound = 0;
            for (int i = 0; i < steps(2); i++) {
                HammerPhysics.substep(drop, List.of(cliff), 0, 0, P);
                double headBottom = drop.headV() - PotPhysicsState.HEAD;
                if (headBottom <= 2.001 && drop.headU() > 1.2 - PotPhysicsState.HEAD) touched = true;
                if (touched) maxRebound = Math.max(maxRebound, drop.vv);
                assertTrue(drop.headU() + PotPhysicsState.HEAD <= 1.2 + 1e-6 || headBottom >= 2.0 - 1e-6,
                        "head entered the cliff at (" + drop.headU() + "," + drop.headV() + ")");
            }
            assertTrue(touched, "never contacted cliff for vv0=" + fallSpeed);
            assertTrue(maxRebound <= .05 * Math.abs(fallSpeed),
                    "bounced on cliff catch (vv0=" + fallSpeed + ", maxRebound=" + maxRebound + ")");
            assertTrue(drop.headU() >= 1.2 && Math.abs(drop.headV() - (2.0 + PotPhysicsState.HEAD)) <= .02,
                    "slipped off cliff for vv0=" + fallSpeed + ": head=(" + drop.headU() + "," + drop.headV() + ")");
            assertTrue(Math.abs(drop.vv) < .05 && drop.v > -2.5,
                    "failed to arrest fall for vv0=" + fallSpeed + ": v=" + drop.v + ", vv=" + drop.vv);
        }
    }

    @Test void iceGivesTheHeadNoGrip() {
        double stone = row(STONE), ice = row(new Box(-100, -1, 100, 0, 0));
        assertTrue(stone > ice + .5, "stone row " + stone + " vs ice row " + ice);
    }

    private static double row(Box floor) {
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.setHeadOffset(1.3, HEAD_ON_FLOOR);
        for (int i = 0; i < steps(.3); i++) {
            st.aim(1.3, -PotPhysicsState.SHOULDER);
            HammerPhysics.substep(st, List.of(floor), 0, 0, P);
        }
        double start = st.u;
        for (int i = 0; i < steps(.5); i++) {
            st.aim(-.6, -1.4);
            HammerPhysics.substep(st, List.of(floor), 0, 0, P);
        }
        return st.u - start;
    }

    @Test void slidingAcrossIceBlockSeamsDoesNotSnag() {
        var tiles = List.of(new Box(-3, -1, -2, 0, 0), new Box(-2, -1, -1, 0, 0),
                new Box(-1, -1, 0, 0, 0), new Box(0, -1, 1, 0, 0));
        s.vu = -4.0;
        s.setHeadOffset(0, 1.0);
        holdShoulderTarget(0, 1.0, .5, tiles.toArray(Box[]::new));
        assertTrue(s.u < -1.7 && s.vu < -3.4, "snagged: u=" + s.u + " vu=" + s.vu);
    }

    @Test void swingingInTheAirDoesNotPropelThePot() {
        assertEquals(airborneDrift(false), airborneDrift(true), .05);
    }

    private static double airborneDrift(boolean swing) {
        var st = new PotPhysicsState(0, 40, 0, 0);
        st.vu = 3;
        st.setHeadOffset(1.5, 0);
        for (int i = 0; i < steps(1.6); i++) {
            double t = i * STEP_DT;
            boolean out = (int) (t / .15) % 2 == 0;
            if (swing && t < .6) st.aim(out ? -.4 : 1.6, out ? 1.2 : .3);
            else st.aim(1.5, 0);
            HammerPhysics.substep(st, List.of(), 0, 0, P);
        }
        return st.u;
    }

    @Test void onlyTheHeadCollidesNotTheShaft() {
        var shaftObstacle = new Box(.55, 1.0, .75, 1.3, GRIP);
        s.setHeadOffset(1.6 * Math.cos(-.35), 1.6 * Math.sin(-.35));
        float impact = 0;
        for (int i = 0; i < HammerPhysics.STEPS; i++) {
            s.aim(.8, 1.4);
            impact = Math.max(impact, HammerPhysics.substep(s, List.of(shaftObstacle), 0, 0, P).speed());
        }
        assertEquals(0f, impact, 1e-6);
        assertTrue(s.angle > .1, "angle=" + s.angle);
    }

    @Test void potKeepsMovingWhileTheHeadSlidesOnAWall() {
        var wall = new Box(1.14, -5, 2.0, 5, .2);
        s.setHeadOffset(1.0, 0.0);
        s.vv = 8.0;
        s.extensionSpeed = 4.0;
        s.aim(1.5, 0);
        HammerPhysics.substep(s, List.of(wall), 0, 0, P);
        assertTrue(s.v > .02, "pot vertical motion froze on head contact: v=" + s.v);
        assertTrue(s.headU() <= 1.00001);
    }

    @Test void turningThePlaneMovesTheHeadOutOfAWall() {
        var headWall = new Box(.35, -1, 1.4, 3, GRIP);
        s.setHeadOffset(PotPhysicsState.MIN, 0);
        HammerPhysics.fitToPlane(s, ignored -> List.of(headWall));
        assertTrue(s.headU() < .35 - PotPhysicsState.HEAD + 1e-6 && s.length >= PotPhysicsState.MIN);
    }
}
