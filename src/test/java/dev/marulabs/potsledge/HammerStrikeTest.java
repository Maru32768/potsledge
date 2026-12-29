package dev.marulabs.potsledge;

import dev.marulabs.potsledge.PotStateSyncC2SPayload.Layout;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static dev.marulabs.potsledge.TestBlocks.blocks;
import static org.junit.jupiter.api.Assertions.*;

class HammerStrikeTest {
    private static final PlaneBasis EAST = new PlaneBasis(0);
    private static final AABB BLOCK = new AABB(0, 0, 0, 1, 1, 1);

    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aRampReceivesHammerStrikesBetweenTheInscribedSteps() {
        var pos = new BlockPos(-4, 31, 8);
        for (var grade : RampBlock.Grade.values()) {
            for (int part = 0; part < grade.sections; part++) {
                for (boolean ceiling : new boolean[]{false, true}) {
                    var ramp = new RampProfile(Direction.EAST,
                                               ceiling,
                                               grade == RampBlock.Grade.DOUBLE ? -part : grade.rise * part,
                                               grade.rise);
                    int sign = ceiling ? -1 : 1;
                    for (int i = 1; i < 64; i++) {
                        double q = ramp.start() + (ramp.end() - ramp.start()) * i / 64;
                        var head = new Vec3(pos.getX() + q - sign * PotPhysicsState.HEAD,
                                            pos.getY() + ramp.height(q) + sign * PotPhysicsState.HEAD,
                                            pos.getZ() + .5);
                        assertNotNull(HammerStrike.rampContact(ramp, pos, EAST, head), () -> ramp + " at " + q);
                        assertNull(HammerStrike.rampContact(ramp, pos, EAST, head.add(0, sign * .10, 0)));
                    }
                }
            }
        }
    }

    @Test
    void realLeverContactsDistinguishTheTipAndBothEdgesOfTheBase() {
        var pos = new BlockPos(-8, 12, 4);
        for (var state : Blocks.LEVER.getStateDefinition()
                                     .getPossibleStates()) {
            var mount = state.getValue(BlockStateProperties.ATTACH_FACE);
            var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            var outward = switch (mount) {
                case FLOOR -> Direction.UP;
                case CEILING -> Direction.DOWN;
                case WALL -> facing;
            };
            var off = mount == AttachFace.WALL ? Direction.UP : facing.getOpposite();
            var lean = state.getValue(BlockStateProperties.POWERED) ? off.getOpposite() : off;
            var support = Vec3.atCenterOf(pos)
                              .relative(outward, -.5);
            var tip = support.relative(outward, .47);
            var level = blocks(Map.of(pos,
                                      state,
                                      pos.relative(outward.getOpposite()),
                                      Blocks.STONE.defaultBlockState()));
            var plane = facing.getAxis() == Direction.Axis.X ? EAST : new PlaneBasis(90);
            double reach = 11 * Math.sqrt(.5) / 16 + PotPhysicsState.HEAD;
            var end = tip.relative(lean, reach);
            var handleBoxes = LeverCollision.handle(state);
            checkLeverContact(level, pos, state, plane, end, lean, handleBoxes, true);

            var side = facing.getClockWise();
            var across = side.getAxis() == Direction.Axis.X ? EAST : new PlaneBasis(90);
            for (var edge : new Direction[]{side, side.getOpposite()}) {
                var handle = tip.relative(lean, .42)
                                .relative(edge, 1.0 / 16 + PotPhysicsState.HEAD);
                var base = support.relative(outward, .17)
                                  .relative(lean, -.2)
                                  .relative(edge, 3.0 / 16 + PotPhysicsState.HEAD);
                checkLeverContact(level, pos, state, across, handle, edge, handleBoxes, false);
                checkLeverContact(level, pos, state, across, base, edge, List.of(LeverCollision.base(state)), false);
            }
            var front = support.relative(lean, .42)
                               .relative(outward, 1.0 / 16 + reach);
            checkLeverContact(level, pos, state, plane, front, outward, handleBoxes, false);
        }
    }

    private static void checkLeverContact(BlockGetter level,
                                          BlockPos pos,
                                          BlockState state,
                                          PlaneBasis plane,
                                          Vec3 head,
                                          Direction face,
                                          List<AABB> expectedPart,
                                          boolean flips) {
        var hit = HammerStrike.find(level, p -> true, CollisionContext.empty(), plane, head, Block.getId(state));
        String at = state + " from " + face + " at " + head;
        assertNotNull(hit, at);
        assertEquals(pos, hit.pos(), at);
        assertEquals(state, hit.block(), at);
        assertEquals(face, hit.face(), at);
        assertTrue(expectedPart.contains(hit.localBox()), at);
        assertEquals(flips, hit.canFlipLever(), at);
    }

