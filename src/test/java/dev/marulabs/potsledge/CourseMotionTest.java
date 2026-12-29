package dev.marulabs.potsledge;

import dev.marulabs.potsledge.CourseMotion.Cleats;
import dev.marulabs.potsledge.CourseMotion.Travel;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.*;

class CourseMotionTest {
    private static final double EPS = 1e-7;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aPlatformUsesTheServerEpochAndItsVelocitySpansOneWholeSubstep() {
        var travel = new Travel(375, 73);
        long start = Long.MAX_VALUE - 500;
        for (var axis : Direction.Axis.values()) {
            for (int i = 0; i <= 73 * 4; i++) {
                double f = .37;
                var part = travel.plate(axis, start, start + i, f);
                var next = travel.plate(axis, start, start + i, f + 1.0 / HammerPhysics.STEPS);
                for (var dir : Direction.Axis.values()) {
                    double base = dir == Direction.Axis.Y ? .5 : 0;
                    double offset = dir == axis ? 3.75 * sin((i + f) * 2 * PI / 73) : 0;
                    assertEquals(base + offset,
                                 part.box()
                                     .min(dir),
                                 1e-10);
                    assertEquals(next.box()
                                     .min(dir),
                                 part.box()
                                     .min(dir)
                                         + part.velocity()
                                               .get(dir) * HammerPhysics.STEP_DT,
                                 1e-10);
                }
                assertEquals(part, travel.plate(axis, 0, i, f));
            }
        }
        assertEquals(0, travel.offset(-120, -120, 0));
        assertEquals(3.75, travel.offset(-120, -102, .25), 1e-10);
    }

    @Test
    void theServerTravelAllowanceCoversTheFastestDeckAndBelt() {
        var fastest = new Travel(Travel.MAX_AMPLITUDE, Travel.MIN_PERIOD);
        double deck = fastest.offset(0, 0, .5) - fastest.offset(0, 0, -.5);
        double belt = ConveyorBlock.SPEED.getPossibleValues()
                                         .stream()
                                         .mapToInt(Integer::intValue)
                                         .max()
                                         .orElseThrow() / 20.0;
        for (double travel : new double[]{deck, belt}) {
            var state = new PacketValidation.State(PacketValidation.MAX_STEP_DIST + travel, 0, 0, 0, 0, 1, 1, 0, 0, 0);
            assertFalse(PacketValidation.valid(state, true, 0, 0, 0, 0));
            assertTrue(PacketValidation.valid(state, true, 0, 0, 0, 0, () -> travel));
        }
    }

    private record Strip(double from, double to) {
    }

    @Test
    void independentBlocksGiveOneUnbrokenWorldPatternAtAllGradesAndOrientations() {
        for (var direction : Direction.Plane.HORIZONTAL) {
            for (double rise : new double[]{0, .25, .5, 1, 2}) {
                for (int side : new int[]{1, -1, 0}) {
                    if ((side == 0 && rise != 0) || (side < 0 && rise == 0)) {
                        continue;
                    }
                    for (int speed : new int[]{-4, -1, 1, 4}) {
                        for (int spacing : new int[]{20, 37, 70, 163}) {
                            var cleats = new Cleats(spacing);
                            var pieces = strips(cleats, direction, rise, side, speed, Long.MAX_VALUE - 49, .125);
                            var repeat = strips(cleats,
                                                direction,
                                                rise,
                                                side,
                                                speed,
                                                floorMod(Long.MAX_VALUE - 49, spacing),
                                                .125);
                            assertEquals(repeat, pieces);
                            assertTrue(pieces.size() >= 3);
                            for (int i = 1; i < pieces.size() - 1; i++) {
                                var current = pieces.get(i);
                                assertEquals(Cleats.WIDTH, current.to - current.from, EPS);
                                if (i > 1) {
                                    assertEquals(spacing / 100.0, current.from - pieces.get(i - 1).from, EPS);
                                }
                            }
                            var shifted = strips(cleats, direction, rise, side, speed, Long.MAX_VALUE - 49, .1875);
                            var target = pieces.get(1).from + speed * HammerPhysics.STEP_DT;
                            assertTrue(shifted.stream()
                                              .anyMatch(strip -> abs(strip.from - target) < EPS));
                        }
                    }
                }
            }
        }
    }

