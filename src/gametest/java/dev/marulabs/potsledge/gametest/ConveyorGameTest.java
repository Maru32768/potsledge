package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.RampBlock;
import dev.marulabs.potsledge.physics.CollisionWorld.Belt;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.List;

import static dev.marulabs.potsledge.ConveyorBlock.*;
import static java.lang.Math.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

public final class ConveyorGameTest implements FabricGameTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;
    private static final Surface RUBBER = new Surface(.6, 12);

    static void use(ServerPlayer player, BlockPos pos, boolean reverse) {
        player.setShiftKeyDown(reverse);
        var level = player.serverLevel();
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        level.getBlockState(pos)
             .useWithoutItem(level, player, hit);
        player.setShiftKeyDown(false);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void horizontalAndWallBeltsAreConfiguredByCreativeBuildersOnly(GameTestHelper helper) {
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        var level = player.serverLevel();
        var pos = helper.absolutePos(new BlockPos(3, 2, 3));
        player.setPos(Vec3.atCenterOf(pos.south(2)));
        player.setYRot(-90);
        for (var block : List.of(CourseBlocks.CONVEYOR, CourseBlocks.WALL_CONVEYOR)) {
            var face = block.wall() ? Direction.SOUTH : Direction.UP;
            var support = pos.relative(face.getOpposite());
            level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            var hit = new BlockHitResult(Vec3.atCenterOf(support)
                                             .relative(face, .5),
                                         face,
                                         support,
                                         false);
            var item = new ItemStack(block);
            player.setItemInHand(InteractionHand.MAIN_HAND, item);
            helper.assertTrue(item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit))
                                  .consumesAction(),
                              "placement");
            var placed = level.getBlockState(pos);
            helper.assertValueEqual(placed.getValue(HORIZONTAL_FACING),
                                    block.wall() ? face : Direction.EAST,
                                    "wrong orientation");
            var outline = placed.getShape(level, pos);
            var collision = placed.getCollisionShape(level, pos);
            helper.assertValueEqual(outline.bounds(), collision.bounds(), "outline");
            var size = block.wall() ? collision.bounds()
                                               .getZsize()
                    : collision.bounds()
                               .getYsize();
            helper.assertValueEqual(size, THICKNESS, "thickness");
            use(player, pos, false);
            helper.assertValueEqual(placed, level.getBlockState(pos), "changed with item in hand");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            helper.assertValueEqual(speed(placed), 2, "default");
            for (int next : new int[]{3, 4, 1, 2}) {
                use(player, pos, false);
                helper.assertValueEqual(speed(level.getBlockState(pos)), next, "cycle");
            }
            use(player, pos, true);
            helper.assertValueEqual(speed(level.getBlockState(pos)), -2, "reverse");
            player.setGameMode(GameType.SURVIVAL);
            use(player, pos, false);
            use(player, pos, true);
            helper.assertValueEqual(speed(level.getBlockState(pos)), -2, "unprivileged edit");
            player.setGameMode(GameType.CREATIVE);
            level.removeBlock(pos, false);
            level.removeBlock(support, false);
        }
        helper.succeed();
    }

    private static List<Box> slice(GameTestHelper helper, BlockState state, double angle) {
        var pos = helper.absolutePos(new BlockPos(3, 2, 3));
        var result = new ArrayList<Box>();
        var grip = LevelCollisionAdapter.surfaceOf(state.getBlock(),
                                                   P,
                                                   Surface.slipperyFallback(P, Surface.DEFAULTS),
                                                   Surface.DEFAULTS);
        helper.assertValueEqual(grip, RUBBER, "belt material");
        LevelCollisionAdapter.sliceBlock(helper.getLevel(),
                                         CollisionContext.empty(),
                                         pos,
                                         state,
                                         new PlaneBasis(angle),
                                         pos.getX() + .5,
                                         pos.getZ() + .5,
                                         grip,
                                         (whole, cut) -> result.add(cut));
        return result;
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theCutProjectsTravelAndKeepsEndCapsStationary(GameTestHelper helper) {
        for (var block : List.of(CourseBlocks.CONVEYOR, CourseBlocks.WALL_CONVEYOR)) {
            for (var state : block.getStateDefinition()
                                  .getPossibleStates()) {
                var facing = state.getValue(HORIZONTAL_FACING);
                for (var mirror : Mirror.values()) {
                    helper.assertValueEqual(state.mirror(mirror),
                                            state.setValue(HORIZONTAL_FACING, mirror.mirror(facing)),
                                            "mirrored belt");
                }
                for (var rotation : Rotation.values()) {
                    helper.assertValueEqual(state.rotate(rotation),
                                            state.setValue(HORIZONTAL_FACING, rotation.rotate(facing)),
                                            "rotated belt");
                }
                var angle = toDegrees(atan2(facing.getStepZ(), facing.getStepX()));
                for (int yaw : new int[]{0, 60, 85, 90, 120, 180}) {
                    var pieces = slice(helper, state, angle + yaw);
                    helper.assertValueEqual(pieces.size(), 1, "unexpected subdivision");
                    Belt belt = pieces.getFirst()
                                      .belt();
                    if (yaw == 90 || (block.wall() && yaw == 85)) {
                        helper.assertTrue(belt == null, "end cap moved " + yaw + " " + state);
                    } else if (block.wall()) {
                        helper.assertValueEqual(belt.face(),
                                                yaw < 90 ? Belt.Face.RIGHT : Belt.Face.LEFT,
                                                "wall normal");
                        helper.assertValueEqual(belt.speed(), (double) speed(state), "vertical velocity");
                    } else {
                        helper.assertValueEqual(belt.face(), Belt.Face.TOP, "horizontal belt");
                        helper.assertTrue(abs(belt.speed() - speed(state) * cos(toRadians(yaw))) < 1e-10,
                                          "projected speed " + state);
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void conveyorRampSpeedIsTheDotProductWithTheCutTangent(GameTestHelper helper) {
        for (var ramp : CourseBlocks.CONVEYOR_RAMPS.values()) {
            double grade = ramp.grade().rise;
            for (var state : ramp.getStateDefinition()
                                 .getPossibleStates()) {
                var profile = ramp.profile(state);
                var facing = profile.facing();
                var direction = toDegrees(atan2(facing.getStepZ(), facing.getStepX()));
                var velocity = new Vec3(facing.getStepX(), grade, facing.getStepZ()).normalize()
                                                                                    .scale(speed(state));
                var face = profile.ceiling() ? Belt.Face.BOTTOM : Belt.Face.TOP;
                for (int yaw : new int[]{0, 30, 55, 90, 120, 180}) {
                    double angle = direction + yaw;
                    var cuts = slice(helper, state, angle);
                    int surfaces = 0;
                    for (var cut : cuts) {
                        var belt = cut.belt();
                        if (!cut.inclined()) {
                            helper.assertTrue(belt == null, "flat cap or transverse cut has traction " + state);
                            continue;
                        }
                        surfaces++;
                        var tangent = new Vec3(cos(toRadians(angle)),
                                               profile.ceiling() ? cut.lowerGrade() : cut.upperGrade(),
                                               sin(toRadians(angle))).normalize();
                        helper.assertValueEqual(belt.face(), face, "wrong side of belt");
                        helper.assertTrue(abs(velocity.dot(tangent) - belt.speed()) < 1e-9,
                                          "wrong projected speed " + state + " yaw=" + yaw);
                        helper.assertValueEqual(belt.tangent(1, 0), 0.0, "vertical side should not drive");
                        helper.assertValueEqual(belt.tangent(0, profile.ceiling() ? 1 : -1),
                                                0.0,
                                                "back should not drive");
                    }
                    if (yaw == 0 || yaw == 180) {
                        helper.assertValueEqual(surfaces, 1, "missing belt section");
                    } else if (yaw == 90) {
                        helper.assertValueEqual(surfaces, 0, "sideways incline");
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theTwoHalvesOfASteepBeltStayInStep(GameTestHelper helper) {
        var block = CourseBlocks.CONVEYOR_RAMPS.get(RampBlock.Grade.DOUBLE);
        var lower = helper.absolutePos(new BlockPos(3, 2, 3));
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        player.setPos(Vec3.atCenterOf(lower.south(2)));
        var level = helper.getLevel();
        player.setYRot(-90);
        for (boolean ceiling : new boolean[]{true, false}) {
            var first = ceiling ? lower.above() : lower;
            helper.assertTrue(RampGameTest.place(player, block, first, ceiling ? Direction.DOWN : Direction.UP),
                              "placement");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            use(player, lower.above(), true);
            helper.assertValueEqual(speed(level.getBlockState(lower)), -2, "bottom did not reverse");
            use(player, lower, false);
            helper.assertValueEqual(speed(level.getBlockState(lower.above())), -3, "top did not accelerate");
            helper.assertValueEqual(block.section(level.getBlockState(lower)), 0, "bottom changed shape");
            helper.assertValueEqual(block.section(level.getBlockState(lower.above())), 1, "top changed shape");
            level.removeBlock(first, false);
            helper.assertTrue(level.getBlockState(ceiling ? lower : lower.above())
                                   .isAir(),
                              "orphaned belt");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyTheClickedHalfOfASteepBeltNeedsToBeWithinReach(GameTestHelper helper) {
        var block = CourseBlocks.CONVEYOR_RAMPS.get(RampBlock.Grade.DOUBLE);
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        var level = player.serverLevel();
        var pos = helper.absolutePos(new BlockPos(3, 2, 3));
        player.setPos(Vec3.atCenterOf(pos.south(2)));
        helper.assertTrue(RampGameTest.place(player, block, pos, Direction.UP), "placement");
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
        var state = level.getBlockState(pos);
        player.setGameMode(GameType.SURVIVAL);
        for (var item : List.of(new ItemStack(Blocks.STONE), ItemStack.EMPTY)) {
            player.setItemInHand(InteractionHand.MAIN_HAND, item);
            helper.assertValueEqual(state.useWithoutItem(level, player, hit), InteractionResult.PASS, "item fallback");
            helper.assertValueEqual(state, level.getBlockState(pos), "unprivileged edit");
        }
        player.setGameMode(GameType.CREATIVE);
        player.setPos(pos.getX() + .5,
                      pos.getY() + .25 - player.blockInteractionRange() - player.getEyeHeight(),
                      pos.getZ() + .5);
        helper.assertTrue(player.canInteractWithBlock(pos, 0) && !player.canInteractWithBlock(pos.above(), 0),
                          "reach boundary");
        use(player, pos, true);
        helper.assertValueEqual(speed(level.getBlockState(pos)), -2, "bottom was not updated");
        helper.assertValueEqual(speed(level.getBlockState(pos.above())), -2, "upper half was not updated");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aBeltCarriesTheRiderAcrossEveryInclinedJoin(GameTestHelper helper) {
        var level = helper.getLevel();
        var base = helper.absolutePos(new BlockPos(1, 1, 3));
        var player = TestPlayers.spawn(helper);
        for (var ramp : CourseBlocks.CONVEYOR_RAMPS.values()) {
            var grade = ramp.grade();
            boolean tall = grade == RampBlock.Grade.DOUBLE;
            for (int sign : new int[]{1, -1}) {
                var state = ramp.defaultBlockState()
                                .setValue(HORIZONTAL_FACING, Direction.EAST)
                                .setValue(REVERSED, sign < 0);
                var blocks = new ArrayList<BlockPos>();
                for (int i = 0; i < 3; i++) {
                    var pos = base.offset(i, (int) (grade.rise * i), 0);
                    level.setBlockAndUpdate(pos, ramp.withSection(state, tall ? 0 : i % grade.sections));
                    blocks.add(pos);
                    if (tall) {
                        level.setBlockAndUpdate(pos.above(), ramp.withSection(state, 1));
                        blocks.add(pos.above());
                    }
                }
                double dx = sign > 0 ? .2 : 1.7;
                var pot = helper.spawn(PotSledge.POT,
                                       new Vec3(1 + dx, 1 + grade.rise * (dx + PotPhysicsState.WIDTH / 2), 3.5));
                helper.assertTrue(player.startRiding(pot, true), "mount " + grade);
                int generation = pot.generation();
                var pose = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), 0);
                pose.setHeadOffset(-1, .95);
                pose.aim(-1, .95);
                var drive = new PotDrive(pose);
                var adapter = new LevelCollisionAdapter(level, pot, P, Surface.DEFAULTS);
                var events = new PotDrive.Events() {
                    @Override
                    public void onSyncTick(State synced) {
                        pot.accept(player, generation, synced);
                        pot.tick();
                        helper.assertValueEqual(pot.generation(), generation, "rejected " + grade + " sign=" + sign);
                        double height = base.getY()
                                + grade.rise * (pot.getX() - base.getX() + PotPhysicsState.WIDTH / 2);
                        helper.assertTrue(abs(pot.getY() - height) < 1e-6, "left the slope " + grade);
                    }
                };
                for (int i = 0; i < 13; i++) {
                    drive.advance(.05, true, 0, adapter.forFrame(), P, events);
                }
                helper.assertTrue(sign * pose.u * hypot(1, grade.rise) > .95,
                                  "failed to ride " + grade + " sign=" + sign);
                helper.assertTrue(abs(sign * pose.vu * hypot(1, grade.rise) - 2) < 1e-6, "lost speed " + grade);
                player.stopRiding();
                pot.discard();
                for (var pos : blocks) {
                    level.removeBlock(pos, false);
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void existingPotPacketsCarryABeltRideAcrossTileBoundaries(GameTestHelper helper) {
        var level = helper.getLevel();
        var base = helper.absolutePos(new BlockPos(1, 2, 3));
        var belt = CourseBlocks.CONVEYOR.defaultBlockState()
                                        .setValue(HORIZONTAL_FACING, Direction.EAST);
        for (int i = 0; i < 5; i++) {
            level.setBlockAndUpdate(base.east(i), belt);
        }
        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(2, 2 + THICKNESS, 3.5));
        helper.assertTrue(player.startRiding(pot, true), "mount");
        int generation = pot.generation();
        double x = pot.getX(), y = pot.getY();
        var pose = new PotPhysicsState(x, y, pot.getZ(), 0);
        pose.setHeadOffset(0, 1.25);
        pose.aim(0, 1.25);
        var drive = new PotDrive(pose);
        var adapter = new LevelCollisionAdapter(level, pot, P, Surface.DEFAULTS);
        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State state) {
                pot.accept(player, generation, state);
                pot.tick();
                helper.assertValueEqual(pot.generation(), generation, "ride rejected");
                helper.assertValueEqual(pot.getX(), state.x(), "position drift");
                helper.assertValueEqual(pot.getY(), y, "lifted off a horizontal belt");
            }
        };
        for (int i = 0; i < 20; i++) {
            drive.advance(.05, true, 0, adapter.forFrame(), P, events);
        }
        helper.assertTrue(pot.getX() > x + 1.9 && pot.getX() < x + 2,
                          "expected finite acceleration " + (pot.getX() - x));
        helper.assertTrue(abs(pose.vu - 2) < 1e-7, "lost speed at the seam");
        helper.succeed();
    }
}