    @Test
    void strikeOriginTracksBothComponentsOfAnObliqueLeanAtTheImpactSubstep() {
        var strike = new Strike(0, 0, 0, 30, HammerPhysics.STEPS / 4);
        var end = new State(12, 6, -2, 30, 0, 1, 1, 0, 10, 0, 1, 0, -.4f, strike);
        var origin = HammerStrike.origin(new Vec3(8, 2, -6), .4f, end, 1.62);
        double side = PotPhysicsState.SHOULDER * Math.sin(.2);
        assertEquals(9 + side * Math.sqrt(3) / 2, origin.shoulder().x, 1e-7);
        assertEquals(3 + PotPhysicsState.SHOULDER, origin.shoulder().y, 1e-7);
        assertEquals(-5 + side / 2, origin.shoulder().z, 1e-7);
        var head = origin.shoulder()
                         .add(Math.sqrt(3), 0, 1);
        assertTrue(HammerStrike.reachable(origin.shoulder(),
                                          new PlaneBasis(30),
                                          new Strike(head.x, head.y, head.z, 30, 4)));
    }

    @Test
    void reachIncludesTheShaftAndPlaneTolerancesButExcludesTheBlockRangeLimit() {
        double near = PotPhysicsState.MIN - .15;
        double far = PotPhysicsState.MAX + .15;
        assertTrue(reachable(near, 0, 0, 1));
        assertFalse(reachable(Math.nextDown(near), 0, 0, 1));
        assertTrue(reachable(far, 0, 0, 1));
        assertFalse(reachable(Math.nextUp(far), 0, 0, 1));
        assertTrue(reachable(1, 0, .15, 1));
        assertFalse(reachable(1, 0, Math.nextUp(.15), 1));
        var origin = new HammerStrike.Origin(Vec3.ZERO, Vec3.ZERO);
        var block = new BlockPos(3, 4, 0);
        assertFalse(origin.inRange(block, 5));
        assertTrue(origin.inRange(block, Math.nextUp(5.0)));
    }

    @Test
    void aFlushSlabCanReceiveTheHitEvenWhenItsOtherFaceIsInset() {
        var full = Blocks.STONE.defaultBlockState();
        var slab = Blocks.STONE_SLAB.defaultBlockState();
        for (boolean top : new boolean[]{false, true}) {
            var half = slab.setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
            var level = blocks(Map.of(BlockPos.ZERO, full, BlockPos.ZERO.south(), half));
            var head = new Vec3(.5, top ? 1 + PotPhysicsState.HEAD : -PotPhysicsState.HEAD, 1.35);
            var hit = HammerStrike.find(level, p -> true, CollisionContext.empty(), EAST, head, Block.getId(full));
            assertNotNull(hit);
            assertEquals(half, hit.block());
            assertEquals(top ? Direction.UP : Direction.DOWN, hit.face());
        }
    }

    @Test
    void onlyTheNewLayoutCanDeliverAStrike() {
        var strike = new Strike(1.86, 1.5, .5, 5, 4);
        var state = new State(.5, 0, .5, 0, 0, 1, 1, 0, 15, 0, 42, 7, .2f, strike);
        assertNull(roundTrip(Layout.PLAIN, state, 54).strike());
        assertNull(roundTrip(Layout.EFFECTS, state, 59).strike());
        assertNull(roundTrip(Layout.TILT, state, 63).strike());
        assertEquals(state, roundTrip(Layout.STRIKE, state, 93));
        var idle = new State(.5, 0, .5, 0, 0, 1, 1, 0, 0, 0);
        assertEquals(idle, roundTrip(Layout.STRIKE, idle, 64));
    }