    private static List<Strip> strips(Cleats cleats,
                                      Direction direction,
                                      double rise,
                                      int side,
                                      int speed,
                                      long tick,
                                      double f) {
        boolean wall = side == 0;
        var result = new ArrayList<Strip>();
        var origin = new BlockPos(-29999970, -13, 29999970);
        double norm = hypot(1, rise);
        for (int i = 0; i < 8; i++) {
            int base = (int) floor(rise * i);
            for (int part = 0; part < (rise == 2 ? 2 : 1); part++) {
                var pos = wall ? origin.above(i) : origin.relative(direction, i)
                                                         .above(base + part);
                var profile = new RampProfile(direction, side < 0, rise == 0 ? .25 : rise * i - base - part, rise);
                var pieces = new ArrayList<MovingPart>();
                cleats.sweep(profile, wall, speed, pos, tick, f, MovingPart.visible(pieces::add));
                for (var piece : pieces) {
                    var box = piece.box();
                    assertEquals(abs(speed),
                                 piece.velocity()
                                      .length(),
                                 1e-8);
                    var axis = direction.getAxis();
                    boolean forward = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
                    double a = wall ? box.minY : forward ? box.min(axis) : 1 - box.max(axis);
                    double b = wall ? box.maxY : forward ? box.max(axis) : 1 - box.min(axis);
                    assertTrue(0 <= a && a < b && b <= 1);
                    if (wall) {
                        assertEquals(Cleats.HEIGHT, box.max(axis) - box.min(axis), EPS);
                    } else {
                        assertEquals(Cleats.HEIGHT, box.getYsize(), EPS);
                        assertEquals(profile.height(forward ? a : b), side > 0 ? box.minY : box.maxY, EPS);
                    }
                    result.add(new Strip((i + a) * norm, (i + b) * norm));
                }
            }
        }
        result.sort(Comparator.comparingDouble(Strip::from));
        var merged = new ArrayList<Strip>();
        for (var strip : result) {
            if (!merged.isEmpty() && abs(strip.from - merged.getLast().to) < EPS) {
                merged.add(new Strip(merged.removeLast().from, strip.to));
            } else {
                merged.add(strip);
            }
        }
        return merged;
    }

    private static PotPhysicsState over(double y) {
        var pose = new PotPhysicsState(0, y, 0, 0);
        pose.setHeadOffset(0, 1.25);
        pose.aim(0, 1.25);
        return pose;
    }

    @Test
    void theEdgeOfAnObliqueDeckSweepsFasterThanItsTread() {
        var plane = new PlaneBasis(60);
        var deck = new MovingPart(new AABB(-1.38125, .15, -.5, -.38125, .3375, .5), 0, 0, new Vec3(4, 0, 0));
        var terrain = new ArrayList<Box>();
        deck.slice(BlockPos.ZERO, plane, 0, 0, Surface.BASE, 1, terrain::add);
        var cut = terrain.getFirst();
        assertEquals(2, cut.velocityU(), EPS, "tread speed along the plane");
        assertEquals(-.3875, cut.right(), EPS);
        var pose = over(0);
        var impact = HammerPhysics.substep(pose, terrain, 0, 0, PhysicsParams.DEFAULT);
        assertEquals(.0125, pose.u, EPS, "the face covers 0.025 blocks before the end of the substep");
        assertEquals(8, pose.vu, EPS, "speed of the intersecting edge");
        assertEquals(8, impact.potSpeed(), EPS);
    }

