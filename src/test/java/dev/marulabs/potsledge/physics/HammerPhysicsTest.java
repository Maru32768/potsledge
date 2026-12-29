package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.DoubleRange;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static org.junit.jupiter.api.Assertions.*;

// The invariants docs/physics-spec.md lists under "Body and hammer motion", over random poses, terrain and input.
class HammerPhysicsTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;

    private static Box box(double left, double bottom, double right, double top, double friction) {
        return new Box(left, bottom, right, top, friction, P.gripSpeed(), 0);
    }

    private static final PhysicsParams LIMP = P.with("swingForce", 0)
                                               .with("extendForce", 0);
    private static final Box FLOOR = box(-50, -1, 50, 0, P.stoneFriction());
    // The shaft's angle when a hammer 1.6 long rests its head on the floor the pot stands on.
    private static final double HEAD_ON_FLOOR_ANGLE = Math.asin((HEAD - SHOULDER) / 1.6);

    private static double headVu(PotPhysicsState s) {
        return s.vu + s.extensionSpeed * Math.cos(s.angle) - s.omega * s.length * Math.sin(s.angle);
    }

    private static double headVv(PotPhysicsState s) {
        return s.vv + s.extensionSpeed * Math.sin(s.angle) + s.omega * s.length * Math.cos(s.angle);
    }

    // The hammer's unit mass sits hammerBalance of the way from the shoulder to the head.
    private static double hammerU(PotPhysicsState s, PhysicsParams p) {
        return s.u + p.hammerBalance() * s.headRelU();
    }

    private static double hammerV(PotPhysicsState s, PhysicsParams p) {
        return s.v + SHOULDER + p.hammerBalance() * s.headRelV();
    }

    private static double energy(PotPhysicsState s, PhysicsParams p) {
        double c = p.hammerBalance();
        double hammerVu = (1 - c) * s.vu + c * headVu(s), hammerVv = (1 - c) * s.vv + c * headVv(s);
        return .5 * p.bodyMass() * (s.vu * s.vu + s.vv * s.vv) + .5 * (hammerVu * hammerVu + hammerVv * hammerVv)
                + p.gravity() * (p.bodyMass() * s.v + hammerV(s, p));
    }

    // The pot stands at least this high above the floor, raised further if the head would otherwise be in it.
    private static PotPhysicsState pose(double height, double angle, double length) {
        var s = new PotPhysicsState(0, height + Math.max(0, HEAD - SHOULDER - length * Math.sin(angle)), 0, 0);
        s.setHeadOffset(length * Math.cos(angle), length * Math.sin(angle));
        s.aim(s.headRelU(), s.headRelV());
        return s;
    }

    // A mass may round a block's corner within one substep, so only a crossing made while this squarely
    // level with the block is a pass through it.
    private static final double LEVEL = .05;

    // {left, bottom, right, top} of the pot, the torso and the head.
    private static double[][] shapes(PotPhysicsState s) {
        return new double[][]{{s.u - WIDTH / 2, s.v, s.u + WIDTH / 2, s.v + HEIGHT}, {s.u - TORSO_WIDTH / 2, s.v
                + HEIGHT, s.u + TORSO_WIDTH / 2, s.v
                        + TORSO_TOP}, {s.headU() - HEAD, s.headV() - HEAD, s.headU() + HEAD, s.headV() + HEAD}};
    }

    // How far the shape would have to move along one axis to be clear of the box. Measuring the overlap
    // instead would miss a box of no width, which overlaps nothing however far inside a shape it is.
    private static double depth(Box b, double[] shape, boolean vertical) {
        return vertical ? Math.min(shape[3] - b.bottom(), b.top() - shape[1])
                : Math.min(shape[2] - b.left(), b.right() - shape[0]);
    }

    // Whether the pot, the torso or the head is more than slack deep inside the box.
    private static boolean inside(double[][] shapes, Box b, double slack) {
        for (double[] shape : shapes) {
            if (depth(b, shape, false) > slack && depth(b, shape, true) > slack) {
                return true;
            }
        }
        return false;
    }

    // Whether a shape went from one side of the box to the other while level with it, which a thin box
    // lets happen between two poses that are both outside it.
    private static boolean passedThrough(double[][] before, double[][] after, Box b) {
        for (int i = 0; i < before.length; i++) {
            for (int axis = 0; axis < 2; axis++) {
                double low = axis == 0 ? b.left() : b.bottom(), high = axis == 0 ? b.right() : b.top();
                boolean swapped = (before[i][axis + 2] <= low + 1e-6 && after[i][axis] >= high - 1e-6)
                        || (before[i][axis] >= high - 1e-6 && after[i][axis + 2] <= low + 1e-6);
                if (swapped && depth(b, before[i], axis == 0) > LEVEL && depth(b, after[i], axis == 0) > LEVEL) {
                    return true;
                }
            }
        }
        return false;
    }

    // A floor with ledges, walls, ice and the zero-width slivers PlaneBasis.sliceAabb produces, none of
    // them touching the starting pose.
    private static List<Box> clutter(Random random, PotPhysicsState start) {
        var boxes = new ArrayList<Box>(List.of(FLOOR));
        for (int i = 0; i < 14; i++) {
            double left = random.nextDouble(-6, 6), bottom = random.nextDouble(-.5, 5);
            double width = random.nextInt(5) == 0 ? 0 : random.nextDouble(.1, 3);
            var box = box(left,
                          bottom,
                          left + width,
                          bottom + random.nextDouble(.1, 3),
                          random.nextBoolean() ? P.stoneFriction() : 0);
            if (!inside(shapes(start), box, -.05)) {
                boxes.add(box);
            }
        }
        return boxes;
    }

    @Property(tries = 60)
    void aSlimeFloorCannotReturnEnergyTransferredToTheHammer(@ForAll long seed, @ForAll boolean braking) {
        var random = new Random(seed);
        double speed = random.nextDouble(3, 90);
        var s = pose(random.nextDouble() * speed * HammerPhysics.STEP_DT,
                     random.nextDouble(-.3, 1.2),
                     random.nextDouble(MIN, MAX));
        s.vv = -speed;
        s.vu = random.nextDouble(-5, 5);
        s.omega = random.nextDouble(-35, 35);
        s.extensionSpeed = random.nextDouble(-8, 8);
        checkSlimeEnergy(s, (braking ? P : LIMP).with("slimeBounce", 1));
    }

    @Test
    void brakingDuringAFullReboundCannotCreateEnergy() {
        var s = pose(.025, 0, 1.5);
        s.vv = -10;
        s.omega = 10 / 1.5;
        checkSlimeEnergy(s, P.with("slimeBounce", 1));
        assertTrue(s.vv > 9, "a capped rebound should still lift the pot");
    }

    private static void checkSlimeEnergy(PotPhysicsState s, PhysicsParams p) {
        double before = energy(s, p);
        HammerPhysics.substep(s, List.of(FLOOR.asSpringy()), 0, 0, p);
        double after = energy(s, p);
        assertTrue(after <= before + 1e-9 * (Math.abs(before) + 100), "gained " + (after - before));
    }

    @Property(tries = 60)
    void aLimpOrBrakingHammerNeverGainsEnergy(@ForAll long seed, @ForAll boolean braking) {
        var random = new Random(seed);
        var s = pose(random.nextDouble(.5, 6), random.nextDouble(-Math.PI, Math.PI), random.nextDouble(MIN, MAX));
        var terrain = random.nextBoolean() ? List.<Box>of() : clutter(random, s);
        s.vu = random.nextDouble(-8, 8);
        s.vv = random.nextDouble(-8, 8);
        s.omega = random.nextDouble(-8, 8);
        s.extensionSpeed = random.nextDouble(-8, 8);
        PhysicsParams p = braking ? P : LIMP;
        double before = energy(s, p), scale = Math.abs(before) + 100;
        for (int i = 0; i < 960; i++) {
            // Re-aiming at the head keeps both motors' target speeds at zero.
            if (braking) {
                s.aim(s.headRelU(), s.headRelV());
            }
            HammerPhysics.substep(s, terrain, 0, 0, p);
            double after = energy(s, p);
            assertTrue(after <= before + 1e-9 * scale, "gained " + (after - before) + " at step " + i);
            before = after;
        }
    }

    // These seeds hang the body under an ice block while the head skims along its top, which the random
    // tries reach only about once in a thousand: the first needs the arc correction to be paid for out of
    // the speeds, the second needs the solve to run until it has settled.
    @Test
    void aHeadSkimmingIceAboveAHangingBodyGainsNoEnergy() {
        aLimpOrBrakingHammerNeverGainsEnergy(-1605220553506042561L, false);
        aLimpOrBrakingHammerNeverGainsEnergy(-1933836315237160629L, false);
    }

    @Property(tries = 60)
    void theShaftStaysInsideItsTravelAndStopsDeadAtTheEnds(@ForAll long seed) {
        var random = new Random(seed);
        var s = pose(random.nextDouble(0, 4), random.nextDouble(-Math.PI, Math.PI), random.nextDouble(MIN, MAX));
        var terrain = clutter(random, s);
        double countsU = 0, countsV = 0;
        for (int i = 0; i < 1600; i++) {
            if (i % 40 == 0) {
                boolean still = random.nextInt(3) == 0;
                countsU = still ? 0 : random.nextDouble(-60, 60);
                countsV = still ? 0 : random.nextDouble(-60, 60);
            }
            HammerPhysics.substep(s, terrain, countsU, countsV, P);
            assertTrue(s.length >= MIN && s.length <= MAX, "length " + s.length + " at step " + i);
        }

        for (double end : new double[]{MAX, MIN}) {
            var free = pose(20, random.nextDouble(-Math.PI, Math.PI), random.nextDouble(MIN, MAX));
            double reach = end == MAX ? CONTROL - .3 : .5;
            boolean arrived = false;
            for (int i = 0; i < 640; i++) {
                free.aim(reach * Math.cos(free.angle), reach * Math.sin(free.angle));
                HammerPhysics.substep(free, List.of(), 0, 0, P);
                // The substep that arrives still reports the speed it arrived with.
                if (arrived) {
                    assertEquals(end, free.length, 1e-12, "left the end of the travel at step " + i);
                    // A turning shaft carries one substep's worth of its old tangent, which the limit takes out again.
                    assertEquals(0,
                                 free.extensionSpeed,
                                 free.omega * free.omega * end * STEP_DT + 1e-9,
                                 "still moving along the shaft at step " + i);
                }
                // The last step onto the end can round to either side of it.
                if (Math.abs(free.length - end) < 1e-12) {
                    arrived = true;
                }
            }
            assertTrue(arrived, "never reached " + end);
        }
    }

    @Property(tries = 60)
    void swingingInTheAirLeavesTheCentreOfMassOnItsPath(@ForAll long seed) {
        var random = new Random(seed);
        var s = pose(50, random.nextDouble(-Math.PI, Math.PI), random.nextDouble(MIN, MAX));
        s.vu = random.nextDouble(-10, 10);
        s.vv = random.nextDouble(-10, 10);
        double total = P.bodyMass() + 1, keep = Math.exp(-P.airDrag() * STEP_DT);
        double u = (P.bodyMass() * s.u + hammerU(s, P)) / total, v = (P.bodyMass() * s.v + hammerV(s, P)) / total;
        double vu = s.vu, vv = s.vv;
        double countsU = 0, countsV = 0;
        for (int i = 0; i < 640; i++) {
            if (i % 30 == 0) {
                countsU = random.nextDouble(-60, 60);
                countsV = random.nextDouble(-60, 60);
            }
            HammerPhysics.substep(s, List.of(), countsU, countsV, P);
            // Gravity and drag alone, whatever the motors did.
            vu *= keep;
            vv = (vv - P.gravity() * STEP_DT) * keep;
            u += vu * STEP_DT;
            v += vv * STEP_DT;
            assertEquals(u, (P.bodyMass() * s.u + hammerU(s, P)) / total, 1e-7, "centre of mass u at step " + i);
            assertEquals(v, (P.bodyMass() * s.v + hammerV(s, P)) / total, 1e-7, "centre of mass v at step " + i);
        }
    }

    @Property(tries = 120)
    void nothingEntersTerrain(@ForAll long seed, @ForAll @DoubleRange(min = 0, max = 118) double speed) {
        var random = new Random(seed);
        var s = pose(random.nextDouble(0, 6), random.nextDouble(-Math.PI, Math.PI), random.nextDouble(MIN, MAX));
        var terrain = clutter(random, s);
        // Near the pot's top speed a substep carries the head further than its own size, which is what it
        // takes to clear a thin block between two poses.
        double heading = random.nextDouble(-Math.PI, Math.PI);
        s.vu = speed * Math.cos(heading);
        s.vv = speed * Math.sin(heading);
        double countsU = 0, countsV = 0;
        for (int i = 0; i < 1280; i++) {
            if (i % 25 == 0) {
                boolean still = random.nextInt(3) == 0;
                countsU = still ? 0 : random.nextDouble(-80, 80);
                countsV = still ? 0 : random.nextDouble(-80, 80);
            }
            double[][] before = shapes(s);
            var impact = HammerPhysics.substep(s, terrain, countsU, countsV, P);
            double[][] after = shapes(s);
            for (Box box : terrain) {
                boolean penetrated = inside(after, box, 1e-6);
                if (penetrated || passedThrough(before, after, box)) {
                    fail((penetrated ? "inside " : "passed through ") + box + " at step " + i + ": pot=(" + s.u + ","
                            + s.v + ") head=(" + s.headU() + "," + s.headV() + ")");
                }
            }
            assertTrue(Math.hypot(s.vu, s.vv) <= HammerPhysics.MAX_POT_SPEED + 1e-9);
            assertTrue(impact.speed() >= 0 && impact.speed() <= 160 && impact.scrape() >= 0 && impact.scrape() <= 160);
        }
    }

    // One substep at this speed would carry the head, whole, to the far side of the sliver in front of it,
    // which is the one crossing that leaves no pose inside the block to be caught.
    @Test
    void aFastHeadDoesNotJumpABlockOfNoWidth() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1.5, 0);
        s.aim(1.5, 0);
        s.vu = 115;
        var sliver = box(1.66, .5, 1.66, 1.6, P.stoneFriction());
        double[][] before = shapes(s);
        HammerPhysics.substep(s, List.of(sliver), 0, 0, P);
        assertFalse(inside(shapes(s), sliver, 1e-6), "head at " + s.headU());
        assertFalse(passedThrough(before, shapes(s), sliver), "head at " + s.headU());
    }

    @Test
    void aHeadStoppedByTerrainCannotPushThePotPastItsTopSpeed() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1, 0);
        s.vu = 72;
        s.vv = -96;
        HammerPhysics.substep(s, List.of(box(1.2, -.2, 2.2, .8, .8)), 0, 0, P);
        assertTrue(Math.hypot(s.vu, s.vv) <= HammerPhysics.MAX_POT_SPEED + 1e-9, "speed " + Math.hypot(s.vu, s.vv));
    }

    // The head skims an ice block at full reach while the falling body drags it in, and the torso ends up
    // under a second block, so no move along the shaft can bring it back to its length.
    @Test
    void aShaftThatTerrainWillNotLetBackToItsLengthStaysInsideItsTravel() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(.35, 2.3435);
        s.aim(.35, 2.3435);
        s.vv = -22;
        s.omega = 13;
        var terrain = List.of(box(-.5, 2.5, 1, 3.263, 0), box(.255, 1.58, 1.5, 2.5, .8));
        for (int i = 0; i < 320; i++) {
            HammerPhysics.substep(s, terrain, 0, 0, P);
            assertTrue(s.length >= MIN && s.length <= MAX, "length " + s.length + " at step " + i);
            for (Box box : terrain) {
                assertFalse(inside(shapes(s), box, 1e-6), "inside " + box + " at step " + i);
            }
        }
    }

    @Test
    void aHeadThatClearsACornerWithinTheSubstepDoesNotTouchIt() {
        var rising = new PotPhysicsState(0, 0, 0, 0);
        rising.setHeadOffset(1, 0);
        rising.vu = 10;
        rising.vv = 20;
        var impact = HammerPhysics.substep(rising, List.of(box(1.16, 0, 2.16, .921, 0)), 0, 0, P);
        assertEquals(0f, impact.speed());
        assertEquals(0f, impact.scrape());
        assertTrue(rising.vu > 9.9, "slowed to " + rising.vu);

        var runningOff = new PotPhysicsState(0, 3, 0, 0);
        runningOff.setHeadOffset(1, 0);
        runningOff.vu = 10;
        runningOff.vv = -20;
        impact = HammerPhysics.substep(runningOff, List.of(box(.5, 3.5, .861, 3.9, 0)), 0, 0, P);
        assertEquals(0f, impact.speed());
        assertEquals(0f, impact.scrape());
        assertTrue(runningOff.vv < -19.9, "slowed to " + runningOff.vv);
    }

    @Test
    void aSkimmingHeadRubsEvenWhenASlowOneDoesNot() {
        double[] speed = new double[2];
        for (int i = 0; i < 2; i++) {
            var s = pose(0, HEAD_ON_FLOOR_ANGLE, 1.6);
            s.aim(s.headRelU(), s.headRelV() - .5);
            s.vu = 3 * P.gripSpeed();
            var p = P.with("headGrip", 0)
                     .with("headSlip", i * 10);
            for (int step = 0; step < 8; step++) {
                HammerPhysics.substep(s, List.of(FLOOR), 0, 0, p);
            }
            speed[i] = s.vu;
        }
        assertTrue(speed[1] < speed[0] - .5, "skimmed at " + speed[1] + " with slip, " + speed[0] + " without");
    }

    @Test
    void aBrokenMouseReportIsIgnored() {
        var s = pose(0, 0, 1.5);
        HammerPhysics.substep(s, List.of(FLOOR), Double.NaN, Double.POSITIVE_INFINITY, P);
        assertTrue(Double.isFinite(s.targetU + s.targetV + s.u + s.v + s.angle + s.length + s.mouseSpeed));
    }

    @Test
    void unrepresentableMouseRatesAreDiscardedBeforeTheyReachTheMotors() {
        var terrain = List.of(FLOOR, new Box(1.5, 0, 2.5, 3, P.stoneFriction(), P.gripSpeed(), 2));
        var params = P.with("mouseSensitivity", PhysicsParams.max("mouseSensitivity"));
        var start = new PotPhysicsState(0, 0, 0, 0);
        start.setHeadOffset(1.5 - HEAD, 0);
        start.aim(start.headRelU(), 0);
        HammerPhysics.substep(start, terrain, 2, -1, params);
        double large = 1e154 * STEP_DT / params.mouseSensitivity();
        for (double[] input : new double[][]{{Double.MAX_VALUE, 0}, {1e155, -1e155}, {1e155, 1}, {-4, 1e155}, {large, -large}, {0, -Double.MAX_VALUE}, {Double.NaN, 20}, {30, Double.POSITIVE_INFINITY}}) {
            var expected = start.copy();
            var actual = start.copy();
            for (int step = 0; step < 4; step++) {
                var impact = HammerPhysics.substep(expected, terrain, step, -step, params);
                var hit = HammerPhysics.substep(actual,
                                                terrain,
                                                step == 0 ? input[0] : step,
                                                step == 0 ? input[1] : -step,
                                                params);
                assertEquals(impact, hit);
                assertEquals(expected.mouseU, actual.mouseU);
                assertEquals(expected.mouseV, actual.mouseV);
                assertEquals(expected.mouseSpeed, actual.mouseSpeed);
                assertEquals(expected.targetU, actual.targetU);
                assertEquals(expected.targetV, actual.targetV);
                assertEquals(expected.u, actual.u);
                assertEquals(expected.v, actual.v);
            }
        }
    }

    @Test
    void aRestingPotStaysPut() {
        var s = pose(0, 0, 1.5);
        for (int i = 0; i < 3200; i++) {
            HammerPhysics.substep(s, List.of(FLOOR), 0, 0, P);
        }
        assertEquals(0, s.u, 1e-9);
        assertEquals(0, s.v, 1e-9);
        assertEquals(0, s.angle, 1e-6);
        assertEquals(1.5, s.length, 1e-6);
    }

    // {how far the cursor rose against the shoulder, how far the pot fell}. With no drift back to the head,
    // only the body's fall and the mouse move the cursor.
    private static double[] cursorRiseWhileFalling(PhysicsParams p, double countsU) {
        var s = pose(5, 0, 1.5);
        s.aim(.5, 0);
        double v = s.v, cursor = s.targetV;
        for (int i = 0; i < 64; i++) {
            HammerPhysics.substep(s, List.of(), countsU, 0, p.with("cursorReturn", 0));
        }
        return new double[]{s.targetV - cursor, v - s.v};
    }

    @Test
    void aPinnedCursorStaysInTheWorldAndAFreeOneFollowsTheBody() {
        var pinned = cursorRiseWhileFalling(P, 0);
        assertTrue(pinned[1] > .3, "fell only " + pinned[1]);
        assertEquals(pinned[1], pinned[0], 1e-9);
        assertEquals(0, cursorRiseWhileFalling(P.with("cursorPin", 0), 0)[0], 1e-12);
        var halfway = cursorRiseWhileFalling(P.with("cursorPin", .5), 0);
        assertEquals(halfway[1] / 2, halfway[0], 1e-9);
    }

    @Test
    void theMovingMouseSwitchesToItsOwnPin() {
        var moving = P.with("cursorPin", 1)
                      .with("cursorPinMoving", 0);
        // 4800 counts a second after sensitivity, a slow but deliberate stroke.
        var stroked = cursorRiseWhileFalling(moving, 15 / P.mouseSensitivity());
        assertTrue(Math.abs(stroked[0]) < .01 * stroked[1], "rose " + stroked[0] + " while falling " + stroked[1]);
        var resting = cursorRiseWhileFalling(moving, 0);
        assertEquals(resting[1], resting[0], 1e-9);
    }

    @Test
    void aBlocksGripSpeedDecidesWhetherASkimmingHeadBites() {
        double[] grips = {P.gripSpeed(), 10 * P.gripSpeed()}, speed = new double[2];
        for (int i = 0; i < 2; i++) {
            var s = pose(0, HEAD_ON_FLOOR_ANGLE, 1.6);
            s.aim(s.headRelU(), s.headRelV() - .5);
            s.vu = 3 * P.gripSpeed();
            var floor = new Box(-50, -1, 50, 0, P.stoneFriction(), grips[i], 0);
            for (int step = 0; step < 8; step++) {
                HammerPhysics.substep(s, List.of(floor), 0, 0, P.with("headSlip", 0));
            }
            speed[i] = s.vu;
        }
        assertTrue(speed[1] < speed[0] - .5, "bit at " + speed[1] + ", skimmed at " + speed[0]);
    }

    // How far the pot coasts in a second from 5 blocks a second, the hammer held straight up off the floor.
    private static double coast(Box floor, PhysicsParams p) {
        var s = pose(0, Math.PI / 2, 1.2);
        s.vu = 5;
        for (int i = 0; i < 320; i++) {
            s.aim(0, 1.2);
            HammerPhysics.substep(s, List.of(floor), 0, 0, p);
        }
        return s.u;
    }

    @Test
    void theDefaultIcesSlideInTheOrderABoatGlides() {
        for (var p : List.of(P, PhysicsParams.DEFAULT)) {
            var stone = new Box(-50, -1, 50, 0, p.stoneFriction(), p.gripSpeed(), 0);
            double previous = coast(stone, p);
            for (String id : new String[]{"minecraft:ice", "minecraft:packed_ice", "minecraft:blue_ice"}) {
                var surface = Surface.DEFAULTS.get(id);
                double slid = coast(new Box(-50, -1, 50, 0, surface.friction(), surface.gripSpeed(), 0), p);
                assertTrue(slid > previous + .05, id + " slid " + slid + " after " + previous);
                previous = slid;
            }
        }
    }

    @Test
    void thePotGripScalesOnlyThePotsFloorFriction() {
        double base = coast(FLOOR, P), slippery = coast(FLOOR, P.with("potGrip", .5));
        assertTrue(slippery > base + .05, "slid " + slippery + " after " + base);
        assertEquals(.8, PhysicsParams.DEFAULT.stoneFriction() * PhysicsParams.DEFAULT.potGrip(), 1e-12);

        // A head skidding on a ledge the pot is not standing on.
        double[] speed = new double[2];
        for (int i = 0; i < 2; i++) {
            var s = pose(0, HEAD_ON_FLOOR_ANGLE, 1.6);
            s.aim(s.headRelU(), s.headRelV() - .5);
            s.vu = 3 * P.gripSpeed();
            var ledge = box(s.headU() - .3, -1, 50, 0, P.stoneFriction());
            for (int step = 0; step < 8; step++) {
                HammerPhysics.substep(s, List.of(ledge), 0, 0, P.with("potGrip", i == 0 ? 1 : 0));
            }
            speed[i] = s.vu;
        }
        assertEquals(speed[0], speed[1], 1e-12);
    }

    @Test
    void thePotReportsHowHardItLands() {
        for (double height : new double[]{.5, 2}) {
            var s = pose(height, Math.PI / 2, 1.2);
            float landing = 0;
            for (int i = 0; i < 320; i++) {
                s.aim(0, 1.2);
                landing = Math.max(landing,
                                   HammerPhysics.substep(s, List.of(FLOOR), 0, 0, P)
                                                .potSpeed());
            }
            double fall = Math.sqrt(2 * P.gravity() * height);
            assertEquals(fall, landing, .1 * fall, "from " + height);
            for (int i = 0; i < 32; i++) {
                s.aim(0, 1.2);
                assertTrue(HammerPhysics.substep(s, List.of(FLOOR), 0, 0, P)
                                        .potSpeed() < .5,
                           "resting");
            }
        }
    }

    @Test
    void theHeadReportsTheBlockItStrikes() {
        var s = pose(0, 0, 1.5);
        var wall = new Box(1.8, -5, 3, 5, P.stoneFriction(), P.gripSpeed(), 7);
        boolean struck = false;
        for (int i = 0; i < 160; i++) {
            s.aim(2.5, 0);
            var impact = HammerPhysics.substep(s, List.of(FLOOR, wall), 0, 0, P);
            if (impact.speed() > 1) {
                struck = true;
                assertEquals(7, impact.strikeBlock());
            }
        }
        assertTrue(struck);
    }

    @Test
    void aStrikeAndAScrapeEachReportTheirOwnBlock() {
        var s = pose(0, HEAD_ON_FLOOR_ANGLE, 1.6);
        s.vu = 6;
        var floor = new Box(-50, -1, 50, 0, 0, P.gripSpeed(), 1);
        var wall = new Box(s.headU() + HEAD + .5, -1, 50, 5, P.stoneFriction(), P.gripSpeed(), 2);
        boolean scraped = false, struck = false;
        for (int i = 0; i < 64; i++) {
            s.aim(s.headRelU(), s.headRelV() - .2);
            var impact = HammerPhysics.substep(s, List.of(floor, wall), 0, 0, P);
            if (impact.speed() > 1) {
                struck = true;
                assertEquals(2, impact.strikeBlock(), "struck at step " + i);
            }
            if (impact.scrape() > 1 && !struck) {
                scraped = true;
                assertEquals(1, impact.scrapeBlock(), "scraped at step " + i);
            }
        }
        assertTrue(scraped && struck, "scraped " + scraped + ", struck " + struck);
    }

    @Test
    void aFrictionlessBlockLendsNoGripToTheFaceItShares() {
        float[] scrape = new float[2];
        double[] grips = {40, .5};
        for (int i = 0; i < 2; i++) {
            var s = pose(0, HEAD_ON_FLOOR_ANGLE, 1.6);
            double seam = s.headU();
            s.aim(s.headRelU(), s.headRelV());
            var terrain = List.of(new Box(-50, -1, seam, 0, 1, .5, 1), new Box(seam, -1, 50, 0, 0, grips[i], 2));
            s.vu = 12;
            s.vv = -5;
            scrape[i] = HammerPhysics.substep(s, terrain, 0, 0, P)
                                     .scrape();
        }
        assertTrue(scrape[1] > 1, "scraped at " + scrape[1]);
        assertEquals(scrape[1], scrape[0]);
    }

    // {cursor u, cursor v, pot u, pot v} after 128 substeps of a sideways stroke in the air, the counts of
    // each frame spread evenly over the substeps it runs, as the client does.
    private static double[] strokeInTheAir(int fps, double counts, PhysicsParams p) {
        var s = pose(10, -.44, 1.4);
        double frameDt = 1.0 / fps, banked = 0;
        int done = 0;
        for (int frame = 0; done < 128; frame++) {
            double share = frame < .1 * fps ? counts * frameDt / .1 : 0;
            banked += frameDt;
            int n = (int) (banked / STEP_DT);
            for (int i = 0; i < n && done < 128; i++, done++) {
                banked -= STEP_DT;
                HammerPhysics.substep(s, List.of(), -share / n, 0, p);
            }
        }
        return new double[]{s.targetU, s.targetV, s.u, s.v};
    }

    private static double frameRateSpread(double counts, PhysicsParams p) {
        double[] at60 = strokeInTheAir(60, counts, p);
        double worst = 0;
        for (int fps : new int[]{30, 120, 144, 240}) {
            double[] other = strokeInTheAir(fps, counts, p);
            for (int k = 0; k < at60.length; k++) {
                worst = Math.max(worst, Math.abs(other[k] - at60[k]));
            }
        }
        return worst;
    }

    // Away from terrain, where a row's grip can tip either way, the pins add no frame rate dependence of their
    // own beyond the little the cursor's speed-dependent gain already has.
    @Test
    void theCursorPinsDoNotDependOnTheFrameRate() {
        var recorded = P.with("mouseSensitivity", 1.926);
        for (double counts : new double[]{200, 400, 600, 672, 800}) {
            double standard = frameRateSpread(counts, recorded);
            for (double[] pin : new double[][]{{1, .5}, {1, 0}, {.5, .5}, {0, 1}, {0, 0}}) {
                double spread = frameRateSpread(counts,
                                                recorded.with("cursorPin", pin[0])
                                                        .with("cursorPinMoving", pin[1]));
                assertTrue(spread <= standard + .05,
                           counts + " counts, pins " + pin[0] + "/" + pin[1] + ": spread " + spread + " against "
                                   + standard);
            }
        }
    }

    // Terrain has no sloped faces yet, so the slope enters the lean only here: the pot's weight on a face
    // that rises 23 degrees toward +u settles it leaning downhill, by less than the slope.
    @Test
    void aSlopeUnderThePotLeansItDownhill() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.load = (P.bodyMass() + 1) * P.gravity();
        for (int i = 0; i < Math.round(3 / STEP_DT); i++) {
            HammerPhysics.lean(s, Math.toRadians(23), List.of(), P, STEP_DT);
        }
        double settled = Math.toDegrees(s.tilt);
        assertTrue(settled < -16 && settled > -18, "settled at " + settled + " degrees");
        assertEquals(0, s.tiltSpeed, 1e-9);
    }

    // Seen from the side the plane turned to, a lean along the old plane is foreshortened like the velocity.
    @Test
    void turningThePlaneKeepsOnlyTheLeanAlongIt() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.tilt = .3;
        s.setPlaneYaw(60);
        assertEquals(.15, s.tilt, 1e-12);
        s.setPlaneYaw(240);
        assertEquals(-.15, s.tilt, 1e-12);
        s.setPlaneYaw(330);
        assertEquals(0, s.tilt, 1e-12);
    }

    @Test
    void swingFadesNearTheShoulderAndPassesUnderItWhenTheTwoArcsAreTied() {
        var p = P.with("swingSpeed", 180)
                 .with("swingForce", 3000)
                 .with("extendForce", 0);
        for (double side : new double[]{-1, 1}) {
            var state = new PotPhysicsState(0, 0, 0, 0);
            state.setHeadOffset(side, 0);
            for (double[] sample : new double[][]{{.1, 0}, {.175, .15625}, {.25, .5}, {.325, .84375}, {.4, 1}}) {
                state.aim(0, sample[0]);
                assertEquals(Math.PI * sample[1], verticalSwing(state, p), 1e-9);
            }
            state.aim(-side, .001);
            assertEquals(-Math.PI, verticalSwing(state, p), 1e-9);
            state.aim(-side, .2);
            assertEquals(Math.PI, verticalSwing(state, p), 1e-9);
        }
    }

    private static double verticalSwing(PotPhysicsState state, PhysicsParams p) {
        var solver = HammerPhysics.solveSubstep(state, List.of(), 0, 0, p);
        return solver.vy[Solver.HAMMER] - solver.vy[Solver.BODY];
    }

    @Test
    void touchingTheNewPlaneOnAnyFaceDoesNotRelocateOrStopTheHead() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.tilt = .2;
        s.setHeadOffset(-1.3, .4);
        s.omega = 2;
        s.extensionSpeed = -3;
        double x = s.headU(), y = s.headV();
        var touching = List.of(box(x + HEAD, y - 1, x + 1, y + 1, 1),
                               box(x - 1, y - 1, x - HEAD, y + 1, 1),
                               box(x - 1, y + HEAD, x + 1, y + 1, 1),
                               box(x - 1, y - 1, x + 1, y - HEAD, 1));
        for (var face : touching) {
            var turned = s.copy();
            HammerPhysics.fitToPlane(turned, ignored -> List.of(face));
            assertEquals(x, turned.headU());
            assertEquals(y, turned.headV());
            assertEquals(2, turned.omega);
            assertEquals(-3, turned.extensionSpeed);
        }
    }

    @Test
    void onlyTheNecessarySidewaysHeadShiftCanBlockALean() {
        for (double side : new double[]{-1, 1}) {
            for (double length : new double[]{MIN, 1.5, MAX}) {
                var start = new PotPhysicsState(0, 0, 0, 0);
                start.angle = .4;
                start.length = length;
                start.omega = 2.5;
                start.extensionSpeed = -.7;
                start.vu = 2;
                start.vv = -3;
                start.tiltSpeed = side * (length == MAX ? -12 : 12);
                if (side < 0) {
                    start.angle = Math.PI - start.angle;
                }
                double direction = Math.signum(start.tiltSpeed);
                double face = start.headU() + direction * HEAD;
                double left = direction > 0 ? face : face - .01;
                var wall = box(left, 0, left + .01, 4, 1);
                var above = box(left, start.headV() + HEAD, left + .01, 4, 1);
                double back = start.headU() - direction * HEAD;
                double behind = direction > 0 ? back - .01 : back;
                var trailing = box(behind, 0, behind + .01, 4, 1);
                boolean needsShift = length == MIN || length == MAX;
                var clear = start.copy();
                HammerPhysics.lean(clear, 0, List.of(above, trailing), P, STEP_DT);
                assertTrue(clear.tilt * direction > .01);
                assertEquals(start.headU() + (needsShift ? clear.shoulderU() : 0), clear.headU(), 1e-9);
                assertEquals(start.headV(), clear.headV(), 1e-9);
                assertEquals(headVu(start), headVu(clear), 1e-9);
                assertEquals(headVv(start), headVv(clear), 1e-9);

                var pressed = start.copy();
                HammerPhysics.lean(pressed, 0, List.of(wall), P, STEP_DT);
                assertEquals(needsShift ? 0 : clear.tilt, pressed.tilt, 1e-9);
                assertEquals(needsShift ? 0 : clear.tiltSpeed, pressed.tiltSpeed, 1e-9);
                assertEquals(start.headU(), pressed.headU(), 1e-9);
                assertEquals(start.headV(), pressed.headV(), 1e-9);
            }
        }
    }

    @Test
    void pinningAccountsForBothPotTravelAndShoulderMotionBeforeCursorReturn() {
        var p = P.with("cursorPin", .25)
                 .with("cursorPinMoving", .75)
                 .with("cursorReturn", 0);
        for (double speed : new double[]{0, 400, 3000}) {
            var s = new PotPhysicsState(0, 0, 0, 0);
            s.setHeadOffset(1.5, 0);
            s.vu = 4;
            s.vv = -3;
            s.tiltSpeed = 6;
            s.mouseSpeed = speed;
            s.aim(1.5, 0);
            HammerPhysics.substep(s, List.of(), 0, 0, p);
            double pin = .25 + .5 * Math.min(1, s.mouseSpeed / 1000);
            assertTrue(s.shoulderU() > .01 && s.u > .005);
            assertEquals(1.5 - pin * (s.u + s.shoulderU()), s.targetU, 1e-9);
            assertEquals(-pin * s.v, s.targetV, 1e-9);
        }
    }

    // The shoulder moves as the pot leans, and the shaft's travel must hold however far the head has to follow.
    @Test
    void leaningKeepsTheShaftWithinItsTravel() {
        var ledge = List.of(box(-10, -1, 0, 0, P.stoneFriction()));
        for (double[] head : new double[][]{{MAX, 0}, {-MAX, 0}, {MIN, 0}, {-MIN, 0}, {0, MAX}, {0, -MIN}}) {
            var s = new PotPhysicsState(0, 0, 0, 0);
            s.u = WIDTH / 4;
            s.setHeadOffset(head[0], head[1]);
            for (int i = 0; i < Math.round(1 / STEP_DT); i++) {
                s.aim(s.headRelU(), s.headRelV());
                HammerPhysics.substep(s, ledge, 0, 0, P);
                assertTrue(s.length >= MIN - 1e-9 && s.length <= MAX + 1e-9, "length " + s.length + " at step " + i);
            }
            assertTrue(Math.toDegrees(s.tilt) > 13, "leaned only " + Math.toDegrees(s.tilt) + " degrees");
        }
    }

    // The head keeps its place while the shaft has travel left, so a wall it only touches is not in the way.
    @Test
    void aWallTheHeadOnlyTouchesDoesNotHoldThePotUpright() {
        var ledge = box(-10, -1, 0, 0, .8);
        double[] leans = new double[2];
        for (int walled = 0; walled < 2; walled++) {
            var s = new PotPhysicsState(0, 0, 0, 0);
            s.u = .19;
            s.setHeadOffset(1.67, 0);
            s.aim(s.headRelU(), s.headRelV());
            var terrain = walled == 0 ? List.of(ledge) : List.of(ledge, box(2, 1, 3, 2, .8));
            assertEquals(2, s.headU() + HEAD, 1e-12);
            for (int i = 0; i < 960; i++) {
                HammerPhysics.substep(s, terrain, 0, 0, P);
            }
            leans[walled] = Math.toDegrees(s.tilt);
        }
        assertTrue(leans[0] > 13, "leaned only " + leans[0] + " degrees");
        assertEquals(leans[0], leans[1], 1e-9);
    }

    @Test
    void aLeanAtEitherReachLimitStopsOnlyWhenTheHeadMeetsAPlate() {
        for (int side : new int[]{-1, 1}) {
            for (double length : new double[]{MIN, MAX}) {
                var start = new PotPhysicsState(0, 64, 0, 0);
                start.u = side * 16;
                start.tiltSpeed = side * 2;
                start.setHeadOffset(side * (length == MIN ? MIN : -MAX), 0);
                var free = start.copy();
                HammerPhysics.lean(free, 0, List.of(), P, STEP_DT);
                double shift = free.headU() - start.headU();
                assertTrue(side * shift > 0);
                assertEquals(free.shoulderU(), shift, 1e-12);

                double edge = start.headU() + side * HEAD, y = start.headV();
                double plate = edge + shift / 2;
                var blocked = start.copy();
                HammerPhysics.lean(blocked, 0, List.of(box(plate, y, plate, y + .0625, .8)), P, STEP_DT);
                assertEquals(0, blocked.tilt);
                assertEquals(0, blocked.tiltSpeed);
                assertEquals(start.headU(), blocked.headU());

                double ahead = edge + 2 * shift;
                var clear = List.of(box(plate, y + HEAD, plate, y + 1, .8),
                                    box(plate, y - 1, plate, y - HEAD, .8),
                                    box(ahead, y - 1, ahead, y + 1, .8));
                HammerPhysics.lean(start, 0, clear, P, STEP_DT);
                assertEquals(free.tilt, start.tilt, 1e-12);
                assertEquals(free.tiltSpeed, start.tiltSpeed, 1e-12);
                assertEquals(free.headU(), start.headU(), 1e-12);
                assertEquals(length, start.length, 1e-12);
            }
        }
    }

    @Test
    void aPotHeldAtItsLimitComesBackOnceThePushEnds() {
        var loose = P.with("tiltRock", .1)
                     .with("tiltRighting", 1);
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.u = .33;
        s.setHeadOffset(-.9, .9);
        s.aim(s.headRelU(), s.headRelV());
        for (int i = 0; i < 640; i++) {
            HammerPhysics.substep(s, List.of(box(-10, -1, 0, 0, .8)), 0, 0, loose);
        }
        assertEquals(MAX_TILT, s.tilt);
        assertEquals(0, s.tiltSpeed);
        for (int i = 0; i < 320; i++) {
            HammerPhysics.substep(s, List.of(), 0, 0, loose);
        }
        // A critically damped spring let go at rest: (1 + t) e^-t of the way out after t = 1. The base's
        // load is a substep old, so the push lasts one substep into the air.
        assertEquals(MAX_TILT * 2 / Math.E, s.tilt, .005);
    }
}
