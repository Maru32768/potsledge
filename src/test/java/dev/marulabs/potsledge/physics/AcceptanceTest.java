package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.util.List;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static org.junit.jupiter.api.Assertions.*;

// The behaviour docs/physics-spec.md requires, checked only through the public contract.
class AcceptanceTest {
    // The reference measurements are reproduced at these values; DEFAULT is tuned for play away from them.
    static final PhysicsParams MEASURED = PhysicsParams.DEFAULT.with("mouseSensitivity", 1.5)
                                                               .with("stoneFriction", .8)
                                                               .with("potGrip", 1)
                                                               .with("headGrip", 10)
                                                               .with("gripSpeed", 4)
                                                               .with("gravity", 24)
                                                               .with("swingSpeed", 880)
                                                               .with("swingGain", 60)
                                                               .with("swingForce", 225);
    private static final PhysicsParams P = MEASURED;

    private static Box box(double left, double bottom, double right, double top, double friction) {
        return new Box(left, bottom, right, top, friction, P.gripSpeed(), 0);
    }

    // The mouse sensitivity the reference recordings were taken at.
    private static final PhysicsParams RECORDED = P.with("mouseSensitivity", 1.926);
    private static final double GRIP = P.stoneFriction();
    private static final Surface STONE_SURFACE = new Surface(GRIP, P.gripSpeed());
    private static final Box STONE = box(-100, -1, 100, 0, GRIP);
    private static final Box STEP = box(1.5, 0, 30, 2, GRIP);
    private static final double HEAD_ON_FLOOR = PotPhysicsState.HEAD - PotPhysicsState.SHOULDER;
    private final PotPhysicsState s = new PotPhysicsState(0, 0, 0, 0);

    private static int steps(double seconds) {
        return (int) Math.round(seconds / STEP_DT);
    }

    private static void idle(PotPhysicsState st, double seconds, List<Box> terrain, PhysicsParams p) {
        for (int i = 0; i < steps(seconds); i++) {
            HammerPhysics.substep(st, terrain, 0, 0, p);
        }
    }

    // Raw mouse counts spread evenly over the stroke (screen up is +V), then no input.
    private static void stroke(PotPhysicsState st,
                               double countsU,
                               double countsV,
                               double seconds,
                               double thenSeconds,
                               List<Box> terrain,
                               PhysicsParams p) {
        int moving = steps(seconds);
        for (int i = 0; i < moving; i++) {
            HammerPhysics.substep(st, terrain, countsU / moving, countsV / moving, p);
        }
        idle(st, thenSeconds, terrain, p);
    }