    @Test
    void aDeckEnteringThePlaneCatchesAFallWithoutExceedingThePotSpeedLimit() {
        var deck = new MovingPart(new AABB(-1.383, .2, -.5, -.383, .3875, .5), 0, 0, new Vec3(25, 0, 0));
        for (double yaw : new double[]{60, 80, 86, 89, 89.9, 90, 90.1, 94, 120}) {
            var terrain = new ArrayList<Box>();
            deck.slice(BlockPos.ZERO, new PlaneBasis(yaw), 0, 0, Surface.BASE, 1, terrain::add);
            var landing = over(.4275);
            landing.vv = -40;
            var impact = HammerPhysics.substep(landing, terrain, 0, 0, PhysicsParams.DEFAULT);
            assertEquals(.3875, landing.v, EPS, "missed crossing at " + yaw);
            assertEquals(40, impact.potSpeed(), .1);
            var sideways = over(0);
            HammerPhysics.substep(sideways, terrain, 0, 0, PhysicsParams.DEFAULT);
            double limit = HammerPhysics.MAX_POT_SPEED;
            assertTrue(hypot(sideways.u, sideways.v) <= limit * HammerPhysics.STEP_DT + EPS, "jump at " + yaw);
            assertTrue(hypot(sideways.vu, sideways.vv) <= limit + EPS);
        }
    }

    @Test
    void aDeckThatHasAlreadyLeftThePlaneCannotCatchALateFall() {
        var deck = new MovingPart(new AABB(-1.367, .2, -.5, -.367, .3875, .5), 0, 0, new Vec3(-25, 0, 0));
        var terrain = new ArrayList<Box>();
        deck.slice(BlockPos.ZERO, new PlaneBasis(90), 0, 0, Surface.BASE, 1, terrain::add);
        assertFalse(terrain.isEmpty());
        var pose = over(.4275);
        pose.vv = -40;
        var impact = HammerPhysics.substep(pose, terrain, 0, 0, PhysicsParams.DEFAULT);
        assertTrue(pose.v < .3875);
        assertEquals(0, impact.potSpeed());
    }

    @Test
    void anObliqueCleatMovingAlongItsOwnSlopeExertsNoNormalThrust() {
        var plane = new PlaneBasis(60);
        double speed = 4 / sqrt(5);
        var tooth = new MovingPart(new AABB(0, 0, 0, Cleats.WIDTH / sqrt(5), Cleats.HEIGHT, 1),
                                   2,
                                   0,
                                   new Vec3(speed, 2 * speed, 0));
        var cuts = new ArrayList<Box>();
        addCuts(tooth, BlockPos.ZERO, plane, cuts);
        var slope = cuts.stream()
                        .filter(cut -> cut.upperRise() != 0)
                        .findFirst()
                        .orElseThrow();
        double corner = (slope.left() + slope.right()) / 2;
        var pose = over(slope.topAt(corner));
        pose.u = corner - PotPhysicsState.WIDTH / 2;
        var hit = HammerPhysics.substep(pose, cuts, 0, 0, PhysicsParams.DEFAULT);
        assertEquals(0, hit.potSpeed(), EPS);
        assertEquals(pose.vv, slope.upperGrade() * pose.vu, EPS);
        assertEquals(slope.topAt(pose.u + PotPhysicsState.WIDTH / 2), pose.v, EPS);
    }

    @Test
    void aCleatStopsPushingAtTheEndOfAWallBelt() {
        var cleats = new Cleats(100);
        var wall = new RampProfile(Direction.EAST, false, .25, 0);
        var plane = new PlaneBasis(0);
        for (double phase : new double[]{.935, .975, 1.02}) {
            var terrain = new ArrayList<Box>();
            cleats.sweep(wall,
                         true,
                         4,
                         BlockPos.ZERO,
                         0,
                         phase * 5,
                         part -> part.slice(BlockPos.ZERO, plane, .375, .5, Surface.BASE, 1, terrain::add));
            assertFalse(terrain.isEmpty());
            var pose = over(1.004);
            var impact = HammerPhysics.substep(pose, terrain, 0, 0, PhysicsParams.DEFAULT);
            assertTrue(pose.v < 1.004, "pushed above the belt at " + phase);
            assertEquals(0, impact.potSpeed());
        }
    }