    private State roundTrip(Layout layout, State state, int size) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            layout.codec.encode(buffer, new PotStateSyncC2SPayload(1, 2, state, layout));
            assertEquals(size, buffer.readableBytes());
            var result = layout.codec.decode(buffer);
            assertFalse(buffer.isReadable());
            return result.state();
        } finally {
            buffer.release();
        }
    }

    @Test
    void strikeKeepsTheHeadAtImpactEvenAfterThePotMoves() {
        var state = new PotPhysicsState(5, 6, 7, 90);
        state.tilt = Math.PI / 6;
        state.u = 2;
        state.setHeadOffset(1, -.5);
        var hit = Strike.at(state, 3);
        state.u += 1;
        state.angle = 0;
        assertEquals(5, hit.x(), 1e-8);
        assertEquals(6.56, hit.y(), 1e-8);
        assertEquals(10.53, hit.z(), 1e-8);
        assertEquals(3, hit.step());
    }

    @Test
    void rejectsImpossibleStrikesBeforeLookingUpBlocks() {
        assertTrue(reachable(2.37, 0, 0, HammerPhysics.STEPS));
        assertTrue(reachable(0, -.89, 0, 1));
        assertFalse(reachable(1, 0, 0, 0));
        assertFalse(reachable(1, 0, 0, HammerPhysics.STEPS + 1));
        assertFalse(reachable(Double.NaN, 0, 0, 1));
        assertFalse(reachable(1, Double.POSITIVE_INFINITY, 0, 1));
        assertFalse(reachable(0, 0, 0, 1));
        assertFalse(reachable(3, 0, 0, 1));
        assertFalse(reachable(1, 0, .5, 1));
    }

    private boolean reachable(double x, double y, double z, int step) {
        return HammerStrike.reachable(Vec3.ZERO, EAST, new Strike(x, y, z, 0, step));
    }

    @Test
    void turningAfterAStrikePreservesThePlaneThatHitTheBlock() {
        var pose = new PotPhysicsState(0, 0, 0, 0);
        pose.length = 2;
        Strike hit = Strike.at(pose, 1);
        pose.rotateDegrees(5.625);
        var end = new State(0, 0, 0, (float) pose.plane.yawDeg(), 0, 2, 2, 0, 10, 0);
        Vec3 pivot = new Vec3(0, PotPhysicsState.SHOULDER, 0);
        assertTrue(hit.matchesPose(0, end));
        assertTrue(HammerStrike.reachable(pivot, new PlaneBasis(hit.yaw()), hit));
        assertFalse(HammerStrike.reachable(pivot, pose.plane, hit));
        assertFalse(new Strike(2, 1.06, 0, 90, 1).matchesPose(0, end));
        assertFalse(new Strike(2, 1.06, 0, Float.NaN, 1).matchesPose(0, end));
    }

    @Test
    void lastStepMustAgreeWithTheSyncedHead() {
        var pose = new PotPhysicsState(4, 2, -1, -65);
        pose.tilt = .5;
        pose.angle = .3;
        pose.length = 1.7;
        var end = new State(4, 2, -1, -65, .3f, 1.7f, 0, 0, 10, 0, 1, 0, .5f);
        assertTrue(Strike.at(pose, HammerPhysics.STEPS)
                         .matchesPose(-65, end));
        pose.angle -= Math.PI;
        assertFalse(Strike.at(pose, HammerPhysics.STEPS)
                          .matchesPose(-65, end));
    }

    @Test
    void headMustTouchTheSurfaceInThePhysicsPlane() {
        assertEquals(Direction.WEST, HammerStrike.contact(EAST, new Vec3(-.14, .5, .5), BLOCK));
        assertEquals(Direction.UP, HammerStrike.contact(EAST, new Vec3(.5, 1.14, .5), BLOCK));
        assertEquals(Direction.DOWN, HammerStrike.contact(EAST, new Vec3(.5, -.14, .5), BLOCK));
        assertEquals(Direction.SOUTH, HammerStrike.contact(new PlaneBasis(90), new Vec3(.5, .5, 1.14), BLOCK));
        assertNull(HammerStrike.contact(EAST, new Vec3(-.34, .5, .5), BLOCK));
        assertNull(HammerStrike.contact(EAST, new Vec3(.5, .5, .5), BLOCK));
        assertNull(HammerStrike.contact(EAST, new Vec3(-.14, .5, 1.4), BLOCK));
        assertNull(HammerStrike.contact(EAST, new Vec3(-.14, 1.3, .5), BLOCK));
    }

    @Test
    void obliqueSwingUsesTheSameSliceAsTheSolver() {
        var plane = new PlaneBasis(30);
        double u = (-PotPhysicsState.WIDTH / 2) / plane.ux() + PotPhysicsState.WIDTH / 2 - PotPhysicsState.HEAD;
        Vec3 head = new Vec3(u * plane.ux(), .5, .5 + u * plane.uz());
        assertEquals(Direction.WEST, HammerStrike.contact(plane, head, BLOCK));
    }

    // On this plane only a corner of the widened block is in the hammer's way, which the solver meets as one line.
    @Test
    void cornerSliverIsStruckOnTheFaceTowardsTheHead() {
        var plane = new PlaneBasis(45);
        Vec3 sliver = new Vec3(-.2875, .5, 1.2875);
        Vec3 reach = new Vec3(plane.ux(), 0, plane.uz()).scale(PotPhysicsState.HEAD);
        assertEquals(Direction.WEST, HammerStrike.contact(plane, sliver.subtract(reach), BLOCK));
        assertEquals(Direction.SOUTH, HammerStrike.contact(plane, sliver.add(reach), BLOCK));
        assertNull(HammerStrike.contact(plane, sliver, BLOCK));
    }

    @Test
    void thinBlockIsStruckOnEitherFace() {
        var pane = new AABB(.4375, 0, 0, .5625, 1, 1);
        assertEquals(Direction.WEST, HammerStrike.contact(EAST, new Vec3(.4375 - .14, .5, .5), pane));
        assertEquals(Direction.EAST, HammerStrike.contact(EAST, new Vec3(.5625 + .14, .5, .5), pane));
        assertEquals(Direction.UP, HammerStrike.contact(EAST, new Vec3(.5, 1.14, .5), pane));
        assertNull(HammerStrike.contact(EAST, new Vec3(.5, .5, .5), pane));
    }

    @Test
    void targetOutputScalesFromAQuietStrikeToFullVolume() {
        assertEquals(1, HammerStrike.power(PotEntity.STRIKE));
        assertEquals(8, HammerStrike.power(22));
        assertEquals(15, HammerStrike.power(40));
        assertEquals(15, HammerStrike.power(160));
    }

    @Test
    void woodenButtonRequiresADirectFrontHit() {
        checkButtonFaces(Blocks.OAK_BUTTON.defaultBlockState());
    }

    @Test
    void stoneButtonsRequireADirectFrontHit() {
        checkButtonFaces(Blocks.STONE_BUTTON.defaultBlockState());
        checkButtonFaces(Blocks.POLISHED_BLACKSTONE_BUTTON.defaultBlockState());
    }

    @Test
    void aVerticalBlowCannotPushAWallLeverPastItsStop() {
        var wall = Blocks.LEVER.defaultBlockState()
                               .setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL)
                               .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        for (boolean lowered : new boolean[]{false, true}) {
            var lever = wall.setValue(BlockStateProperties.POWERED, lowered);
            var level = blocks(Map.of(BlockPos.ZERO, lever));
            for (boolean fromAbove : new boolean[]{false, true}) {
                double surface = .5 + (lowered ? -1 : 1) * (lowered == fromAbove ? 4 : 11) * Math.sqrt(.5) / 16;
                var head = new Vec3(.47, surface + (fromAbove ? PotPhysicsState.HEAD : -PotPhysicsState.HEAD), .5);
                var hit = HammerStrike.find(level,
                                            pos -> true,
                                            CollisionContext.empty(),
                                            EAST,
                                            head,
                                            Block.getId(lever));
                assertEquals(fromAbove ? Direction.UP : Direction.DOWN, hit.face());
                assertEquals(lowered != fromAbove, hit.canFlipLever());
            }
        }
    }

    @Test
    void everyLeverStateFaceAndPartFollowsTheSwitchingMatrix() {
        var states = Blocks.LEVER.getStateDefinition()
                                 .getPossibleStates();
        assertEquals(24, states.size());
        for (var state : states) {
            var mount = state.getValue(BlockStateProperties.ATTACH_FACE);
            var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            var off = mount == AttachFace.WALL ? Direction.UP : facing.getOpposite();
            var expectedLean = state.getValue(BlockStateProperties.POWERED) ? off.getOpposite() : off;
            var base = LeverCollision.base(state);
            var handle = LeverCollision.handle(state);
            var all = LeverCollision.boxes(state);
            assertEquals(1 + handle.size(), all.size(), state.toString());
            assertTrue(all.contains(base), state.toString());
            assertFalse(handle.contains(base), state.toString());
            assertFalse(LeverCollision.isHandle(state, base), state.toString());
            assertFalse(LeverCollision.isHandle(state, BLOCK), state.toString());
            for (var face : Direction.values()) {
                assertFalse(new HammerStrike(BlockPos.ZERO, state, face, base).canFlipLever(),
                            () -> state + " base hit from " + face);
                assertFalse(new HammerStrike(BlockPos.ZERO, state, face, BLOCK).canFlipLever(),
                            () -> state + " unknown box hit from " + face);
                for (var segment : handle) {
                    assertTrue(all.contains(segment), state.toString());
                    assertEquals(face == expectedLean,
                                 new HammerStrike(BlockPos.ZERO, state, face, segment).canFlipLever(),
                                 () -> state + " handle hit from " + face);
                }
            }
        }
    }

    @Test
    void perpendicularBlowsCannotSwitchALeverInAnyMounting() {
        for (var state : Blocks.LEVER.getStateDefinition()
                                     .getPossibleStates()) {
            var axis = state.getValue(BlockStateProperties.ATTACH_FACE) == AttachFace.WALL ? Direction.Axis.Y
                    : state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                           .getAxis();
            for (var face : Direction.values()) {
                if (face.getAxis() != axis) {
                    assertFalse(LeverCollision.canFlipFrom(state, face), () -> state + " hit from " + face);
                }
            }
        }
    }

    @Test
    void aSideBlowStillHitsTheWallLeverHandleOrBaseWithoutSwitchingIt() {
        var lever = Blocks.LEVER.defaultBlockState()
                                .setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL)
                                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        for (boolean powered : new boolean[]{false, true}) {
            var state = lever.setValue(BlockStateProperties.POWERED, powered);
            var wall = Blocks.STONE.defaultBlockState();
            var level = blocks(Map.of(BlockPos.ZERO, state, BlockPos.ZERO.west(), wall));
            int id = Block.getId(state);
            var context = CollisionContext.empty();
            var tip = new Vec3(.549 + PotPhysicsState.HEAD, powered ? .1 : .9, .5);
            var hit = HammerStrike.find(level, pos -> true, context, EAST, tip, id);
            assertEquals(BlockPos.ZERO, hit.pos());
            assertEquals(state, hit.block());
            assertEquals(Direction.EAST, hit.face());
            assertFalse(hit.canFlipLever());
            var other = new Vec3(tip.x, 1 - tip.y, tip.z);
            assertNull(HammerStrike.find(level, pos -> true, context, EAST, other, id));
            var base = new Vec3(2.98 / 16 + PotPhysicsState.HEAD, powered ? .7 : .3, .5);
            var baseHit = HammerStrike.find(level, pos -> true, context, EAST, base, id);
            assertEquals(new HammerStrike(BlockPos.ZERO, state, Direction.EAST, LeverCollision.base(state)), baseHit);
            assertFalse(baseHit.canFlipLever());
            assertNull(HammerStrike.find(level, pos -> true, context, EAST, tip, Block.getId(wall)));
        }
    }

    @Test
    void strikingTheBaseFromTheSwitchingSideNeverMovesTheHandle() {
        var pos = new BlockPos(3, -7, 11);
        for (var state : Blocks.LEVER.getStateDefinition()
                                     .getPossibleStates()) {
            var mount = state.getValue(BlockStateProperties.ATTACH_FACE);
            var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            var across = facing.getClockWise();
            boolean wall = mount == AttachFace.WALL;
            var off = wall ? Direction.UP : facing.getOpposite();
            var side = state.getValue(BlockStateProperties.POWERED) ? off.getOpposite() : off;
            var support = switch (mount) {
                case WALL -> facing.getOpposite();
                case FLOOR -> Direction.DOWN;
                case CEILING -> Direction.UP;
            };
            var head = Vec3.atCenterOf(pos)
                           .relative(support, .33)
                           .relative(across, wall ? .28 : .45)
                           .relative(side, .25 + PotPhysicsState.HEAD);
            var plane = (wall ? across : facing).getAxis() == Direction.Axis.X ? EAST : new PlaneBasis(90);
            var hit = HammerStrike.find(blocks(Map.of(pos, state)),
                                        p -> true,
                                        CollisionContext.empty(),
                                        plane,
                                        head,
                                        Block.getId(state));
            assertNotNull(hit, state.toString());
            assertEquals(side, hit.face(), state.toString());
            assertEquals(LeverCollision.base(state), hit.localBox(), state.toString());
            assertTrue(LeverCollision.canFlipFrom(state, side), state.toString());
            assertFalse(hit.canFlipLever(), state.toString());
        }
    }

    @Test
    void floorAndCeilingLeversOnlyMoveWhenPushedAwayFromTheirCurrentStop() {
        for (var state : Blocks.LEVER.getStateDefinition()
                                     .getPossibleStates()) {
            var mount = state.getValue(BlockStateProperties.ATTACH_FACE);
            if (mount == AttachFace.WALL) {
                continue;
            }
            var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            var lean = state.getValue(BlockStateProperties.POWERED) ? facing : facing.getOpposite();
            var plane = facing.getAxis() == Direction.Axis.X ? EAST : new PlaneBasis(90);
            var centre = new Vec3(.5, mount == AttachFace.FLOOR ? .47 : .53, .5);
            var level = blocks(Map.of(BlockPos.ZERO, state));
            var outer = centre.relative(lean, .486 + PotPhysicsState.HEAD);
            var inner = centre.relative(lean, .177 - PotPhysicsState.HEAD);
            var tip = HammerStrike.find(level, pos -> true, CollisionContext.empty(), plane, outer, Block.getId(state));
            var back = HammerStrike.find(level,
                                         pos -> true,
                                         CollisionContext.empty(),
                                         plane,
                                         inner,
                                         Block.getId(state));
            assertEquals(lean, tip.face(), state.toString());
            assertTrue(tip.canFlipLever(), state.toString());
            assertEquals(lean.getOpposite(), back.face(), state.toString());
            assertFalse(back.canFlipLever(), state.toString());
        }
    }

    @Test
    void verticalBlowsStillHitFloorAndCeilingHandlesWithoutSwitchingThem() {
        for (var face : new AttachFace[]{AttachFace.FLOOR, AttachFace.CEILING}) {
            for (boolean powered : new boolean[]{false, true}) {
                var state = Blocks.LEVER.defaultBlockState()
                                        .setValue(BlockStateProperties.ATTACH_FACE, face)
                                        .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                                        .setValue(BlockStateProperties.POWERED, powered);
                var level = blocks(Map.of(BlockPos.ZERO, state));
                var tip = new Vec3(powered ? .9 : .1, face == AttachFace.FLOOR ? .689 : .311, .5);
                var hit = HammerStrike.find(level,
                                            pos -> true,
                                            CollisionContext.empty(),
                                            EAST,
                                            tip,
                                            Block.getId(state));
                assertEquals(face == AttachFace.FLOOR ? Direction.UP : Direction.DOWN, hit.face());
                assertFalse(hit.canFlipLever());
                assertNull(HammerStrike.find(level,
                                             pos -> true,
                                             CollisionContext.empty(),
                                             EAST,
                                             new Vec3(1 - tip.x, tip.y, .5),
                                             Block.getId(state)));
            }
        }
    }

    private void checkButtonFaces(BlockState initial) {
        var pos = new BlockPos(-8, 12, 4);
        var stone = Blocks.STONE.defaultBlockState();
        for (var state : initial.getBlock()
                                .getStateDefinition()
                                .getPossibleStates()) {
            var face = switch (state.getValue(BlockStateProperties.ATTACH_FACE)) {
                case FLOOR -> Direction.UP;
                case CEILING -> Direction.DOWN;
                case WALL -> state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            };
            var level = blocks(Map.of(pos, state, pos.relative(face.getOpposite()), stone));
            var plane = face.getAxis() == Direction.Axis.Z ? new PlaneBasis(90) : EAST;
            boolean pressed = state.getValue(BlockStateProperties.POWERED);
            double thickness = pressed ? 1.0 / 16 : 2.0 / 16;
            var support = Vec3.atCenterOf(pos)
                              .relative(face.getOpposite(), .5);
            var head = support.relative(face, thickness + PotPhysicsState.HEAD);
            int id = Block.getId(state);
            var context = CollisionContext.empty();
            var hit = HammerStrike.find(level, p -> true, context, plane, head, id);
            assertNotNull(hit, state.toString());
            assertEquals(pos, hit.pos());
            assertEquals(face, hit.face());
            assertEquals(!pressed, hit.canPressButton(head), state.toString());
            assertTrue(state.getCollisionShape(level, pos)
                            .isEmpty());
            var shape = hit.localBox();
            var axis = face.getAxis();
            assertEquals(thickness, shape.max(axis) - shape.min(axis), 1e-8);
            var oldHead = support.relative(face, PotPhysicsState.HEAD);
            var backing = HammerStrike.find(level, p -> true, context, plane, oldHead, Block.getId(stone));
            assertFalse(backing.canPressButton(oldHead));
            assertNull(HammerStrike.find(level, p -> true, context, plane, oldHead, id));
            var side = axis.isHorizontal() ? Direction.UP : Direction.EAST;
            var edge = oldHead.relative(side, shape.max(side.getAxis()) - .5 + PotPhysicsState.HEAD);
            var sideHit = HammerStrike.find(level, p -> true, context, plane, edge, id);
            assertEquals(side, sideHit.face(), state.toString());
            assertFalse(sideHit.canPressButton(edge));
            assertNull(HammerStrike.find(level, p -> true, context, plane, head.relative(side, .45), id));
            var miss = head.relative(plane == EAST ? Direction.SOUTH : Direction.EAST, .45);
            assertFalse(hit.canPressButton(miss));
        }
    }

    @Test
    void cannotPressAButtonThroughItsSupport() {
        BlockGetter wall = blocks(Map.of(BlockPos.ZERO, Blocks.STONE.defaultBlockState()));
        Vec3 shoulder = new Vec3(-1.1, .5, .5);
        assertTrue(HammerStrike.unobstructed(wall, shoulder, new Vec3(-.14, .5, .5), CollisionContext.empty()));
        assertFalse(HammerStrike.unobstructed(wall, shoulder, new Vec3(1.14, .5, .5), CollisionContext.empty()));
    }

    @Test
    void measuresRiderReachAtImpactEvenIfThePotFallsFourBlocks() {
        var floor = new BlockPos(0, -61, 0);
        Vec3 start = new Vec3(.5, -54.92, .5);
        var strike = new Strike(.5, -59.86, .5, 0, 16);
        var end = new State(.5, -58.92, .5, 0, (float) -Math.PI / 2, 2, 0, -2, 20, 0, 1, 0, 0, strike);
        var origin = HammerStrike.origin(start, 0, end, 1.62);
        assertTrue(HammerStrike.reachable(origin.shoulder(), EAST, strike));
        assertTrue(origin.inRange(floor, 4.5));
        assertFalse(origin.inRange(floor, 2));
        assertFalse(origin.inRange(floor.below(3), 4.5));
    }

    @Test
    void anEarlyHitUsesNeitherTheOldNorTheFinalSeat() {
        Vec3 start = new Vec3(.5, 6, .5);
        var strike = new Strike(1.5, 6.06, .5, 0, 4);
        var end = new State(.5, 2, .5, 0, 0, 1, 1, 0, 20, 0, 1, 0, 0, strike);
        var origin = HammerStrike.origin(start, 0, end, 1.62);
        assertEquals(6.44, origin.eye().y, 1e-6);
        assertEquals(6.06, origin.shoulder().y, 1e-6);
    }

    @Test
    void aCornerHitUsesTheVerticalFaceOnAnExactTie() {
        var corner = new Vec3(-.14, -.14, .5);
        assertEquals(Direction.DOWN, HammerStrike.contact(EAST, corner, BLOCK));
        assertEquals(Direction.DOWN, HammerStrike.contact(EAST, corner.add(.001, 0, 0), BLOCK));
        assertEquals(Direction.WEST, HammerStrike.contact(EAST, corner.add(0, .001, 0), BLOCK));
    }

    @Test
    void aFastBlowAcrossAFlushSeamStillNamesABlockAtTheReportedHead() {
        var stone = Blocks.STONE.defaultBlockState();
        var target = Blocks.TARGET.defaultBlockState();
        var first = new BlockPos(1, 0, 0);
        var last = first.east();
        var level = blocks(Map.of(first, stone, last, target));
        var p = PhysicsParams.DEFAULT;
        var terrain = List.of(new Box(1, 0, 2, 1, p.stoneFriction(), p.gripSpeed(), Block.getId(stone)),
                              new Box(2, 0, 3, 1, p.stoneFriction(), p.gripSpeed(), Block.getId(target)));
        for (var order : List.of(terrain, terrain.reversed())) {
            var state = new PotPhysicsState(0, 1 + PotPhysicsState.HEAD + .012 - PotPhysicsState.SHOULDER, .5, 0);
            state.setHeadOffset(1.85, 0);
            state.aim(1.85, 0);
            state.vu = 110;
            state.vv = -5;
            var blow = HammerPhysics.substep(state, order, 0, 0, p);
            var strike = Strike.at(state, 1);
            var head = new Vec3(strike.x(), strike.y(), strike.z());
            assertTrue(blow.speed() >= PacketValidation.STRIKE_THRESHOLD, blow.toString());
            assertTrue(head.x > 2 + PotPhysicsState.HEAD + .025, head.toString());
            var hit = HammerStrike.find(level, pos -> true, CollisionContext.empty(), EAST, head, blow.strikeBlock());
            assertNotNull(hit, () -> blow + " at " + head);
            assertEquals(last, hit.pos());
            assertEquals(Direction.UP, hit.face());
            assertEquals(Block.getId(target), blow.scrapeBlock());
        }
    }

    @Test
    void aSharedEdgeKeepsTheReportedBlockWhenNeitherNeighbourIsCloser() {
        var note = Blocks.NOTE_BLOCK.defaultBlockState();
        var target = Blocks.TARGET.defaultBlockState();
        var first = BlockPos.ZERO;
        var second = first.south();
        var head = new Vec3(-.14, .5, 1);
        var context = CollisionContext.empty();
        var wall = blocks(Map.of(first, note, second, target));
        var onNote = HammerStrike.find(wall, p -> true, context, EAST, head, Block.getId(note));
        var onTarget = HammerStrike.find(wall, p -> true, context, EAST, head, Block.getId(target));
        assertEquals(first, onNote.pos());
        assertEquals(second, onTarget.pos());

        var pair = blocks(Map.of(first, target, second, target));
        var onSeam = HammerStrike.find(pair, p -> true, context, EAST, head, Block.getId(target));
        assertEquals(first, onSeam.pos());
    }

    @Test
    void picksTheNoteUnderTheHeadOnASharedFace() {
        var first = Blocks.NOTE_BLOCK.defaultBlockState();
        var second = first.setValue(NoteBlock.NOTE, 7);
        var wall = blocks(Map.of(BlockPos.ZERO, first, BlockPos.ZERO.south(), second));
        var hit = HammerStrike.find(wall,
                                    pos -> true,
                                    CollisionContext.empty(),
                                    EAST,
                                    new Vec3(-.14, .5, 1.35),
                                    Block.getId(first));
        assertEquals(BlockPos.ZERO.south(), hit.pos());
        assertEquals(second, hit.block());
    }

    @Test
    void grippierNeighbourCanConfirmTheFaceButNotAnUnrelatedBlock() {
        var wool = Blocks.WHITE_WOOL.defaultBlockState();
        var target = Blocks.TARGET.defaultBlockState();
        var wall = blocks(Map.of(BlockPos.ZERO, wool, BlockPos.ZERO.south(), target));
        var head = new Vec3(-.14, .5, 1.35);
        var context = CollisionContext.empty();
        assertEquals(target,
                     HammerStrike.find(wall, pos -> true, context, EAST, head, Block.getId(wool))
                                 .block());
        assertNull(HammerStrike.find(wall,
                                     pos -> true,
                                     context,
                                     EAST,
                                     head,
                                     Block.getId(Blocks.STONE.defaultBlockState())));
        assertNull(HammerStrike.find(wall, pos -> pos.getZ() != 0, context, EAST, head, Block.getId(wool)));
        var corner = blocks(Map.of(BlockPos.ZERO,
                                   wool,
                                   BlockPos.ZERO.west()
                                                .below()
                                                .south(),
                                   target));
        assertEquals(wool,
                     HammerStrike.find(corner, pos -> true, context, EAST, new Vec3(-.14, .14, 1.35), Block.getId(wool))
                                 .block());
    }

    @Test
    void burstStrikesApplyOutsideSoundCooldownWhileScrapesStayGated() {
        var strike = new State(0, 0, 0, 0, 0, 1, 0, 0, PotEntity.STRIKE, 0);
        var first = PotEntity.resolveHeadEffects(strike, true, 10, 0, 0);
        assertTrue(first.applyStrike());
        assertTrue(first.playHeadEffect());
        assertEquals(10, first.nextLastStrike());

        var secondSameTick = PotEntity.resolveHeadEffects(strike,
                                                          true,
                                                          10,
                                                          first.nextLastStrike(),
                                                          first.nextLastScrape());
        assertTrue(secondSameTick.applyStrike());
        assertFalse(secondSameTick.playHeadEffect());
        assertEquals(10, secondSameTick.nextLastStrike());

        var nextTick = PotEntity.resolveHeadEffects(strike,
                                                    false,
                                                    10 + PotEntity.STRIKE_GAP,
                                                    secondSameTick.nextLastStrike(),
                                                    secondSameTick.nextLastScrape());
        assertFalse(nextTick.applyStrike());
        assertTrue(nextTick.playHeadEffect());
        assertEquals(10 + PotEntity.STRIKE_GAP, nextTick.nextLastStrike());

        var scrape = new State(0, 0, 0, 0, 0, 1, 0, 0, 0, PotEntity.SCRAPE);
        var firstScrape = PotEntity.resolveHeadEffects(scrape, false, 20, nextTick.nextLastStrike(), 0);
        assertFalse(firstScrape.applyStrike());
        assertTrue(firstScrape.playHeadEffect());
        assertEquals(20, firstScrape.nextLastScrape());

        var cooledScrape = PotEntity.resolveHeadEffects(scrape,
                                                        false,
                                                        20 + PotEntity.SCRAPE_GAP - 1,
                                                        firstScrape.nextLastStrike(),
                                                        firstScrape.nextLastScrape());
        assertFalse(cooledScrape.applyStrike());
        assertFalse(cooledScrape.playHeadEffect());
        assertEquals(20, cooledScrape.nextLastScrape());
    }
}