    private static PotPhysicsState resting(double headRelU, double headRelV) {
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.setHeadOffset(headRelU, headRelV);
        st.aim(st.headRelU(), st.headRelV());
        idle(st, .5, List.of(STONE), RECORDED);
        return st;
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

    @Test
    void potStandsOnASlopeAndLeansDownhillWithoutSliding() {
        double grade = Math.tan(Math.toRadians(23));
        for (var p : List.of(MEASURED, PhysicsParams.DEFAULT)) {
            var ramp = new Box(-4, -3, 4, 4 * grade, p.stoneFriction(), p.gripSpeed(), 1).withRises(0, 8 * grade);
            var terrain = List.of(ramp);
            var pose = new PotPhysicsState(0, PotPhysicsState.WIDTH / 2 * grade, 0, 0);
            double y = pose.v;
            idle(pose, 1, terrain, p);
            for (int i = 0; i <= steps(3.1); i++) {
                HammerPhysics.substep(pose, terrain, 0, 0, p);
                double lean = -Math.toDegrees(pose.tilt);
                assertTrue(lean >= 16 && lean <= 18, "downhill lean=" + lean + " at " + i);
                assertEquals(0, pose.u, 1e-7);
                assertEquals(y, pose.v, 1e-7);
                assertEquals(0, pose.vu, 1e-7);
                assertEquals(0, pose.vv, 1e-7);
                assertEquals((p.bodyMass() + 1) * p.gravity(), pose.load, .2);
            }
        }
    }

    @Test
    void quickSidewaysFlickExtendsTheHammerOnTheFarSide() {
        s.setHeadOffset(1.0, 1.0);
        s.aim(1.0, 1.0);
        idle(s, .5, List.of(STONE), RECORDED);
        stroke(s, -900, 0, .12, .28, List.of(STONE), RECORDED);
        assertTrue(Math.cos(s.angle) < -.95 && s.length > .95 * PotPhysicsState.MAX,
                   "angle=" + Math.toDegrees(s.angle) + " length=" + s.length);
    }

    @Test
    void slowSidewaysStrokeDoesNotSwingAcross() {
        s.setHeadOffset(2.3, 0);
        s.aim(2.3, 0);
        idle(s, .5, List.of(STONE), RECORDED);
        stroke(s, -900, 0, .6, .3, List.of(STONE), RECORDED);
        assertTrue(Math.cos(s.angle) > .9, "swung across to angle=" + Math.toDegrees(s.angle));
    }

    @Test
    void raisingTheMouseLiftsARestingHammer() {
        s.setHeadOffset(1.3, HEAD_ON_FLOOR);
        s.aim(1.3, HEAD_ON_FLOOR);
        idle(s, .5, List.of(STONE), RECORDED);
        stroke(s, 0, 700, .35, .5, List.of(STONE), RECORDED);
        double deg = Math.toDegrees(s.angle);
        assertTrue(deg > 15 && deg < 60, "angle=" + deg);
    }

    @Test
    void swingingUnderThePotOnFlatGroundBarelyMovesIt() {
        s.setHeadOffset(-2.3, 0);
        s.aim(-2.3, 0);
        idle(s, .5, List.of(STONE), RECORDED);
        double startU = s.u, peak = s.v;
        int moving = steps(.12);
        for (int i = 1; i <= steps(1); i++) {
            HammerPhysics.substep(s, List.of(STONE), i <= moving ? 900.0 / moving : 0, 0, RECORDED);
            peak = Math.max(peak, s.v);
            if (i == steps(.45)) {
                assertTrue(Math.cos(s.angle) > .95 && s.length > 2.15,
                           "at 0.45 s angle=" + Math.toDegrees(s.angle) + " length=" + s.length);
            }
        }
        assertTrue(Math.abs(s.u - startU) < .5 && peak < .3, "pot moved by " + (s.u - startU) + ", rose to " + peak);
    }

    // How far the pot ends up from a stroke to the left with the head resting on the floor to its right.
    private static double rowStroke(double counts, double seconds) {
        var st = resting(1.27, HEAD_ON_FLOOR);
        double from = st.u;
        stroke(st, -counts, 0, seconds, 1.7 - seconds, List.of(STONE), RECORDED);
        return st.u - from;
    }

    @Test
    void quickRowingStrokeVaultsThePotOverTheHead() {
        assertEquals(2.5, rowStroke(400, .1), .36);
    }

    @Test
    void fasterRowingStrokeCarriesThePotLessFar() {
        double[] counts = {400, 500, 600, 720, 800};
        double before = Double.POSITIVE_INFINITY;
        for (double c : counts) {
            double carried = rowStroke(c, .1);
            assertTrue(carried < before, c + " counts carried the pot " + carried + ", a slower stroke " + before);
            before = carried;
        }
    }

    @Test
    void rowingFlickTooFastToGripLeavesThePotBehind() {
        var st = resting(1.27, HEAD_ON_FLOOR);
        stroke(st, -800, 0, .1, 1.6, List.of(STONE), RECORDED);
        assertTrue(Math.abs(st.u) < 1 && Math.cos(st.angle) < -.9,
                   "pot at u=" + st.u + ", hammer at " + Math.toDegrees(st.angle));
    }

    @Test
    void pullingUpOntoAStepLandsNearItsEdge() {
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

    @Test
    void quickDownwardPushLaunchesHigh() {
        double peak = mousePush(-533, .0625);
        assertTrue(peak > 3.5, "quick push peak " + peak);
    }

    @Test
    void sensitivityMultipliesRawCounts() {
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

    @Test
    void fasterFlickLaunchesHigherForTheSameMouseTravel() {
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

    @Test
    void frameRateDoesNotChangeTheOutcome() {
        for (double[] push : new double[][]{{5333, .15, .6}, {2160, .3, 1}}) {
            double at60 = gestureAt(60, push[0], push[1], push[2]);
            for (int fps : new int[]{30, 120, 144, 240}) {
                assertEquals(at60,
                             gestureAt(fps, push[0], push[1], push[2]),
                             Math.max(.1, Math.abs(at60) * .08),
                             "diverged at " + fps + " FPS for " + push[0] + " counts/s");
            }
        }
    }

    @Test
    void frameRateDoesNotChangeARowAlongTheFloor() {
        for (double counts : new double[]{400, 600, 720, 800}) {
            double at60 = rowAt(60, counts);
            for (int fps : new int[]{30, 120, 144, 240}) {
                assertEquals(at60,
                             rowAt(fps, counts),
                             Math.max(.1, Math.abs(at60) * .08),
                             "diverged at " + fps + " FPS for " + counts + " counts");
            }
        }
    }

    // The client's own frame loop, given the mouse's counts a frame at a time.
    private static void playAtFrameRate(PotPhysicsState st,
                                        int fps,
                                        double countsPerSecondU,
                                        double countsPerSecondV,
                                        double pushSeconds,
                                        double seconds,
                                        PhysicsParams p,
                                        Runnable eachStep) {
        var drive = new PotDrive(st);
        var terrain = List.of(STONE);
        var events = new PotDrive.Events() {
            @Override
            public void onSubstep(PotPhysicsState state, HammerPhysics.Impact impact, int stepOfTick) {
                eachStep.run();
            }
        };
        double frameDt = 1.0 / fps;
        for (int f = 0; f < Math.round(seconds * fps); f++) {
            double share = f < pushSeconds * fps ? frameDt : 0;
            drive.addMouse(countsPerSecondU * share, countsPerSecondV * share);
            drive.advance(frameDt, true, 0, state -> terrain, p, events);
        }
    }

    private static double gestureAt(int fps, double countsPerSecond, double pushSeconds, double seconds) {
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.setHeadOffset(.15, HEAD_ON_FLOOR);
        st.aim(st.headRelU(), st.headRelV());
        double[] peak = {0};
        playAtFrameRate(st, fps, 0, -countsPerSecond, pushSeconds, seconds, P, () -> peak[0] = Math.max(peak[0], st.v));
        return peak[0];
    }

    // The same stroke as rowStroke, 0.1 s long, delivered frame by frame.
    private static double rowAt(int fps, double counts) {
        var st = resting(1.27, HEAD_ON_FLOOR);
        double from = st.u;
        playAtFrameRate(st, fps, -counts / .1, 0, .1, 1.7, RECORDED, () -> {
        });
        return st.u - from;
    }

    @Test
    void pogoLaunchesThePot() {
        s.setHeadOffset(.2, HEAD_ON_FLOOR);
        double peak = 0;
        for (int i = 0; i < steps(2); i++) {
            if (i < steps(.5)) {
                s.aim(.2, -PotPhysicsState.CONTROL);
            }
            HammerPhysics.substep(s, List.of(STONE), 0, 0, P);
            peak = Math.max(peak, s.v);
        }
        assertTrue(peak > 1.5, "pogo height was " + peak);
    }

    @Test
    void slowGroundPressHoistsWithoutLiftingTheHead() {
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

    @Test
    void hookAndPullUpAStep() {
        holdWorldTarget(.5, 3.6, .5, STONE, STEP);
        holdWorldTarget(2.0, 2.6, .5, STONE, STEP);
        holdWorldTarget(2.0, 2.0, .5, STONE, STEP);
        assertTrue(s.headU() > 1.5 && s.headV() >= 2.0 + PotPhysicsState.HEAD - .01,
                   "hook pose head=(" + s.headU() + "," + s.headV() + ")");
        for (int i = 0; i < 4; i++) {
            holdWorldTarget(2.2, .2, .5, STONE, STEP);
            holdShoulderTarget(-.6, -1.4, .5, STONE, STEP);
            if (s.v > 1.99) {
                break;
            }
            holdWorldTarget(2.0 + s.u, 2.6, .5, STONE, STEP);
            holdWorldTarget(2.0 + s.u, 2.0, .5, STONE, STEP);
        }
        holdShoulderTarget(1.0, 0, 1, STONE, STEP);
        assertEquals(2.0, s.v, .001, "pot did not climb onto the step: u=" + s.u);
    }

    @Test
    void hangingFromALedgeHoldsForAMinute() {
        Box ledge = box(1.9, 1.8, 5, 2, GRIP);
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

    @Test
    void fastHeadLandingOnALedgeDoesNotBounceOrSlip() {
        Box cliff = box(1.2, -10, 8.0, 2.0, GRIP);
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
                if (headBottom <= 2.001 && drop.headU() > 1.2 - PotPhysicsState.HEAD) {
                    touched = true;
                }
                if (touched) {
                    maxRebound = Math.max(maxRebound, drop.vv);
                }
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

    @Test
    void iceGivesTheHeadNoGrip() {
        double stone = row(STONE), ice = row(box(-100, -1, 100, 0, 0));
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

    @Test
    void slidingAcrossIceBlockSeamsDoesNotSnag() {
        var tiles = List.of(box(-3, -1, -2, 0, 0), box(-2, -1, -1, 0, 0), box(-1, -1, 0, 0, 0), box(0, -1, 1, 0, 0));
        s.vu = -4.0;
        s.setHeadOffset(0, 1.0);
        holdShoulderTarget(0, 1.0, .5, tiles.toArray(Box[]::new));
        assertTrue(s.u < -1.7 && s.vu < -3.4, "snagged: u=" + s.u + " vu=" + s.vu);
    }

    @Test
    void swingingInTheAirDoesNotPropelThePot() {
        assertEquals(airborneDrift(false), airborneDrift(true), .05);
    }

    private static double airborneDrift(boolean swing) {
        var st = new PotPhysicsState(0, 40, 0, 0);
        st.vu = 3;
        st.setHeadOffset(1.5, 0);
        for (int i = 0; i < steps(1.6); i++) {
            double t = i * STEP_DT;
            boolean out = (int) (t / .15) % 2 == 0;
            if (swing && t < .6) {
                st.aim(out ? -.4 : 1.6, out ? 1.2 : .3);
            } else {
                st.aim(1.5, 0);
            }
            HammerPhysics.substep(st, List.of(), 0, 0, P);
        }
        return st.u;
    }

    // {highest point, height once everything has settled} for a straight-down push with the head at the feet.
    private static double[] pushDown(double counts, double seconds) {
        var st = resting(.2, HEAD_ON_FLOOR);
        int moving = steps(seconds);
        double peak = 0;
        for (int i = 0; i < steps(2.3); i++) {
            HammerPhysics.substep(st, List.of(STONE), 0, i < moving ? -counts / moving : 0, RECORDED);
            peak = Math.max(peak, st.v);
        }
        return new double[]{peak, st.v};
    }

    @Test
    void slowDownwardPushHoistsThePotAndHoldsItUp() {
        // {counts, seconds, measured rise, measured height once settled}
        double[][] measured = {{208, .0625, .51, .49}, {208, .125, .16, .15}, {208, .25, .10, .07}, {208, .375, .06, .04}, {208, .75, .01, 0}, {300, .15, .48, .47}, {300, .3, .24, .23}, {415, .25, .76, .75}, {415, .375, .49, .48}, {415, .75, .23, .21}};
        for (double[] m : measured) {
            double[] push = pushDown(m[0], m[1]);
            String stroke = m[0] + " counts in " + m[1] + " s";
            assertEquals(m[2], push[0], .1, stroke + " rise");
            assertEquals(m[3], push[1], .1, stroke + " settled");
        }
    }

    @Test
    void strongSlowPushHoistsHighAndSettlesLower() {
        double[] push = pushDown(830, .75);
        assertEquals(1.27, push[1], .1, "settled");
        assertTrue(push[0] >= push[1] && push[0] < 1.6, "rose to " + push[0]);
    }

    @Test
    void fastDownwardPushJumpsToTheMeasuredHeight() {
        // {counts, seconds, measured apex}
        double[][] measured = {{415, .0625, 4.01}, {600, .1, 3.97}, {830, .0625, 4.14}, {830, .125, 3.99}, {830, .25, 3.87}};
        for (double[] m : measured) {
            double[] push = pushDown(m[0], m[1]);
            String stroke = m[0] + " counts in " + m[1] + " s";
            assertEquals(m[2], push[0], .26, stroke);
            assertEquals(0, push[1], .01, stroke + " did not land");
        }
    }

    // {head travel, seconds until the head has covered half of it} for a stroke with the hammer held up in the air.
    private static double[] airStroke(boolean around, double counts, double seconds) {
        double h = 1.62 * Math.sqrt(.5);
        var st = resting(h, h);
        double du = (around ? -1 : 1) * Math.sqrt(.5), dv = Math.sqrt(.5);
        double fromU = st.headRelU(), fromV = st.headRelV();
        int moving = steps(seconds), total = steps(seconds + 1);
        double[] travel = new double[total];
        for (int i = 0; i < total; i++) {
            HammerPhysics.substep(st,
                                  List.of(STONE),
                                  i < moving ? du * counts / moving : 0,
                                  i < moving ? dv * counts / moving : 0,
                                  RECORDED);
            travel[i] = Math.hypot(st.headRelU() - fromU, st.headRelV() - fromV);
        }
        int half = 0;
        while (travel[half] < travel[total - 1] / 2) {
            half++;
        }
        return new double[]{travel[total - 1], (half + 1) * STEP_DT};
    }

    @Test
    void headFollowsAStrokeInTheAirAsMeasured() {
        // {1 = around the shoulder / 0 = outward, counts, seconds, measured head travel, measured half time}
        // The half times have the recording's 0.05 s display delay taken off.
        double[][] measured = {{1, 160, .08, .21, .068}, {1, 200, .1, .28, .088}, {1, 240, .12, .36, .096}, {1, 400, .2, .66, .132}, {1, 400, .8, .38, .472}, {1, 800, .4, 1.38, .244}, {0, 200, .2, .10, .180}, {0, 400, .4, .27, .312}};
        for (double[] m : measured) {
            double[] head = airStroke(m[0] == 1, m[1], m[2]);
            String stroke = (m[0] == 1 ? "around " : "outward ") + m[1] + " counts in " + m[2] + " s";
            assertEquals(m[3], head[0], .08, stroke + " travel");
            assertEquals(m[4], head[1], .03, stroke + " half time");
        }
    }

    @Test
    void shortFlickFlingsTheHeadFar() {
        double flick = airStroke(true, 240, .03)[0], quick = airStroke(true, 400, .1)[0];
        assertTrue(flick > 1.32 && flick < 2.05, "240 counts in 0.03 s moved the head by " + flick);
        assertTrue(quick > 1.13 && quick < 1.42, "400 counts in 0.1 s moved the head by " + quick);
    }

    @Test
    void fullFlickSwingsAtTheMeasuredTopSpeed() {
        double h = 1.62 * Math.sqrt(.5);
        var st = resting(h, h);
        double fastest = 0, before = st.angle;
        int moving = steps(.05);
        for (int i = 0; i < steps(.3); i++) {
            HammerPhysics.substep(st,
                                  List.of(STONE),
                                  i < moving ? -800.0 * Math.sqrt(.5) / moving : 0,
                                  i < moving ? 800.0 * Math.sqrt(.5) / moving : 0,
                                  RECORDED);
            fastest = Math.max(fastest, Math.abs(Math.IEEEremainder(st.angle - before, 2 * Math.PI)) / STEP_DT);
            before = st.angle;
        }
        assertEquals(15.5, fastest, 1.5, "rad/s");
    }

    @Test
    void shortestHammerSweepsUnderThePotWithoutTouchingTheFloor() {
        double highest = 0;
        for (int i = 0; i < steps(1.5); i++) {
            double a = Math.toRadians(-46 - 87 * Math.min(1, i * STEP_DT));
            s.aim(.5 * Math.cos(a), .5 * Math.sin(a));
            if (i == 0) {
                s.setHeadOffset(PotPhysicsState.MIN * Math.cos(a), PotPhysicsState.MIN * Math.sin(a));
            }
            HammerPhysics.substep(s, List.of(STONE), 0, 0, P);
            highest = Math.max(highest, s.v);
        }
        assertTrue(Math.toDegrees(s.angle) < -130, "angle=" + Math.toDegrees(s.angle));
        assertEquals(0, highest, .005);
    }

    @Test
    void swingingInTheAirShiftsThePotByTheHammersSmallShare() {
        var st = new PotPhysicsState(0, 40, 0, 0);
        st.setHeadOffset(2, 0);
        double from = st.headRelU();
        for (int i = 0; i < steps(.4); i++) {
            st.aim(-2, 0);
            HammerPhysics.substep(st, List.of(), 0, 0, P);
        }
        double share = st.u / (from - st.headRelU());
        assertTrue(share > .06 && share < .08, "pot moved by " + share + " of the head's travel");
    }

    @Test
    void potFallsAtTheMeasuredGravity() {
        var st = new PotPhysicsState(0, 40, 0, 0);
        st.setHeadOffset(0, -PotPhysicsState.MAX);
        st.aim(0, -PotPhysicsState.MAX);
        idle(st, .3, List.of(), P);
        assertTrue(st.vv < -22 * .3 && st.vv > -25 * .3, "fell at " + st.vv + " blocks/s after 0.3 s");
    }

    @Test
    void onlyTheHeadCollidesNotTheShaft() {
        var shaftObstacle = box(.55, 1.0, .75, 1.3, GRIP);
        s.setHeadOffset(1.6 * Math.cos(-.35), 1.6 * Math.sin(-.35));
        float impact = 0;
        for (int i = 0; i < HammerPhysics.STEPS; i++) {
            s.aim(.8, 1.4);
            impact = Math.max(impact,
                              HammerPhysics.substep(s, List.of(shaftObstacle), 0, 0, P)
                                           .speed());
        }
        assertEquals(0f, impact, 1e-6);
        assertTrue(s.angle > .1, "angle=" + s.angle);
    }

    private static double wallPush(double side, double height, double counts, double friction) {
        return wallPush(side, height, counts, friction, STONE_SURFACE, P);
    }

    private static double wallPush(double side,
                                   double height,
                                   double counts,
                                   double friction,
                                   Surface surface,
                                   PhysicsParams params) {
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.setHeadOffset(side * (1.5 - PotPhysicsState.HEAD), height);
        st.aim(st.headRelU(), st.headRelV());
        var floor = new Box(-100, -1, 100, 0, friction, params.gripSpeed(), 0);
        var wall = new Box(2 * side - .5, 0, 2 * side + .5, 3, surface.friction(), surface.gripSpeed(), 0);
        stroke(st, side * counts, 0, .3, 0, List.of(floor, wall), params);
        assertEquals(0, st.v, 1e-6);
        return -side * st.u;
    }

    @Test
    void aHorizontalPushSlidesThePotAccordingToTheFloorAcrossWallMaterials() {
        double ice = Surface.DEFAULTS.get("minecraft:ice")
                                     .friction();
        for (double side : new double[]{-1, 1}) {
            for (double height : new double[]{HEAD_ON_FLOOR, -.4, 0, .4}) {
                for (double counts : new double[]{400, 600, 900}) {
                    double onStone = wallPush(side, height, counts, GRIP);
                    double onIce = wallPush(side, height, counts, ice);
                    if (counts >= 600) {
                        assertTrue(onStone > .05);
                    }
                    assertTrue(onIce > onStone + .05);
                    for (var entry : Surface.DEFAULTS.entrySet()) {
                        String context = entry.getKey() + " at height " + height + ", counts " + side * counts;
                        assertEquals(onStone, wallPush(side, height, counts, GRIP, entry.getValue(), P), .001, context);
                        assertEquals(onIce, wallPush(side, height, counts, ice, entry.getValue(), P), .001, context);
                    }
                }
            }
        }
    }

    @Test
    void weakHammerGripOnAnIcyWallCannotBypassGroundFriction() {
        var defaults = PhysicsParams.DEFAULT;
        var weak = defaults.with("headGrip", .01)
                           .with("headSlip", 0);
        double stone = defaults.stoneFriction();
        double ice = Surface.DEFAULTS.get("minecraft:ice")
                                     .friction();
        for (var params : List.of(defaults, weak)) {
            for (double side : new double[]{-1, 1}) {
                for (double height : new double[]{HEAD_ON_FLOOR, -.4, .4}) {
                    for (double counts : new double[]{300, 600}) {
                        double onStone = wallPush(side, height, counts, stone, Surface.BASE, params);
                        double onIce = wallPush(side, height, counts, ice, Surface.BASE, params);
                        if (counts == 300) {
                            assertEquals(0, onStone, 1e-6);
                        } else {
                            assertTrue(onStone > .35);
                        }
                        assertTrue(onIce > onStone + .05);
                        for (var wall : Surface.DEFAULTS.values()) {
                            String context = wall + " at " + height + ", stroke=" + side * counts + ", grip="
                                    + params.headGrip();
                            assertEquals(onStone, wallPush(side, height, counts, stone, wall, params), 1e-8, context);
                            assertEquals(onIce, wallPush(side, height, counts, ice, wall, params), 1e-8, context);
                        }
                    }
                }
            }
        }
    }

    private static PotPhysicsState wallStroke(Surface surface, double height, double countsU, double countsV) {
        var wall = new Box(1.5, 0, 2.5, 3, surface.friction(), surface.gripSpeed(), 0);
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.setHeadOffset(1.36, height);
        st.aim(st.headRelU(), st.headRelV());
        stroke(st, countsU, countsV, .15, .7, List.of(STONE, wall), P);
        return st;
    }

    @Test
    void aFastSidewaysPushCoastsTheSameDistanceAfterLeavingTheWall() {
        for (double height : new double[]{-.76, .72}) {
            var stone = wallStroke(STONE_SURFACE, height, 900, 0);
            assertTrue(stone.u < -1 && stone.headU() < 1.36);
            assertEquals(0, stone.vu, .001);
            for (var wall : Surface.DEFAULTS.values()) {
                var ice = wallStroke(wall, height, 900, 0);
                assertEquals(stone.u, ice.u, .001);
                assertEquals(0, ice.vu, .001);
            }
        }
    }

    @Test
    void theHeadSlidesUpAnIcyWallButGripsAStoneWall() {
        var stone = wallStroke(STONE_SURFACE, HEAD_ON_FLOOR, 200, 600);
        var ice = wallStroke(Surface.DEFAULTS.get("minecraft:ice"), HEAD_ON_FLOOR, 200, 600);
        assertEquals(1.36, stone.headU(), .001);
        assertEquals(1.36, ice.headU(), .001);
        assertEquals(PotPhysicsState.HEAD, stone.headV(), .001);
        assertTrue(ice.headV() > PotPhysicsState.SHOULDER);
    }

    @Test
    void aGentleWallPushSlidesThePotOnlyOnSlipperyGround() {
        for (double side : new double[]{-1, 1}) {
            for (double height : new double[]{HEAD_ON_FLOOR, -.9, -.85, -.4, 0, .4}) {
                assertEquals(0, wallPush(side, height, 400, GRIP), 1e-6);
                assertTrue(wallPush(side,
                                    height,
                                    400,
                                    Surface.DEFAULTS.get("minecraft:ice")
                                                    .friction()) > .05);
            }
        }
    }

    @Test
    void aStrongWallPushOvercomesFloorFriction() {
        double stone = wallPush(1, 0, 600, GRIP);
        assertTrue(stone > .05, "stone " + stone);
        assertTrue(wallPush(1, 0, 600, .2) > stone + .1);
        assertTrue(wallPush(1, 0, 600, 2) < stone - .05);
    }

    @Test
    void theFloorStillGripsWhenTheHeadBracesDiagonallyAgainstAWall() {
        s.setHeadOffset(1.36, -.8);
        var terrain = List.of(STONE, STEP);
        for (int i = 0; i < steps(.3); i++) {
            s.aim(1.60, -.88);
            HammerPhysics.substep(s, terrain, 0, 0, P);
            assertTrue(s.load > 0);
            assertEquals(0, s.u, 1e-6);
            assertEquals(1.36, s.headU(), 1e-6);
        }
    }

    @Test
    void potKeepsMovingWhileTheHeadSlidesOnAWall() {
        var wall = box(1.14, -5, 2.0, 5, .2);
        s.setHeadOffset(1.0, 0.0);
        s.vv = 8.0;
        s.extensionSpeed = 4.0;
        s.aim(1.5, 0);
        HammerPhysics.substep(s, List.of(wall), 0, 0, P);
        assertTrue(s.v > .02, "pot vertical motion froze on head contact: v=" + s.v);
        assertTrue(s.headU() <= 1.00001);
    }

    @Test
    void turningThePlaneMovesTheHeadOutOfAWall() {
        var headWall = box(.35, -1, 1.4, 3, GRIP);
        s.setHeadOffset(PotPhysicsState.MIN, 0);
        HammerPhysics.fitToPlane(s, ignored -> List.of(headWall));
        assertTrue(s.headU() < .35 - PotPhysicsState.HEAD + 1e-6 && s.length >= PotPhysicsState.MIN);
    }

    // The pot stands with its middle a quarter of its width past the end of a block, the hammer held up.
    private static final Box LEDGE = box(-10, -1, 0, 0, GRIP);

    private static PotPhysicsState standingPastTheLedge() {
        var st = new PotPhysicsState(0, 0, 0, 0);
        st.u = PotPhysicsState.WIDTH / 4;
        st.setHeadOffset(-.9, .9);
        st.aim(st.headRelU(), st.headRelV());
        return st;
    }

    @Test
    void potLeansOverTheEndOfABlockAndStaysThere() {
        var st = standingPastTheLedge();
        double headU = st.headU(), headV = st.headV(), steepest = 0;
        idle(st, .3, List.of(LEDGE), P);
        double early = Math.toDegrees(st.tilt);
        assertTrue(early > 13 && early < 19, "leaned " + early + " degrees after 0.3 s");
        for (int i = 0; i < steps(3); i++) {
            HammerPhysics.substep(st, List.of(LEDGE), 0, 0, P);
            steepest = Math.max(steepest, Math.toDegrees(st.tilt));
        }
        double settled = Math.toDegrees(st.tilt);
        assertTrue(settled > 13 && settled < 19, "settled at " + settled + " degrees");
        assertTrue(steepest < settled + .01, "rocked to " + steepest + " before settling at " + settled);
        assertEquals(PotPhysicsState.WIDTH / 4, st.u, .01, "the pot slid");
        assertEquals(0, st.v, 1e-6);
        assertEquals(0, Math.hypot(st.headU() - headU, st.headV() - headV), .02, "the lean moved the hammer");
    }

    @Test
    void landingOnTheEndOfABlockDoesNotRockThePot() {
        var st = standingPastTheLedge();
        st.v = 2;
        double steepest = 0;
        for (int i = 0; i < steps(3); i++) {
            HammerPhysics.substep(st, List.of(LEDGE), 0, 0, P);
            steepest = Math.max(steepest, Math.toDegrees(st.tilt));
        }
        double settled = Math.toDegrees(st.tilt);
        assertEquals(0, st.v, 1e-6);
        assertTrue(settled > 13 && settled < 19, "settled at " + settled + " degrees");
        assertTrue(steepest < settled + .01, "rocked to " + steepest + " before settling at " + settled);
    }

    @Test
    void potStandsUprightOnFlatGroundWhateverTheHammerDoes() {
        var st = resting(1.0, HEAD_ON_FLOOR);
        for (int round = 0; round < 3; round++) {
            stroke(st, 0, -415, .25, .5, List.of(STONE), RECORDED);
            stroke(st, -600, 300, .15, .3, List.of(STONE), RECORDED);
            stroke(st, 600, -300, .15, .3, List.of(STONE), RECORDED);
            assertEquals(0, st.tilt, 0);
        }
    }

    @Test
    void leaningPotStraightensOnceItIsInTheAir() {
        var st = standingPastTheLedge();
        idle(st, 2, List.of(LEDGE), P);
        idle(st, .25, List.of(), P);
        double early = Math.toDegrees(st.tilt);
        assertTrue(early > 5, "already back to " + early + " degrees after 0.25 s");
        idle(st, .35, List.of(), P);
        assertTrue(Math.abs(Math.toDegrees(st.tilt)) < 2,
                   "still at " + Math.toDegrees(st.tilt) + " degrees after 0.6 s");
    }

    @Test
    void swingingTheHammerInTheAirDoesNotTiltThePot() {
        var st = new PotPhysicsState(0, 40, 0, 0);
        st.setHeadOffset(1.1, 1.1);
        st.aim(1.1, 1.1);
        for (int round = 0; round < 3; round++) {
            for (double counts : new double[]{-600, 600}) {
                int moving = steps(.15);
                for (int i = 0; i < moving; i++) {
                    HammerPhysics.substep(st, List.of(), counts / moving, 0, RECORDED);
                    assertTrue(Math.abs(Math.toDegrees(st.tilt)) <= 2, "tilted " + Math.toDegrees(st.tilt));
                }
            }
        }
    }
}