    @Test
    void cuttingMovingCleatsAtAnObliqueSeamPreservesBothTheGradeAndTheImpact() {
        var cleats = new Cleats(1600);
        for (int yaw : new int[]{0, 51, 60, 75, 90, 112, 120, 180}) {
            var plane = new PlaneBasis(yaw);
            for (double rise : new double[]{.25, .5, 1, 2}) {
                double norm = hypot(1, rise);
                for (int speed : new int[]{-4, 4}) {
                    for (double distance : new double[]{-.07, -.0625, -.0615234375, -.035, 0, .045, .0625, .07}) {
                        double left = (distance - Cleats.WIDTH / 2) / norm, right = left + Cleats.WIDTH / norm;
                        var full = new MovingPart(new AABB(left,
                                                           rise * left,
                                                           -2,
                                                           right,
                                                           rise * left + Cleats.HEIGHT,
                                                           2),
                                                  rise,
                                                  0,
                                                  new Vec3(speed / norm, speed * rise / norm, 0));
                        var whole = new ArrayList<Box>();
                        addCuts(full, BlockPos.ZERO, plane, whole);
                        var split = new ArrayList<Box>();
                        for (int x = -1; x <= 0; x++) {
                            for (int z = -1; z <= 1; z++) {
                                int y = (int) floor(x * rise) + (x < 0 && rise == 2 ? 1 : 0);
                                var pos = new BlockPos(x, y, z);
                                var ramp = new RampProfile(Direction.EAST, false, x * rise - y, rise);
                                cleats.sweep(ramp,
                                             false,
                                             speed,
                                             pos,
                                             0,
                                             20 * distance / speed,
                                             part -> addCuts(part, pos, plane, split));
                            }
                        }
                        var expected = new PotPhysicsState(0, rise * right + Cleats.HEIGHT + .01, .5, yaw);
                        expected.setHeadOffset(0, 1.3);
                        expected.aim(0, 1.3);
                        expected.vv = -92;
                        var actual = expected.copy();
                        HammerPhysics.substep(expected, whole, 0, 0, PhysicsParams.DEFAULT);
                        HammerPhysics.substep(actual, split, 0, 0, PhysicsParams.DEFAULT);
                        String caseName = "yaw " + yaw + " rise " + rise + " speed " + speed + " phase " + distance;
                        assertFalse(split.isEmpty(), caseName);
                        assertEquals(expected.u, actual.u, EPS, caseName);
                        assertEquals(expected.v, actual.v, EPS, caseName);
                        assertEquals(expected.vu, actual.vu, EPS, caseName);
                        assertEquals(expected.vv, actual.vv, EPS, caseName);
                        for (var box : split) {
                            for (double grade : new double[]{box.upperGrade(), box.lowerGrade()}) {
                                if (grade != 0) {
                                    assertEquals(rise * plane.ux(), grade, EPS, caseName);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void addCuts(MovingPart part, BlockPos pos, PlaneBasis plane, List<Box> cuts) {
        part.slice(pos, plane, 0, .5, new Surface(.6, 12), 1, cuts::add);
    }

    @Test
    void collidingWithTheRenderedEdgeUsesItsActualHeightAndVelocity() {
        for (var direction : Direction.Plane.HORIZONTAL) {
            double angle = toDegrees(atan2(direction.getStepZ(), direction.getStepX()));
            var plane = new PlaneBasis(angle);
            for (double rise : new double[]{0, .25, .5, 1, 2}) {
                for (boolean ceiling : new boolean[]{true, false}) {
                    var ramp = new RampProfile(direction, ceiling, rise == 0 ? .25 : 0, rise);
                    var bars = new ArrayList<MovingPart>();
                    var pos = new BlockPos(-12, 115, 7);
                    Cleats.DEFAULT.sweep(ramp, false, -2, pos, 457, .25, MovingPart.visible(bars::add));
                    assertFalse(bars.isEmpty());
                    for (var bar : bars) {
                        var cuts = new ArrayList<Box>();
                        bar.slice(pos, plane, pos.getX() + .5, pos.getZ() + .5, Surface.BASE, 7, cuts::add);
                        assertEquals(1, cuts.size());
                        var cut = cuts.getFirst();
                        for (double u : new double[]{cut.left(), cut.right()}) {
                            double y = pos.getY() + ramp.height(.5 + u);
                            assertEquals(y, ceiling ? cut.topAt(u) : cut.bottomAt(u), EPS);
                            assertEquals(Cleats.HEIGHT, cut.topAt(u) - cut.bottomAt(u), EPS);
                        }
                        assertEquals(-2 / hypot(1, rise), cut.velocityU(), EPS);
                        assertEquals(-2 * rise / hypot(1, rise), cut.velocityV(), EPS);
                    }
                }
            }
        }
    }
}
