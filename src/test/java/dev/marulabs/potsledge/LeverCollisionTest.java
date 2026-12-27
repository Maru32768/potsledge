package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.marulabs.potsledge.TestBlocks.blocks;
import static org.junit.jupiter.api.Assertions.*;

class LeverCollisionTest {
    private static final double TIP = .5 + 11 * Math.sqrt(.5) / 16;
    private static final Vec3 FEET = new Vec3(.47, TIP, .5);

    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static BlockState wall() {
        return Blocks.LEVER.defaultBlockState()
                           .setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL)
                           .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
    }

    private static List<Box> terrain(PotPhysicsState state, BlockState lever) {
        var terrain = new ArrayList<Box>();
        for (var pos : List.of(BlockPos.ZERO, BlockPos.ZERO.west())) {
            LevelCollisionAdapter.sliceBlock(EmptyBlockGetter.INSTANCE,
                                             CollisionContext.empty(),
                                             pos,
                                             pos.equals(BlockPos.ZERO) ? lever : Blocks.STONE.defaultBlockState(),
                                             state.plane,
                                             state.originX,
                                             state.originZ,
                                             Surface.BASE,
                                             (box, slice) -> terrain.add(slice));
        }
        return terrain;
    }

    @Test
    void handleFollowsTheModelInAllMountings() {
        for (var state : Blocks.LEVER.getStateDefinition()
                                     .getPossibleStates()) {
            var facing = Vec3.atLowerCornerOf(state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                                                   .getNormal());
            var centre = new Vec3(.5, .5, .5);
            var off = switch (state.getValue(BlockStateProperties.ATTACH_FACE)) {
                case WALL -> new Vec3(0, .42, 0);
                case FLOOR, CEILING -> facing.scale(-.42);
            };
            var tip = state.getValue(BlockStateProperties.POWERED) ? centre.subtract(off) : centre.add(off);
            var empty = state.getValue(BlockStateProperties.POWERED) ? centre.add(off) : centre.subtract(off);
            var boxes = LeverCollision.boxes(state);
            assertTrue(boxes.stream()
                            .anyMatch(box -> box.contains(tip)),
                       state.toString());
            assertTrue(boxes.stream()
                            .noneMatch(box -> box.contains(empty) || box.contains(centre)),
                       state.toString());
            assertTrue(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                            .isEmpty());
        }
    }

    @Test
    void potLandsOnTheHandleAndDropsWhenItLowers() {
        var s = new PotPhysicsState(.47, 2, .5, 0);
        s.setHeadOffset(0, 1);
        s.aim(0, 1);
        var up = terrain(s, wall());
        var down = terrain(s, wall().setValue(BlockStateProperties.POWERED, true));
        for (int i = 0; i < 320; i++) {
            HammerPhysics.substep(s, up, 0, 0, PhysicsParams.DEFAULT);
        }
        assertEquals(TIP, s.v, 1e-6);
        for (int i = 0; i < 320; i++) {
            HammerPhysics.substep(s, down, 0, 0, PhysicsParams.DEFAULT);
        }
        assertEquals(.75, s.v, 1e-6);
    }

    @Test
    void hammerCanPlantOnTheTipWhileThePotIsBesideIt() {
        var s = new PotPhysicsState(1.65, .45, .5, 0);
        s.setHeadOffset(-1.18, TIP + PotPhysicsState.HEAD - s.v - PotPhysicsState.SHOULDER);
        s.aim(s.headRelU(), s.headRelV());
        s.vv = -8;
        var impact = HammerPhysics.substep(s, terrain(s, wall()), 0, 0, PhysicsParams.DEFAULT);
        assertEquals(Block.getId(wall()), impact.strikeBlock());
        assertTrue(impact.speed() >= PotEntity.STRIKE);
        assertEquals(TIP + PotPhysicsState.HEAD, s.headV(), 1e-6);
    }

    private static BlockGetter wallLevel() {
        return blocks(Map.of(BlockPos.ZERO, wall()));
    }

    @Test
    void emptyPotCanRestOnTheSameTip() {
        var hit = SwitchSupport.below(wallLevel(), pos -> true, FEET.add(0, .2, 0), .3);
        assertEquals(TIP, hit.height(), 1e-6);
        assertTrue(hit.raisedHandle());
        assertNull(SwitchSupport.below(wallLevel(), pos -> true, FEET.add(0, .2, 0), .1));
        var base = SwitchSupport.below(wallLevel(), pos -> true, FEET.add(0, 0, .5), .3);
        assertEquals(.75, base.height(), 1e-6);
        assertFalse(base.raisedHandle());
        assertNull(SwitchSupport.below(wallLevel(), pos -> true, FEET.add(0, 0, .6), .3));
    }

    private static State pose(Vec3 p) {
        return new State(p.x, p.y, p.z, 0, 0, 1, 1, 0, 0, 0);
    }

    @Test
    void onlyAVerticalLaunchFromTheRaisedHandleCanLowerIt() {
        var takeoff = new LeverCollision.Takeoff();
        assertNull(takeoff.advance(wallLevel(), pos -> true, FEET, pose(FEET)));
        assertNull(takeoff.advance(wallLevel(), pos -> true, FEET, pose(FEET.add(0, -.3, 0))));
        assertNull(takeoff.advance(wallLevel(), pos -> true, FEET, pose(FEET.add(.4, .3, 0))));
        for (var start : List.of(FEET.add(0, .01, 0), FEET.add(0, 0, .5), new Vec3(.47, .75, 1))) {
            takeoff.reset();
            assertNull(takeoff.advance(wallLevel(), pos -> true, start, pose(start.add(0, .3, 0))));
        }
        takeoff.reset();
        var next = FEET.add(0, .06, 0);
        assertNull(takeoff.advance(wallLevel(), pos -> true, FEET, pose(next)));
        assertNull(takeoff.advance(blocks(Map.of(BlockPos.ZERO, wall().setValue(BlockStateProperties.POWERED, true))),
                                   pos -> true,
                                   next,
                                   pose(next.add(0, .3, 0))));
    }

    @Test
    void aDelayedPushOrAResetLosesTheOriginalSupport() {
        for (int ticks : new int[]{1, 4}) {
            var takeoff = new LeverCollision.Takeoff();
            var start = FEET;
            for (int i = 0; i < ticks; i++) {
                var end = start.add(0, .025, 0);
                assertNull(takeoff.advance(wallLevel(), pos -> true, start, pose(end)));
                start = end;
            }
            if (ticks == 1) {
                takeoff.reset();
            }
            assertNull(takeoff.advance(wallLevel(), pos -> true, start, pose(start.add(0, .3, 0))));
        }
    }

    @Test
    void sidewaysLaunchLimitsFollowTheLeverAcrossWorldCoordinates() {
        for (int shift : new int[]{0, -2, 16, -1_000_000, 29_999_984}) {
            var pos = new BlockPos(shift, 0, -shift);
            var level = blocks(Map.of(pos, wall()));
            var start = FEET.add(shift, 0, -shift);
            for (int sign : new int[]{-1, 1}) {
                var x = start.add(sign * .135, .25, 0);
                var z = start.add(0, .25, sign * .135);
                var diagonal = start.add(sign * .081, .25, .108);
                for (var end : List.of(x, z, diagonal)) {
                    assertNotNull(new LeverCollision.Takeoff().advance(level, p -> true, start, pose(end)),
                                  end::toString);
                }
                double out = sign * Double.POSITIVE_INFINITY;
                for (var end : List.of(new Vec3(Math.nextAfter(x.x, out), x.y, x.z),
                                       new Vec3(z.x, z.y, Math.nextAfter(z.z, out)),
                                       new Vec3(Math.nextAfter(diagonal.x, out), diagonal.y, Math.nextUp(diagonal.z)),
                                       start.add(sign * .1, .25, .1))) {
                    assertNull(new LeverCollision.Takeoff().advance(level, p -> true, start, pose(end)), end::toString);
                }
            }
        }
    }

    @Test
    void launchOnTheHorizontalLimitCountsEvenWhenTheEndIsNearZero() {
        var start = new Vec3(.15, TIP, .5);
        var end = start.add(-.135, .25, 0);
        assertNotNull(new LeverCollision.Takeoff().advance(wallLevel(), p -> true, start, pose(end)));
    }

    @Test
    void onlyRisesGreaterThanTheMotionToleranceKeepTheLaunchAlive() {
        var level = blocks(Map.of(BlockPos.ZERO.below(), wall()));
        var start = FEET.add(0, -1, 0);
        var zero = new Vec3(start.x, 0, start.z);
        for (double rise : new double[]{1e-6, Math.nextUp(1e-6)}) {
            var takeoff = new LeverCollision.Takeoff();
            assertNull(takeoff.advance(level, p -> true, start, pose(zero)));
            var next = zero.add(0, rise, 0);
            assertNull(takeoff.advance(level, p -> true, zero, pose(next)));
            var contact = takeoff.advance(level, p -> true, next, pose(next.add(0, .25, 0)));
            assertEquals(rise > 1e-6, contact != null);
        }
    }

    @Test
    void aQuarterBlockRiseFromTheActualLeverTipCountsAsTakeoff() {
        var level = wallLevel();
        var end = FEET.add(0, .25, 0);
        var shortRise = new Vec3(end.x, Math.nextDown(end.y), end.z);
        assertNull(new LeverCollision.Takeoff().advance(level, pos -> true, FEET, pose(shortRise)));
        assertNotNull(new LeverCollision.Takeoff().advance(level, pos -> true, FEET, pose(end)));
        assertNotNull(new LeverCollision.Takeoff().advance(level, pos -> true, FEET, pose(end.add(.135, 0, 0))));
    }

    @Test
    void takeoffAllowsTheMinimumRiseAndMaximumSidewaysTravelOnTheLastTick() {
        var level = wallLevel();
        for (double sideways : new double[]{.135, .135001}) {
            var takeoff = new LeverCollision.Takeoff();
            var start = FEET;
            for (int i = 0; i < 3; i++) {
                var end = start.add(0, .05, 0);
                assertNull(takeoff.advance(level, pos -> true, start, pose(end)));
                start = end;
            }
            var launch = start.add(sideways, .25, 0);
            var contact = takeoff.advance(level, pos -> true, start, pose(launch));
            assertEquals(sideways == .135, contact != null);
            assertNull(takeoff.advance(level, pos -> true, launch, pose(launch.add(0, .5, 0))));
        }
    }

    @Test
    void aPauseOrSideStepBreaksTheLaunchEvenWhenTheNextRiseIsFast() {
        var level = wallLevel();
        var first = FEET.add(0, .05, 0);
        for (var end : List.of(first, first.add(.1, .05, 0), first.add(0, -.01, 0))) {
            var takeoff = new LeverCollision.Takeoff();
            assertNull(takeoff.advance(level, pos -> true, FEET, pose(first)));
            assertNull(takeoff.advance(level, pos -> true, first, pose(end)));
            assertNull(takeoff.advance(level, pos -> true, end, pose(end.add(0, .3, 0))));
        }
    }

    @Test
    void quickPushTripsOnceButHoldingAndSlowLiftsDoNot() {
        assertEquals(1, pushes(20, 0));
        assertEquals(1, pushes(20, 13));
        assertEquals(1, pushes(80, 5));
        assertEquals(0, pushes(240, 0));
    }

    private static int pushes(int steps, int delay) {
        var s = new PotPhysicsState(FEET.x, FEET.y, FEET.z, 0);
        var boxes = terrain(s, wall());
        s.setHeadOffset(0, PotPhysicsState.HEAD - PotPhysicsState.SHOULDER);
        s.aim(s.headRelU(), s.headRelV());
        var drive = new PotDrive(s);
        var events = new PotDrive.Events() {
            final LeverCollision.Takeoff takeoff = new LeverCollision.Takeoff();
            Vec3 start = FEET;
            int pulls;

            @Override
            public void onSyncTick(State end) {
                var hit = takeoff.advance(wallLevel(), pos -> true, start, end);
                if (hit != null) {
                    assertEquals(BlockPos.ZERO, hit.pos());
                    assertNull(end.strike());
                    pulls++;
                }
                start = new Vec3(end.x(), end.y(), end.z());
            }
        };
        for (int i = -32 - delay; i < 320; i++) {
            drive.addMouse(0, i >= 0 && i < steps ? -600.0 / steps : 0);
            drive.advance(HammerPhysics.STEP_DT, true, 0, ignored -> boxes, PhysicsParams.DEFAULT, events);
        }
        return events.pulls;
    }
}
