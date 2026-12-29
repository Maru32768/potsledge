package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.Belt;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.*;

class RampProfileTest {
    private static final double EPS = 1e-8;
    private static final double HALF = PotPhysicsState.WIDTH / 2;

    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static List<Box> slice(RampProfile ramp, double angle, double x, double z) {
        var boxes = new ArrayList<Box>();
        ramp.slice(BlockPos.ZERO, new PlaneBasis(angle), x, z, Surface.BASE, 11, (whole, cut) -> {
            assertEquals(new AABB(BlockPos.ZERO), whole);
            assertEquals(11, cut.block());
            assertEquals(Surface.BASE.friction(), cut.friction());
            assertEquals(Surface.BASE.gripSpeed(), cut.gripSpeed());
            boxes.add(cut);
        });
        return boxes;
    }

    @Test
    void obliqueSectionsHaveTheProjectedGradeAndQuarterTurnsPreserveMotion() {
        for (double angle : new double[]{0, 15, 30, 45, 60, 85, 90, 120, 180, -30}) {
            for (boolean ceiling : new boolean[]{false, true}) {
                for (double rise : new double[]{.25, .5, 1, 2}) {
                    var east = new RampProfile(Direction.EAST, ceiling, 0, rise);
                    var south = new RampProfile(Direction.SOUTH, ceiling, 0, rise);
                    double x = rise == 2 ? .25 : .5;
                    var initial = slice(east, angle, x, .5);
                    var turned = slice(south, angle + 90, .5, x);
                    assertEquals(initial.size(), turned.size());
                    boolean hasSlope = false;
                    for (int i = 0; i < initial.size(); i++) {
                        var a = initial.get(i);
                        var b = turned.get(i);
                        assertEquals(a.left(), b.left(), EPS);
                        assertEquals(a.right(), b.right(), EPS);
                        assertEquals(a.top(), b.top(), EPS);
                        assertEquals(a.bottom(), b.bottom(), EPS);
                        assertEquals(a.upperRise(), b.upperRise(), EPS);
                        assertEquals(a.lowerRise(), b.lowerRise(), EPS);
                        if (a.inclined()) {
                            hasSlope = true;
                            assertEquals(rise * cos(toRadians(angle)), ceiling ? a.lowerGrade() : a.upperGrade(), EPS);
                        }
                    }
                    if (angle == 90) {
                        assertFalse(hasSlope);
                        for (var box : initial) {
                            assertNull(box.sides());
                        }
                    } else if (rise <= 1 && abs(cos(toRadians(angle))) >= .5) {
                        assertTrue(hasSlope, east + " at " + angle);
                    }
                    if (!ceiling && rise == .5) {
                        var a = new PotPhysicsState(x, .65, .5, angle);
                        var b = new PotPhysicsState(.5, .65, x, angle + 90);
                        for (int i = 0; i < 160; i++) {
                            HammerPhysics.substep(a, initial, 0, 0, PhysicsParams.DEFAULT);
                            HammerPhysics.substep(b, turned, 0, 0, PhysicsParams.DEFAULT);
                            assertEquals(a.u, b.u, EPS);
                            assertEquals(a.v, b.v, EPS);
                            assertEquals(a.tilt, b.tilt, EPS);
                            assertEquals(a.vu, b.vu, EPS);
                            assertEquals(a.vv, b.vv, EPS);
                        }
                    }
                }
            }
        }
    }

    @Test
    void turningOnAnObliqueRampUsesTheNewSliceBeforeTheFirstLean() {
        var profile = new RampProfile(Direction.EAST, false, 0, .5);
        var pose = new PotPhysicsState(.25, (.25 + HALF) * .5, .5, 45);
        pose.setHeadOffset(-1, 1);
        pose.aim(-1, 1);
        HammerPhysics.substep(pose, slice(profile, 45, pose.x(), pose.z()), 0, 0, PhysicsParams.DEFAULT);
        assertTrue(pose.load > 0);
        for (double yaw : new double[]{90, 0, 60, 150, 45}) {
            PotDrive.turnTo(pose, yaw, s -> slice(profile, s.plane.yawDeg(), s.x(), s.z()));
            assertEquals(.5 * cos(toRadians(yaw)), tan(pose.slopeAngle), EPS);
        }
    }

