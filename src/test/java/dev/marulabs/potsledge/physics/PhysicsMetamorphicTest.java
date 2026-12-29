package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.*;

class PhysicsMetamorphicTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;
    private static final PhysicsParams FREE_SLIDE = P.with("extendForce", 0)
                                                     .with("swingForce", 0)
                                                     .with("airDrag", 0)
                                                     .with("headSlip", 0);

    private static Box face(boolean wall, double low, double high, double plane, int side) {
        return face(wall, low, high, plane, side, 11);
    }

    private static Box face(boolean wall, double low, double high, double plane, int side, int block) {
        double bottom = side > 0 ? plane : plane - 1;
        return wall ? new Box(bottom, low, bottom + 1, high, P.stoneFriction(), P.gripSpeed(), block)
                : new Box(low, bottom, high, bottom + 1, P.stoneFriction(), P.gripSpeed(), block);
    }

    @Test
    void fastSlidesOverFlushSeamsKeepTheSameContactInEitherOrder() {
        for (boolean wall : new boolean[]{false, true}) {
            for (int side : new int[]{1, -1}) {
                for (int direction : new int[]{1, -1}) {
                    for (double gap : new double[]{0, .005, .012}) {
                        checkFastSlide(wall, side, direction, gap);
                    }
                }
            }
        }
    }

    private static void checkFastSlide(boolean wall, int side, int direction, double gap) {
        var start = new PotPhysicsState(0, 0, 0, 0);
        start.setHeadOffset(1.85, 0);
        start.aim(1.85, 0);
        start.vu = wall ? side * 5 : direction * 100;
        start.vv = wall ? direction * 100 : side * 5;
        double centre = wall ? start.headV() : start.headU();
        double plane = (wall ? start.headU() : start.headV()) + side * (HEAD + gap);
        double low = centre - 1, high = centre + 1;
        var reference = start.copy();
        var hit = HammerPhysics.substep(reference, List.of(face(wall, low, high, plane, side)), 0, 0, P);
        assertTrue(hit.speed() >= 4 && hit.scrape() > 90, hit.toString());

        // The trailing edge clears two joints in one substep. Neither new tile touches the head at the start.
        double cut = centre + direction * (HEAD + .01);
        double joint = cut + direction * .01;
        var initial = direction > 0 ? face(wall, low, cut, plane, side) : face(wall, cut, high, plane, side);
        var bridge = face(wall, Math.min(cut, joint), Math.max(cut, joint), plane, side);
        var last = direction > 0 ? face(wall, joint, high, plane, side) : face(wall, low, joint, plane, side);
        var tiles = List.of(initial, bridge, last);
        for (var order : List.of(tiles, tiles.reversed())) {
            var tiled = start.copy();
            assertEquals(hit, HammerPhysics.substep(tiled, order, 0, 0, P), order.toString());
            assertStatesClose(reference, tiled, 1e-9, order.toString());
        }
        var other = direction > 0 ? face(wall, joint, high, plane, side, 12) : face(wall, low, joint, plane, side, 12);
        var mixed = List.of(initial, bridge, other);
        for (var order : List.of(mixed, mixed.reversed())) {
            var tiled = start.copy();
            var blow = HammerPhysics.substep(tiled, order, 0, 0, P);
            assertEquals(new HammerPhysics.Impact(hit.speed(), hit.scrape(), 12, 12, hit.potSpeed()),
                         blow,
                         order.toString());
            assertStatesClose(reference, tiled, 1e-9, order.toString());
        }
        var inset = face(wall, Math.min(cut, joint), Math.max(cut, joint), plane + side * .05, side);
        for (var split : List.of(List.of(initial, last), List.of(initial, inset, last))) {
            var released = HammerPhysics.substep(start.copy(), split, 0, 0, P);
            assertEquals(0, released.scrape(), split.toString());
        }
    }

    private static PotPhysicsState floorBlow(double offset, double speed) {
        var start = new PotPhysicsState(0, 1 + HEAD - SHOULDER, 0, 0);
        start.u = offset;
        start.setHeadOffset(2, 0);
        start.aim(2, 0);
        start.vu = speed;
        start.vv = -5;
        return start;
    }

    private static void assertSlideMaterial(PotPhysicsState start, List<Box> tiles, int expected) {
        var impact = new HammerPhysics.Impact(5, (float) Math.abs(start.vu), expected, expected, 0);
        for (var order : List.of(tiles, tiles.reversed())) {
            assertEquals(impact,
                         HammerPhysics.substep(start.copy(), order, 0, 0, FREE_SLIDE),
                         () -> "head=" + start.headU() + " speed=" + start.vu + " " + order);
        }
    }

    @Test
    void strikeAndScrapeFollowTheSameMaterialAcrossSubdividedOverlaps() {
        // The head starts at zero and travels five sixteenths. The lower ID wins an initial tie,
        // but a later overlap alone cannot take the contact from a material still under the head.
        for (int end = 1; end <= 6; end++) {
            for (int begin = -2; begin <= end; begin++) {
                var whole = List.of(face(false, -1, end / 16.0, 1, -1, 14), face(false, begin / 16.0, 1, 1, -1, 12));
                var pieces = new ArrayList<Box>();
                for (int i = -16; i < 16; i++) {
                    if (i < end) {
                        pieces.add(face(false, i / 16.0, (i + 1) / 16.0, 1, -1, 14));
                    }
                    if (i >= begin) {
                        pieces.add(face(false, i / 16.0, (i + 1) / 16.0, 1, -1, 12));
                    }
                }
                int expected = begin <= 0 || end / 16.0 < 100 * HammerPhysics.STEP_DT - HEAD ? 12 : 14;
                for (var tiles : List.of(whole, pieces)) {
                    assertSlideMaterial(floorBlow(-2, 100), tiles, expected);
                    assertSlideMaterial(floorBlow(-2, -100), mirrorBoxes(tiles), expected);
                }
            }
        }
    }

    @Test
    void equalGripReportsTheSameStrikeAndScrapeInEitherOrder() {
        var left = new Box(1, 0, 2, 1, 0, 5, 14);
        var right = new Box(2, 0, 3, 1, 0, 5, 12);
        var grippy = new Box(1, 0, 2, 1, 1, 5, 14);
        var mixed = List.of(grippy, right);
        for (double offset : new double[]{-.08, 0, .08}) {
            var start = floorBlow(offset, 3);
            assertSlideMaterial(start, List.of(left, right), offset < 0 ? 14 : 12);
            for (var order : List.of(mixed, mixed.reversed())) {
                var hit = HammerPhysics.substep(start.copy(), order, 0, 0, FREE_SLIDE);
                assertEquals(14, hit.strikeBlock(), "offset=" + offset + " " + order);
            }
        }
    }

    @Test
    void aDiagonalSliceWithTwoMaterialsUnderTheHeadIsIndependentOfTileSplits() {
        var plane = new PlaneBasis(45);
        var first = plane.sliceAabb(1, 2, 1, 2, 0, 1, WIDTH / 2, 0, 5, 14);
        var second = plane.sliceAabb(2, 3, 1, 2, 0, 1, WIDTH / 2, 0, 5, 12);
        assertNotNull(first);
        assertNotNull(second);
        var start = floorBlow(.75, 3);
        start.plane = plane;
        double x = start.headU();
        assertTrue(first.left() < x && x < first.right());
        assertTrue(second.left() < x && x < second.right());
        var leading = new Box(first.left(), 0, x, 1, 0, 5, first.block());
        var trailing = new Box(x, 0, first.right(), 1, 0, 5, first.block());
        assertSlideMaterial(start, List.of(leading, trailing, second), 12);
        assertSlideMaterial(start, List.of(first, second), 12);

        // A fast blow can first touch a third material and need a new contact at the same overlap.
        var entry = new Box(2, 0, 2.58, 1, 0, 5, 16);
        var next = new Box(entry.right(), 0, first.right(), 1, 0, 5, first.block());
        var sliding = floorBlow(.4375, 100);
        sliding.plane = plane;
        assertTrue(sliding.headU() + HEAD < entry.right());
        assertSlideMaterial(sliding, List.of(entry, next, second), 12);
    }

    @Test
    void aDiagonalSweepChoosesTheSameWallTileInEitherOrder() {
        var start = new PotPhysicsState(0, 1.5 - SHOULDER, 0, 0);
        start.setHeadOffset(1.85, 0);
        start.aim(1.85, 0);
        start.vu = 20;
        start.vv = -110;
        var ref = start.copy();
        var hit = HammerPhysics.substep(ref, List.of(face(true, 0, 1.25, 2, 1)), 0, 0, FREE_SLIDE);
        assertEquals(20, hit.speed());
        assertTrue(ref.headV() < 1.25);
        for (double offset : new double[]{-.04, 0, .04}) {
            double seam = ref.headV() + offset;
            var tiles = List.of(face(true, 0, seam, 2, 1, 14), face(true, seam, 1.25, 2, 1, 12));
            for (var order : List.of(tiles, tiles.reversed())) {
                var state = start.copy();
                var blow = HammerPhysics.substep(state, order, 0, 0, FREE_SLIDE);
                assertEquals(offset > 0 ? 14 : 12, blow.strikeBlock(), "offset=" + offset + " " + order);
                assertStatesClose(ref, state, 1e-9, order.toString());
            }
        }
    }

    @Test
    void splittingTheStruckMaterialCannotChangeTheSoundHalfwayAcrossIt() {
        for (int dir : new int[]{-1, 1}) {
            var start = floorBlow(0, dir * 100);
            var block = face(false, 1.75, 2.25, 1, -1, 14);
            var next = face(false, dir > 0 ? 2.25 : 1, dir > 0 ? 3 : 1.75, 1, -1, 12);
            assertSlideMaterial(start, List.of(block, next), 14);
            for (double seam : new double[]{1.9375, 2, 2.0625}) {
                assertSlideMaterial(start,
                                    List.of(face(false, 1.75, seam, 1, -1, 14),
                                            face(false, seam, 2.25, 1, -1, 14),
                                            next),
                                    14);
            }
        }
    }

    @Test
    void aMatchingMaterialAcrossADifferentTileDoesNotExtendTheOriginalFace() {
        // The head moves 0.3125 blocks, leaving a 0.0325 gap between its initial and final footprints.
        for (double y : new double[]{1, 8}) {
            var start = floorBlow(0, 100);
            start.v += y - 1;
            var first = face(false, 1.75, 2.125, y, -1, 14);
            assertSlideMaterial(start,
                                List.of(first,
                                        face(false, 2.125, 2.15625, y, -1, 14),
                                        face(false, 2.15625, 2.25, y, -1, 14),
                                        face(false, 2.25, 3, y, -1, 12)),
                                14);
            assertSlideMaterial(start,
                                List.of(first, face(false, 2.125, 2.4, y, -1, 12), face(false, 2.4, 3, y, -1, 14)),
                                12);
        }
    }

    @Test
    void aFastSlideKeepsGripThroughTheLastCoveredGap() {
        var start = floorBlow(-2, 100);
        assertEquals(0, start.headU());
        double limit = HEAD + 1e-7;
        var first = face(false, -1, HEAD, 1, -1, 14);
        var touching = face(false, limit, 1, 1, -1, 12);
        assertSlideMaterial(start, List.of(first, touching), 12);
        var split = List.of(first, face(false, Math.nextUp(limit), 1, 1, -1, 12));
        for (var tiles : List.of(split, split.reversed())) {
            var hit = HammerPhysics.substep(start.copy(), tiles, 0, 0, FREE_SLIDE);
            assertEquals(0, hit.scrape(), tiles.toString());
            assertTrue(hit.speed() >= 5, hit.toString());
            assertEquals(12, hit.strikeBlock());
        }
    }

    @Test
    void aBlowEndingOnANewSeamChoosesTheSameFlushTileInEitherOrder() {
        var start = new PotPhysicsState(0, 0, 0, 0);
        start.setHeadOffset(1.85, 0);
        start.aim(1.85, 0);
        start.vu = 110;
        start.vv = -5;
        double floor = start.headV() - HEAD;
        var ref = start.copy();
        var hit = HammerPhysics.substep(ref, List.of(face(false, 1, 3, floor, -1)), 0, 0, P);
        double cut = ref.headU();
        assertTrue(cut > 2 + HEAD);
        var tiles = List.of(face(false, 1, 2, floor, -1, 11),
                            face(false, 2, cut, floor, -1, 14),
                            face(false, cut, 3, floor, -1, 12),
                            face(false, 2, 3, floor - .01, -1, 1));
        for (var order : List.of(tiles, tiles.reversed())) {
            var tiled = start.copy();
            var blow = HammerPhysics.substep(tiled, order, 0, 0, P);
            assertEquals(new HammerPhysics.Impact(hit.speed(), hit.scrape(), 12, 12, hit.potSpeed()), blow);
            assertStatesClose(ref, tiled, 1e-9, order.toString());
        }
    }

    @Test
    void aSlidingHeadMayKeepOrAcquireContactExactlyAtTheEdge() {
        assertSlideBlock(-HEAD, .5, 0, 0, 11);
        assertSlideBlock(Math.nextDown(-HEAD), .5, 0, 0, 12);
        assertSlideBlock(-.17, -HEAD, 0, 0, 12);
        assertSlideBlock(-.17, Math.nextUp(-HEAD), 0, 0, 12);
        assertSlideBlock(-.17, .5, 0, -1e-7, 12);
        assertSlideBlock(-.17, .5, -1e-7, 0, 12);
    }

    private static void assertSlideBlock(double seam, double end, double firstY, double lastY, int expected) {
        // A frictionless 100 blocks/s carries the head exactly 0.3125 blocks to the origin.
        var state = new PotPhysicsState(0, HEAD - SHOULDER, 0, 0);
        state.u = -2.3125;
        state.setHeadOffset(2, 0);
        state.aim(2, 0);
        state.vu = 100;
        state.vv = -5;
        var first = new Box(-1, -1, seam, firstY, 0, 5, 11);
        var last = new Box(seam, -1, end, lastY, 0, 5, 12);
        // If block 9 also covers the centre it wins the tie, then needs a replacement at the end.
        assertSlideMaterial(state, List.of(first, last, new Box(-1, -1, -.2, 0, 0, 5, 9)), 12);
        var tiles = List.of(first, last, new Box(-1, -1, -.375, 0, 0, 5, 9));
        var blow = HammerPhysics.substep(state, tiles, 0, 0, FREE_SLIDE);
        assertEquals(0, state.headU());
        assertEquals(HEAD, state.headV());
        assertEquals(new HammerPhysics.Impact(5, 100, expected, expected, 0), blow, tiles.toString());
    }

    @Test
    void onlyFacesWithinToleranceOfTheNearestOneCanLendGrip() {
        // Each neighbour is within 1e-7 blocks of the next, but the outer two are too far apart.
        for (boolean wall : new boolean[]{false, true}) {
            var first = strip(wall, -.75, -.05, 0, 0, 1);
            var middle = strip(wall, -.05, .05, 6e-8, .005, 2);
            var last = strip(wall, .05, .75, 1.2e-7, 2, 3);
            var start = new PotPhysicsState(0, 0, 0, 0);
            start.setHeadOffset(1.5 - HEAD, 0);
            start.aim(start.headRelU(), 0);
            start.vu = 1;
            start.vv = wall ? 1 : -1;
            var expected = start.copy();
            var reference = strip(wall, -.75, .75, 0, .005, 2);
            var hit = HammerPhysics.substep(expected, List.of(reference), 0, 0, P);
            var strips = new ArrayList<>(List.of(first, middle, last));
            for (int i = 0; i < 3; i++) {
                for (var order : List.of(strips, strips.reversed())) {
                    var actual = start.copy();
                    var solver = HammerPhysics.substepWithSolver(actual, order, 0, 0, P);
                    int slot = wall ? Solver.slot(Solver.HAMMER, Solver.RIGHT) : Solver.slot(Solver.BODY, Solver.FLOOR);
                    assertTrue(solver.normalImpulse[slot] > 0);
                    assertEquals(.005 * (wall ? P.headGrip() : P.potGrip()), solver.friction[slot], 1e-12);
                    assertEquals(hit, solver.impact);
                    assertStatesClose(expected, actual, 1e-10, order.toString());
                }
                Collections.rotate(strips, 1);
            }
        }
    }

    @Test
    void aFaceAtTheGripLimitCountsInEitherOrderButTheNextGapDoesNot() {
        var start = new PotPhysicsState(0, 0, 0, 0);
        start.vu = 1;
        start.vv = -1;
        double gap = 1e-12, limit = gap + 1e-7;
        var near = strip(false, -1, 0, gap, 0, 1);
        for (double distance : new double[]{Math.nextDown(limit), limit, Math.nextUp(limit)}) {
            var far = strip(false, 0, 1, distance, 2, 2);
            double grip = distance > limit ? 0 : 2;
            var expected = start.copy();
            var floor = strip(false, -1, 1, gap, grip, 1);
            HammerPhysics.substep(expected, List.of(floor), 0, 0, P);
            for (var order : List.of(List.of(near, far), List.of(far, near))) {
                var actual = start.copy();
                var solver = HammerPhysics.substepWithSolver(actual, order, 0, 0, P);
                int slot = Solver.slot(Solver.BODY, Solver.FLOOR);
                assertTrue(solver.normalImpulse[slot] > 0);
                assertEquals(grip * P.potGrip(), solver.friction[slot]);
                assertStatesClose(expected, actual, 1e-10, order.toString());
            }
        }
    }

    private static Box strip(boolean wall, double low, double high, double gap, double friction, int block) {
        return wall ? new Box(1.5 + gap, SHOULDER + low, 2.5, SHOULDER + high, friction, P.gripSpeed(), block)
                : new Box(low, -1, high, -gap, friction, P.gripSpeed(), block);
    }

    private static List<Box> unitTiles(Box box) {
        var tiles = new ArrayList<Box>();
        int x0 = (int) Math.floor(box.left());
        int x1 = (int) Math.ceil(box.right());
        int y0 = (int) Math.floor(box.bottom());
        int y1 = (int) Math.ceil(box.top());
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                double l = Math.max(box.left(), x);
                double r = Math.min(box.right(), x + 1);
                double b = Math.max(box.bottom(), y);
                double t = Math.min(box.top(), y + 1);
                if (r > l && t > b) {
                    tiles.add(new Box(l, b, r, t, box.friction(), box.gripSpeed(), box.block()));
                }
            }
        }
        return tiles;
    }

    private static List<Box> mirrorBoxes(List<Box> boxes) {
        var mirrored = new ArrayList<Box>(boxes.size());
        for (Box b : boxes) {
            mirrored.add(new Box(-b.right(),
                                 b.bottom(),
                                 -b.left(),
                                 b.top(),
                                 b.friction(),
                                 b.gripSpeed(),
                                 b.block(),
                                 b.springy()).withRises(-b.lowerRise(), -b.upperRise()));
        }
        return mirrored;
    }

    private static List<Box> shiftBoxes(List<Box> boxes, double du) {
        var shifted = new ArrayList<Box>(boxes.size());
        for (Box b : boxes) {
            shifted.add(new Box(b.left() + du,
                                b.bottom(),
                                b.right() + du,
                                b.top(),
                                b.friction(),
                                b.gripSpeed(),
                                b.block(),
                                b.springy()).withRises(b.lowerRise(), b.upperRise()));
        }
        return shifted;
    }

    private static PotPhysicsState mirrorState(PotPhysicsState s) {
        var m = new PotPhysicsState(-s.originX, s.v, s.originZ, 0);
        m.u = -s.u;
        m.vu = -s.vu;
        m.vv = s.vv;
        double mirroredAngle = Math.atan2(Math.sin(s.angle), -Math.cos(s.angle));
        m.angle = mirroredAngle == -Math.PI ? Math.PI : mirroredAngle;
        m.omega = -s.omega;
        m.length = s.length;
        m.extensionSpeed = s.extensionSpeed;
        m.targetU = -s.targetU;
        m.targetV = s.targetV;
        m.tilt = -s.tilt;
        m.tiltSpeed = -s.tiltSpeed;
        m.overhang = -s.overhang;
        m.slopeAngle = -s.slopeAngle;
        m.load = s.load;
        m.mouseSpeed = s.mouseSpeed;
        m.mouseU = -s.mouseU;
        m.mouseV = s.mouseV;
        return m;
    }

    private static void assertStatesClose(PotPhysicsState a, PotPhysicsState b, double tol, String ctx) {
        assertEquals(a.u, b.u, tol, ctx + " u");
        assertEquals(a.v, b.v, tol, ctx + " v");
        assertEquals(a.vu, b.vu, tol, ctx + " vu");
        assertEquals(a.vv, b.vv, tol, ctx + " vv");
        assertEquals(a.length, b.length, tol, ctx + " length");
        assertEquals(a.omega, b.omega, tol, ctx + " omega");
        assertEquals(a.extensionSpeed, b.extensionSpeed, tol, ctx + " extensionSpeed");
        assertEquals(a.tilt, b.tilt, tol, ctx + " tilt");
        assertEquals(a.tiltSpeed, b.tiltSpeed, tol, ctx + " tiltSpeed");
        assertEquals(a.overhang, b.overhang, tol, ctx + " overhang");
        assertEquals(a.slopeAngle, b.slopeAngle, tol, ctx + " grade");
        assertEquals(a.load * HammerPhysics.STEP_DT, b.load * HammerPhysics.STEP_DT, tol, ctx + " support impulse");
        assertEquals(a.targetU, b.targetU, tol, ctx + " targetU");
        assertEquals(a.targetV, b.targetV, tol, ctx + " targetV");
        assertEquals(a.mouseU, b.mouseU, tol, ctx + " mouseU");
        assertEquals(a.mouseV, b.mouseV, tol, ctx + " mouseV");
        assertEquals(a.mouseSpeed, b.mouseSpeed, tol, ctx + " mouseSpeed");
        double dAngle = Math.abs(Math.IEEEremainder(a.angle - b.angle, Math.PI * 2));
        assertTrue(dAngle <= tol, ctx + " angle diff=" + dAngle);
    }

    private static double[][] strokes(Random random, int count) {
        var out = new double[count][2];
        double mu = 0, mv = 0;
        for (int i = 0; i < count; i++) {
            if (i % 12 == 0) {
                mu = random.nextDouble(-20, 20);
                mv = random.nextDouble(-20, 20);
            }
            out[i][0] = mu;
            out[i][1] = mv;
        }
        return out;
    }

    private static PotPhysicsState initialGroundState(Random random) {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.u = random.nextDouble(-1.5, 1.5);
        s.setHeadOffset(random.nextDouble(-1.4, 1.4), random.nextDouble(HEAD - SHOULDER, 1.2));
        if (s.length < MIN) {
            s.length = MIN;
        } else if (s.length > MAX) {
            s.length = MAX;
        }
        s.aim(s.headRelU(), s.headRelV());
        return s;
    }

    private static List<Box> rampTiles(double grade, boolean ceiling, int count, double friction) {
        var tiles = new ArrayList<Box>();
        double width = 16.0 / count;
        for (int i = 0; i < count; i++) {
            double x = i * width - 8;
            double low = min(grade * x, grade * (x + width)), high = max(grade * x, grade * (x + width));
            tiles.add(new Box(x,
                              ceiling ? low : -20,
                              x + width,
                              ceiling ? 20 : high,
                              friction,
                              P.gripSpeed(),
                              27).withRises(ceiling ? grade * width : 0, ceiling ? 0 : grade * width));
        }
        return tiles;
    }

    @Test
    void leavingTheLastPieceAtAJoinReleasesTheLoadInEitherOrder() {
        var pose = new PotPhysicsState(0, 0, 0, 0);
        pose.u = -WIDTH / 2;
        pose.vu = pose.vv = .03 / HammerPhysics.STEP_DT;
        pose.setHeadOffset(-1, 1);
        pose.aim(-1, 1);
        var left = new Box(-1, -2, 0, 0, 0, 6.5, 1).withRises(0, 1);
        var tail = new Box(0, -2, .02, .02, 0, 6.5, 1).withRises(0, .02);
        var full = new Box(-1, -2, .02, .02, 0, 6.5, 1).withRises(0, 1.02);
        var expected = pose.copy();
        var hit = HammerPhysics.substep(expected, List.of(full), 0, 0, P);
        assertEquals(0, expected.load);
        for (var split : List.of(List.of(left, tail), List.of(tail, left))) {
            var actual = pose.copy();
            assertEquals(hit, HammerPhysics.substep(actual, split, 0, 0, P));
            assertStatesClose(expected, actual, 1e-9, "leaving the last piece");
        }
    }

    @Test
    void aTurnIntoAJoinClearsTheOverlapAlongTheOriginalNormal() {
        for (double grade : new double[]{.25, .5, 1, 2}) {
            for (double side : new double[]{-1, 1}) {
                double g = side * grade;
                var whole = new Box(-1, -3, 1, grade, 0, 6.5, 1).withRises(0, 2 * g);
                var left = new Box(-1, -3, 0, max(-g, 0), 0, 6.5, 1).withRises(0, g);
                var right = new Box(0, -3, 1, max(g, 0), 0, 6.5, 1).withRises(0, g);
                for (double dx : new double[]{.001, .005, .009}) {
                    var pose = new PotPhysicsState(0, -.010, 0, 0);
                    pose.u = side * (dx - WIDTH / 2);
                    pose.setHeadOffset(-side, 1);
                    pose.aim(-side, 1);
                    pose.vv = P.gravity() * HammerPhysics.STEP_DT;
                    var expected = pose.copy();
                    var impact = HammerPhysics.substep(expected, List.of(whole), 0, 0, P);
                    assertTrue(expected.v > pose.v);
                    for (var split : List.of(List.of(left, right), List.of(right, left))) {
                        var actual = pose.copy();
                        assertEquals(impact, HammerPhysics.substep(actual, split, 0, 0, P));
                        assertStatesClose(expected, actual, 1e-9, "join grade=" + g + " x=" + dx);
                    }
                }
            }
        }
    }

    @Test
    void dividingAndPermutingTheSlopeCannotTurnSeamsIntoObstacles() {
        for (double grade : new double[]{-.25, .5, -1, 2}) {
            for (boolean ceiling : new boolean[]{false, true}) {
                var wide = rampTiles(grade, ceiling, 1, .02);
                var tiles = rampTiles(grade, ceiling, 64, .02);
                var shuffled = new ArrayList<>(tiles);
                Collections.shuffle(shuffled, new Random(971));
                double start = ceiling ? -TORSO_TOP - abs(grade) * TORSO_WIDTH / 2 : abs(grade) * WIDTH / 2;
                var a = new PotPhysicsState(0, start, 0, 0);
                double sign = signum(grade) * (ceiling ? -1 : 1);
                a.setHeadOffset(-sign, ceiling ? -.25 : 1);
                a.aim(a.headRelU(), a.headRelV());
                a.vu = sign * 8;
                a.vv = a.vu * grade + (ceiling ? 3 : -3);
                var b = a.copy();
                var c = a.copy();
                for (int step = 0; step < 160; step++) {
                    var label = "step=" + step + " grade=" + grade + " ceiling=" + ceiling;
                    var impact = HammerPhysics.substep(a, wide, 0, 0, P);
                    var split = HammerPhysics.substep(b, tiles, 0, 0, P);
                    assertEquals(split, HammerPhysics.substep(c, shuffled, 0, 0, P), label);
                    assertStatesClose(b, c, 1e-10, label);
                    assertEquals(impact.speed(), split.speed(), 1e-5, label);
                    assertEquals(impact.potSpeed(), split.potSpeed(), 1e-5, label);
                    assertEquals(impact.strikeBlock(), split.strikeBlock(), label);
                    assertStatesClose(a, b, 1e-7, label);
                }
                assertTrue(abs(a.u) > .5, "did not cross multiple seams");
            }
        }
    }

    @Test
    void downhillMotionMirrorsAndTranslatesWithTheGrade() {
        for (double grade : new double[]{.25, .5, 1, 2}) {
            var tiles = rampTiles(grade, false, 16, 0);
            var mirrored = mirrorBoxes(tiles);
            var shifted = shiftBoxes(tiles, 64);
            var a = new PotPhysicsState(0, WIDTH / 2 * grade, 0, 0);
            a.setHeadOffset(-1.25, .45);
            a.aim(a.headRelU(), a.headRelV());
            var b = mirrorState(a);
            var c = a.copy();
            c.u += 64;
            for (double[] input : strokes(new Random(3247), 128)) {
                HammerPhysics.substep(a, tiles, input[0], input[1], P);
                HammerPhysics.substep(b, mirrored, -input[0], input[1], P);
                HammerPhysics.substep(c, shifted, input[0], input[1], P);
                var moved = a.copy();
                moved.u += 64;
                assertStatesClose(mirrorState(a), b, 1e-7, "mirror grade=" + grade);
                assertStatesClose(moved, c, 1e-7, "translate grade=" + grade);
            }
            assertTrue(a.u < -.1);
        }
    }

    private static List<Box> sampleCourse() {
        return List.of(new Box(-12, -1, 12, 0, P.stoneFriction(), P.gripSpeed(), 1),
                       new Box(3, 0, 8, 2, P.stoneFriction(), P.gripSpeed(), 2),
                       new Box(-8, 0, -4, 1, P.stoneFriction(), P.gripSpeed(), 3));
    }

    private static List<Box> tiledCourse(List<Box> wide) {
        var tiled = new ArrayList<Box>();
        for (Box b : wide) {
            tiled.addAll(unitTiles(b));
        }
        return tiled;
    }

    @Property(tries = 40)
    void tileSubdivisionProducesIdenticalTrajectory(@ForAll long seed) {
        var random = new Random(seed);
        var wide = sampleCourse();
        var tiled = tiledCourse(wide);
        var a = initialGroundState(random);
        var b = a.copy();
        for (double[] in : strokes(random, 96)) {
            var impact = HammerPhysics.substep(a, wide, in[0], in[1], P);
            assertEquals(impact, HammerPhysics.substep(b, tiled, in[0], in[1], P), "subdivision seed=" + seed);
            assertStatesClose(a, b, 1e-12, "subdivision seed=" + seed);
        }
    }

    @Property(tries = 40)
    void boxPermutationProducesIdenticalTrajectory(@ForAll long seed) {
        var random = new Random(seed);
        var tiled = tiledCourse(sampleCourse());
        var shuffled = new ArrayList<>(tiled);
        Collections.shuffle(shuffled, random);
        var a = initialGroundState(random);
        var b = a.copy();
        for (double[] in : strokes(random, 96)) {
            var impact = HammerPhysics.substep(a, tiled, in[0], in[1], P);
            assertEquals(impact, HammerPhysics.substep(b, shuffled, in[0], in[1], P), "permutation seed=" + seed);
            assertStatesClose(a, b, 1e-12, "permutation seed=" + seed);
        }
    }

    @Property(tries = 40)
    void mirrorSymmetryHoldsAcrossStrokes(@ForAll long seed) {
        var random = new Random(seed);
        var boxes = sampleCourse();
        var mirrored = mirrorBoxes(boxes);
        var a = initialGroundState(random);
        var b = mirrorState(a);
        for (double[] in : strokes(random, 48)) {
            HammerPhysics.substep(a, boxes, in[0], in[1], P);
            HammerPhysics.substep(b, mirrored, -in[0], in[1], P);
            assertStatesClose(mirrorState(a), b, 1e-7, "mirror seed=" + seed);
        }
    }

    @Test
    void supportAcrossAGapAndOverhangOnEitherSideAreIndependentOfElevation() {
        var p = P.with("airDrag", 0);
        for (double y : new double[]{-48, 0, 96}) {
            var left = new Box(-1, y - 1, -.125, y, p.stoneFriction(), p.gripSpeed(), 1);
            var right = new Box(.125, y - 1, 1, y, p.stoneFriction(), p.gripSpeed(), 2);
            for (int side : new int[]{-1, 0, 1}) {
                var supports = side == 0 ? List.of(left, right) : List.of(side > 0 ? left : right);
                var s = new PotPhysicsState(0, y, 0, 0);
                HammerPhysics.substep(s, supports, 0, 0, p);
                assertEquals(side * .125, s.overhang, 1e-10);
                assertEquals((p.bodyMass() + 1) * p.gravity(), s.load, 1e-7);
                HammerPhysics.substep(s, supports, 0, 0, p);
                assertEquals(side, Math.signum(s.tilt));
                assertEquals(y, s.v, 1e-10);
            }
        }
    }

    @Test
    void reachingEitherExtensionLimitFarFromTheOriginDoesNotStopFreeFlight() {
        for (double sign : new double[]{-1, 1}) {
            for (double limit : new double[]{MIN, MAX}) {
                var start = new PotPhysicsState(0, 0, 0, 0);
                start.vu = 5;
                start.setHeadOffset(sign * (limit == MAX ? MAX - .0001 : MIN + .0001), 0);
                start.aim(sign * (limit == MAX ? 2.65 : .6), 0);
                var reference = start.copy();
                HammerPhysics.substep(reference, List.of(), 0, 0, P);
                assertEquals(limit, reference.length, 1e-10);
                assertTrue(reference.vu > 4);
                for (int offset : new int[]{-30_000_000, -40_000, 40_000, 30_000_000}) {
                    var shifted = start.copy();
                    shifted.u = offset;
                    HammerPhysics.substep(shifted, List.of(), 0, 0, P);
                    assertEquals(reference.u, shifted.u - offset, 1e-7, "u at " + offset);
                    assertEquals(reference.v, shifted.v, 1e-7, "v at " + offset);
                    assertEquals(reference.vu, shifted.vu, 1e-7, "vu at " + offset);
                    assertEquals(reference.vv, shifted.vv, 1e-7, "vv at " + offset);
                    assertTrue(shifted.length >= MIN && shifted.length <= MAX, "length=" + shifted.length);
                    assertEquals(limit, shifted.length, 1e-8);
                }
            }
        }
    }

    @Property(tries = 30)
    void largeCoordinateTranslationPreservesRelativeMotion(@ForAll long seed,
                                                           @ForAll @IntRange(min = -1_000_000, max = 1_000_000) int offset) {
        var random = new Random(seed);
        var boxes = sampleCourse();
        var shifted = shiftBoxes(boxes, offset);
        var a = initialGroundState(random);
        var b = a.copy();
        b.u += offset;
        for (double[] in : strokes(random, 48)) {
            HammerPhysics.substep(a, boxes, in[0], in[1], P);
            HammerPhysics.substep(b, shifted, in[0], in[1], P);
            var back = b.copy();
            back.u -= offset;
            assertStatesClose(a, back, 1e-4, "translation offset=" + offset + " seed=" + seed);
        }
    }

    @Property(tries = 30)
    void ninetyDegreePlaneRotationsSliceAndSimulateIdentically(@ForAll long seed,
                                                               @ForAll @IntRange(min = 1, max = 3) int quarterTurns) {
        var random = new Random(seed);
        record Box3(double x0, double x1, double z0, double z1, double y0, double y1, int id) {
        }
        var world3d = List.of(new Box3(-12, 12, -2, 2, -1, 0, 1),
                              new Box3(3, 8, -0.5, 0.5, 0, 2, 2),
                              new Box3(-7, -3, -0.4, 0.4, 0, 1.5, 3));
        double yaw = quarterTurns * 90.0;
        var base = new PlaneBasis(0);
        var turned = new PlaneBasis(yaw);

        var boxes0 = new ArrayList<Box>();
        var boxesR = new ArrayList<Box>();
        for (Box3 b : world3d) {
            var s0 = base.sliceAabb(b.x0,
                                    b.x1,
                                    b.z0,
                                    b.z1,
                                    b.y0,
                                    b.y1,
                                    WIDTH * .5,
                                    P.stoneFriction(),
                                    P.gripSpeed(),
                                    b.id);
            if (s0 != null) {
                boxes0.add(s0);
            }
            double rx0 = Double.POSITIVE_INFINITY, rx1 = Double.NEGATIVE_INFINITY;
            double rz0 = Double.POSITIVE_INFINITY, rz1 = Double.NEGATIVE_INFINITY;
            for (double x : new double[]{b.x0, b.x1}) {
                for (double z : new double[]{b.z0, b.z1}) {
                    double wx = x * turned.ux() + z * turned.nx();
                    double wz = x * turned.uz() + z * turned.nz();
                    rx0 = Math.min(rx0, wx);
                    rx1 = Math.max(rx1, wx);
                    rz0 = Math.min(rz0, wz);
                    rz1 = Math.max(rz1, wz);
                }
            }
            var sr = turned.sliceAabb(rx0,
                                      rx1,
                                      rz0,
                                      rz1,
                                      b.y0,
                                      b.y1,
                                      WIDTH * .5,
                                      P.stoneFriction(),
                                      P.gripSpeed(),
                                      b.id);
            if (sr != null) {
                boxesR.add(sr);
            }
        }
        assertEquals(boxes0.size(), boxesR.size(), "yaw=" + yaw);
        var a = initialGroundState(random);
        var b = a.copy();
        b.plane = turned;
        for (double[] in : strokes(random, 48)) {
            HammerPhysics.substep(a, boxes0, in[0], in[1], P);
            HammerPhysics.substep(b, boxesR, in[0], in[1], P);
            assertStatesClose(a, b, 1e-10, "rotation yaw=" + yaw + " seed=" + seed);
        }
    }

    private static PhysicsParams randomParams(Random random) {
        PhysicsParams params = PhysicsParams.DEFAULT;
        for (RecordComponent component : PhysicsParams.class.getRecordComponents()) {
            String name = component.getName();
            double lo = PhysicsParams.min(name);
            double hi = PhysicsParams.max(name);
            double value = switch (random.nextInt(4)) {
                case 0 -> lo;
                case 1 -> hi;
                default -> random.nextDouble(lo, hi);
            };
            params = params.with(name, value);
        }
        return params;
    }

    private static final double HALF_WIDTH = 2.55, ROOF = 5.25;

    private static List<Box> room(double thickness, double friction, double gripSpeed) {
        double edge = HALF_WIDTH + thickness;
        return List.of(new Box(-edge, -thickness, edge, 0, friction, gripSpeed, 1),
                       new Box(-edge, 0, -HALF_WIDTH, ROOF, friction, gripSpeed, 2),
                       new Box(HALF_WIDTH, 0, edge, ROOF, friction, gripSpeed, 3),
                       new Box(-edge, ROOF, edge, ROOF + thickness, friction, gripSpeed, 4));
    }

    @Property(tries = 64)
    void fullSpeedImpactsStayInsideEvenInfinitelyThinWalls(@ForAll long seed) {
        var random = new Random(seed);
        var params = random.nextBoolean() ? P : randomParams(random);
        double friction = switch (random.nextInt(4)) {
            case 0 -> 0;
            case 1 -> 2;
            case 2 -> .005;
            default -> params.stoneFriction();
        };
        var solid = room(1, friction, params.gripSpeed());
        var thin = new ArrayList<>(room(random.nextBoolean() ? 0 : 1.0 / 1024, friction, params.gripSpeed()));
        Collections.shuffle(thin, random);
        var a = new PotPhysicsState(0, ROOF / 2 - SHOULDER, 0, 0);
        a.angle = random.nextDouble(-Math.PI, Math.PI);
        a.length = random.nextDouble(MIN, MAX);
        a.aim(a.headRelU(), a.headRelV());
        a.omega = random.nextDouble(-62, 62);
        a.extensionSpeed = random.nextDouble(-120, 120);
        double direction = random.nextDouble(-Math.PI, Math.PI);
        a.vu = HammerPhysics.MAX_POT_SPEED * Math.cos(direction);
        a.vv = HammerPhysics.MAX_POT_SPEED * Math.sin(direction);
        var b = a.copy();
        for (int i = 0; i < 96; i++) {
            double u = random.nextDouble(-80, 80), v = random.nextDouble(-80, 80);
            var impact = HammerPhysics.substep(a, solid, u, v, params);
            var solver = HammerPhysics.substepWithSolver(b, thin, u, v, params);
            String ctx = "seed=" + seed + " step=" + i;
            assertTrue(Math.abs(b.u) + WIDTH / 2 <= HALF_WIDTH + 1e-6 && b.v >= -1e-6 && b.v + TORSO_TOP <= ROOF + 1e-6,
                       ctx + " body");
            assertTrue(Math.abs(b.headU()) + HEAD <= HALF_WIDTH + 1e-6 && b.headV() >= HEAD - 1e-6
                    && b.headV() + HEAD <= ROOF + 1e-6, ctx + " head");
            SolverTest.assertWithinBudget(solver, ctx);
            assertStatesClose(a, b, 1e-9, ctx);
            assertEquals(impact, solver.impact, ctx);
        }
    }

    @Property(tries = 60)
    void arbitraryValidParamsStayFiniteAndWithinHardBounds(@ForAll long seed) {
        var random = new Random(seed);
        var params = randomParams(random);
        var boxes = new ArrayList<Box>();
        boxes.add(new Box(-50, -1, 50, 0, params.stoneFriction(), params.gripSpeed(), 1));
        for (int i = 0; i < 6; i++) {
            double left = random.nextDouble(-5, 5);
            double bottom = random.nextDouble(0, 4);
            boxes.add(new Box(left,
                              bottom,
                              left + random.nextDouble(.25, 2.5),
                              bottom + random.nextDouble(.25, 2.5),
                              random.nextDouble(0, 2),
                              random.nextDouble(.5, 40),
                              i + 2));
        }
        var s = initialGroundState(random);
        s.vu = random.nextDouble(-30, 30);
        s.vv = random.nextDouble(-30, 30);
        for (int step = 0; step < 48; step++) {
            double mu = random.nextDouble(-100, 100);
            double mv = random.nextDouble(-100, 100);
            var hit = HammerPhysics.substep(s, boxes, mu, mv, params);
            String ctx = "seed=" + seed + " step=" + step;
            assertTrue(Double.isFinite(s.u) && Double.isFinite(s.v), ctx + " pos");
            assertTrue(Double.isFinite(s.vu) && Double.isFinite(s.vv), ctx + " vel");
            assertTrue(Double.isFinite(s.angle) && Double.isFinite(s.length), ctx + " shaft");
            assertTrue(Double.isFinite(s.tilt) && Double.isFinite(s.tiltSpeed), ctx + " tilt");
            assertTrue(Double.isFinite(s.targetU) && Double.isFinite(s.targetV), ctx + " target");
            assertTrue(Math.hypot(s.vu, s.vv) <= HammerPhysics.MAX_POT_SPEED + 1e-6, ctx + " speed");
            assertTrue(Math.abs(s.tilt) <= MAX_TILT + 1e-6, ctx + " tilt bound");
            assertTrue(s.length >= MIN - 1e-6 && s.length <= MAX + 1e-6, ctx + " length bound=" + s.length);
            assertTrue(hit.speed() >= 0 && hit.speed() <= 160, ctx + " hit speed");
            assertTrue(hit.scrape() >= 0 && hit.scrape() <= 160, ctx + " scrape");
            assertTrue(hit.potSpeed() >= 0 && hit.potSpeed() <= 160, ctx + " potSpeed");
        }
    }
}