    @Test
    void vanillaStepsAreInscribedEvenOnCeilingsAndAtTheSteepSplit() {
        for (var grade : RampBlock.Grade.values()) {
            for (int part = 0; part < grade.sections; part++) {
                double base = grade.rise == 2 ? -part : part * grade.rise;
                for (boolean ceiling : new boolean[]{false, true}) {
                    for (Direction facing : Direction.Plane.HORIZONTAL) {
                        var ramp = new RampProfile(facing, ceiling, base, grade.rise);
                        var boxes = ramp.stairs()
                                        .toAabbs();
                        assertFalse(boxes.isEmpty());
                        for (AABB box : boxes) {
                            for (double x : new double[]{box.minX, box.maxX}) {
                                for (double z : new double[]{box.minZ, box.maxZ}) {
                                    double q = .5 + (x - .5) * facing.getStepX() + (z - .5) * facing.getStepZ();
                                    assertTrue(ceiling ? box.minY >= ramp.height(q) : box.maxY <= ramp.height(q),
                                               ramp.toString());
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static List<Box> placedRun(double grade, int yaw, Surface surface) {
        var plane = new PlaneBasis(yaw);
        var boxes = new ArrayList<Box>();
        for (int x = -6; x < 6; x++) {
            int floor = (int) floor(x * grade);
            for (int z = -6; z < 6; z++) {
                for (int section = 0; section < (grade == 2 ? 2 : 1); section++) {
                    var pos = new BlockPos(x, floor + section, z);
                    var profile = new RampProfile(Direction.EAST, false, x * grade - pos.getY(), grade);
                    profile.slice(pos, plane, 0, .5, surface, 11, (whole, cut) -> boxes.add(cut));
                }
            }
        }
        return boxes;
    }

    @Test
    void parallelBeltsUseTheCloserLaneDespiteRoundoffInTheClippedNormals() {
        var plane = new PlaneBasis(5);
        var profile = new RampProfile(Direction.EAST, false, 0, .25);
        var faces = new ArrayList<Box>();
        for (var pos : List.of(BlockPos.ZERO.north(), BlockPos.ZERO)) {
            profile.slice(pos, plane, .05, -.35, new Surface(.6, 12), 10 - pos.getZ(), (whole, box) -> {
                if (box.inclined()) {
                    var belt = new Belt(Belt.Face.TOP, pos.getZ() < 0 ? 2 : -2);
                    faces.add(box.withBelt(belt));
                }
            });
        }
        assertEquals(2, faces.size());
        assertEquals(faces.getFirst()
                          .upperGrade(),
                     faces.getLast()
                          .upperGrade(),
                     1e-12);
        assertTrue(faces.getFirst()
                        .left() < 0
                && faces.getLast()
                        .left() > 0);
        var s = new PotPhysicsState(.05, .25 * (.05 + HALF), -.35, 5);
        s.setHeadOffset(-1, .95);
        s.aim(-1, .95);
        var expected = s.copy();
        var reversed = s.copy();
        HammerPhysics.substep(expected, List.of(faces.getFirst()), 0, 0, PhysicsParams.DEFAULT);
        HammerPhysics.substep(s, faces, 0, 0, PhysicsParams.DEFAULT);
        HammerPhysics.substep(reversed, faces.reversed(), 0, 0, PhysicsParams.DEFAULT);
        assertTrue(expected.vu > 0);
        assertEquals(expected.vu, s.vu, EPS);
        assertEquals(expected.vu, reversed.vu, EPS);
    }

    @Test
    void aConveyorDoesNotDriveTheHorizontalCapAtTheEndOfItsSlope() {
        var ramp = new RampProfile(Direction.EAST, false, 0, 1);
        for (int yaw : new int[]{45, 135}) {
            var belt = new Belt(Belt.Face.TOP, copySign(2, cos(toRadians(yaw))));
            var boxes = slice(ramp, yaw, .5, .5).stream()
                                                .map(b -> b.inclined() ? b.withBelt(belt) : b)
                                                .toList();
            assertEquals(2, boxes.size());
            var incline = boxes.stream()
                               .filter(Box::inclined)
                               .findFirst()
                               .orElseThrow();
            var s = new PotPhysicsState(.5, 1, .5, yaw);
            s.u = incline.upperRise() > 0 ? incline.right() : incline.left();
            s.setHeadOffset(0, 1.1);
            s.aim(0, 1.1);
            var reversed = s.copy();
            HammerPhysics.substep(s, boxes, 0, 0, PhysicsParams.DEFAULT);
            HammerPhysics.substep(reversed, boxes.reversed(), 0, 0, PhysicsParams.DEFAULT);
            assertEquals(s.vu, reversed.vu, 1e-10);
            assertEquals(0, s.vu, 1e-10);
            assertTrue(s.load > 0);
        }
    }

    @Test
    void skimmingAFlatCapOnAConveyorRampDoesNotInterruptTheRide() {
        var rubber = new Surface(.6, 12);
        for (int yaw : new int[]{2, 10, 15, 17, 23, 45, 74, 109, 163, 178}) {
            double cosine = cos(toRadians(yaw));
            for (double rise : new double[]{.25, .5, 1, 2}) {
                double grade = rise * cosine;
                var pieces = placedRun(rise, yaw, rubber);
                var surface = new Box(-10,
                                      -21,
                                      10,
                                      10 * abs(grade) + (rise - abs(grade)) * HALF,
                                      .6,
                                      12,
                                      11).withRises(0, 20 * grade);
                for (int sign : new int[]{-1, 1}) {
                    var belt = new Belt(Belt.Face.TOP, sign * 4 * cosine * hypot(1, rise) / hypot(1, grade));
                    var tiles = pieces.stream()
                                      .map(box -> box.inclined() ? box.withBelt(belt) : box)
                                      .toList();
                    var continuous = List.of(surface.withBelt(belt));
                    var pose = new PotPhysicsState(0, rise * HALF, .5, yaw);
                    pose.setHeadOffset(grade < 0 ? 1 : -1, 1);
                    pose.aim(pose.headRelU(), 1);
                    var expected = pose.copy();
                    String context = "yaw=" + yaw + " rise=" + rise + " sign=" + sign;
                    for (int i = 0; i < 240; i++) {
                        HammerPhysics.substep(expected, continuous, 0, 0, PhysicsParams.DEFAULT);
                        HammerPhysics.substep(pose, tiles, 0, 0, PhysicsParams.DEFAULT);
                        assertEquals(expected.u, pose.u, 1e-7, context);
                        assertEquals(expected.v, pose.v, 1e-7, context);
                        assertEquals(expected.vu, pose.vu, 1e-7, context);
                        assertEquals(expected.vv, pose.vv, 1e-7, context);
                    }
                }
            }
        }
    }

    @Test
    void aRunOfPlacedRampsFollowsTheSameLineAcrossEverySection() {
        compareRun(false, new Surface(0, 2));
    }

    @Test
    void theHammerSlidesAcrossObliqueJoinsWithOrWithoutGrip() {
        compareRun(true, new Surface(0, 2));
        compareRun(true, Surface.BASE);
    }

    private static void compareRun(boolean head, Surface surface) {
        for (int yaw : new int[]{0, 20, 34, 45, 62, 65, 80, 90, 115, 118, 135, 146, 160, 180}) {
            for (double rise : new double[]{.25, .5, 1, 2}) {
                var run = placedRun(rise, yaw, surface);
                double grade = rise * cos(toRadians(yaw));
                double offset = (rise - abs(grade)) * HALF;
                var continuous = List.of(new Box(-10,
                                                 -21,
                                                 10,
                                                 10 * abs(grade) + offset,
                                                 surface.friction(),
                                                 surface.gripSpeed(),
                                                 11).withRises(0, 20 * grade));
                for (int sign : new int[]{-1, 1}) {
                    var pose = new PotPhysicsState(0, rise * HALF, .5, yaw);
                    if (head) {
                        pose.v += .5;
                        double x = grade < 0 ? -1.15 : 1.15;
                        double y = x * grade + offset + (abs(grade) + 1) * PotPhysicsState.HEAD;
                        pose.setHeadOffset(x, y - pose.v - PotPhysicsState.SHOULDER);
                    } else {
                        pose.setHeadOffset(grade < 0 ? 1 : -1, 1);
                    }
                    pose.aim(pose.headRelU(), pose.headRelV());
                    pose.vu = sign * 11;
                    pose.vv = pose.vu * grade;
                    var reference = pose.copy();
                    for (int step = 0; step < 80; step++) {
                        HammerPhysics.substep(reference, continuous, 0, 0, PhysicsParams.DEFAULT);
                        HammerPhysics.substep(pose, run, 0, 0, PhysicsParams.DEFAULT);
                        if (abs(pose.u - reference.u) > 1e-6 || abs(pose.v - reference.v) > 1e-6
                                || abs(pose.headU() - reference.headU()) > 1e-6
                                || abs(pose.headV() - reference.headV()) > 1e-6) {
                            fail("head=" + head + " surface=" + surface + " grade=" + rise + " yaw=" + yaw
                                    + " direction=" + sign + " step=" + step + " expected " + reference.u + ","
                                    + reference.v + " got " + pose.u + "," + pose.v);
                        }
                    }
                }
            }
        }
    }

    @Test
    void everySectionMatchesTheExtremeCornerOfTheSquareFootprint() {
        var random = new Random(7473);
        for (var grade : RampBlock.Grade.values()) {
            for (int section = 0; section < grade.sections; section++) {
                double base = grade == RampBlock.Grade.DOUBLE ? -section : section * grade.rise;
                for (boolean ceiling : new boolean[]{false, true}) {
                    for (Direction dir : Direction.Plane.HORIZONTAL) {
                        var profile = new RampProfile(dir, ceiling, base, grade.rise);
                        for (int i = 0; i < 48; i++) {
                            double x = random.nextDouble(-HALF, 1 + HALF), z = random.nextDouble(-HALF, 1 + HALF);
                            double yaw = random.nextDouble(-180, 180);
                            double q = .5 + (x - .5) * dir.getStepX() + (z - .5) * dir.getStepZ()
                                    + (ceiling ? -HALF : HALF);
                            double expected = profile.height(clamp(q, 0, 1)), actual = ceiling ? 1 : 0;
                            for (var cut : slice(profile, yaw, x, z)) {
                                if (cut.sideLeft() > HALF || cut.sideRight() < -HALF) {
                                    continue;
                                }
                                if (ceiling) {
                                    double corner = cut.lowerGrade() > 0 ? -HALF : HALF;
                                    actual = min(actual, cut.bottomAt(clamp(corner, cut.left(), cut.right())));
                                } else {
                                    double corner = cut.upperGrade() > 0 ? HALF : -HALF;
                                    actual = max(actual, cut.topAt(clamp(corner, cut.left(), cut.right())));
                                }
                            }
                            assertEquals(expected, actual, EPS, () -> profile + " at " + x + ", " + z + ", yaw=" + yaw);
                        }
                    }
                }
            }
        }
    }

    @Test
    void slicingASquareFootprintCannotMissAnInscribedStep() {
        for (double rise : new double[]{.25, .5, 1, 2}) {
            for (boolean ceiling : new boolean[]{false, true}) {
                for (int part = 0; part < (rise == 2 ? 2 : 1); part++) {
                    var ramp = new RampProfile(Direction.EAST, ceiling, -part, rise);
                    var stairs = ramp.stairs()
                                     .toAabbs();
                    for (int yaw = 0; yaw <= 90; yaw += 5) {
                        for (int ix = -3; ix <= 13; ix++) {
                            for (int iz = -3; iz <= 13; iz++) {
                                double x = ix * .1, z = iz * .1;
                                double half = HALF - .025;
                                double height = ceiling ? 1 : 0;
                                for (var box : slice(ramp, yaw, x, z)) {
                                    if (box.sideLeft() > HALF || box.sideRight() < -HALF) {
                                        continue;
                                    }
                                    height = ceiling ? min(height, box.bottomAt(max(box.left(), -HALF)))
                                            : max(height, box.topAt(min(box.right(), HALF)));
                                }
                                var pot = new AABB(x - half,
                                                   ceiling ? height - .825 : height + .025,
                                                   z - half,
                                                   x + half,
                                                   ceiling ? height - .025 : height + .825,
                                                   z + half);
                                for (var step : stairs) {
                                    if (step.intersects(pot)) {
                                        fail(ramp + " yaw=" + yaw + " x=" + x + " z=" + z + " height=" + height
                                                + " step=" + step);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
