package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.RampBlock;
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

public final class RampGameTest implements FabricGameTest {
    private static boolean place(ServerPlayer player, Block block, BlockPos pos, Direction face) {
        return place(player, new ItemStack(block), pos, face);
    }

    private static boolean place(ServerPlayer player, ItemStack item, BlockPos pos, Direction face) {
        var support = pos.relative(face.getOpposite());
        player.serverLevel()
              .setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        var hit = new BlockHitResult(Vec3.atCenterOf(support)
                                         .relative(face, .5),
                                     face,
                                     support,
                                     false);
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        return item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit))
                   .consumesAction();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void shallowRunsLineUpAndAllowManualOffsets(GameTestHelper helper) {
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        var start = helper.absolutePos(new BlockPos(1, 2, 3));
        player.setPos(Vec3.atCenterOf(start.south(2)));
        player.setYRot(-90);
        var level = player.serverLevel();
        for (var grade : List.of(RampBlock.Grade.QUARTER, RampBlock.Grade.HALF)) {
            var block = CourseBlocks.STONE_RAMPS.get(grade);
            for (int i = 0; i < grade.sections; i++) {
                var pos = start.east(i);
                helper.assertTrue(place(player, block, pos, Direction.UP), "placement failed");
                var state = level.getBlockState(pos);
                helper.assertValueEqual(state.getValue(HORIZONTAL_FACING), Direction.EAST, "uphill direction");
                helper.assertValueEqual(state.getValue(HALF), Half.BOTTOM, "floor");
                helper.assertValueEqual(block.section(state), i, "wrong offset");
                helper.assertValueEqual(block.profile(state)
                                             .height(0),
                                        i * grade.rise,
                                        "wrong start height");
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            level.getBlockState(start)
                 .useWithoutItem(level, player, new BlockHitResult(Vec3.atCenterOf(start), Direction.UP, start, false));
            helper.assertValueEqual(block.section(level.getBlockState(start)), 1, "manual offset");
            for (int i = 0; i < grade.sections; i++) {
                level.removeBlock(start.east(i), false);
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void steepRampsRequireTwoCellsAndBreakTogether(GameTestHelper helper) {
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        var level = helper.getLevel();
        var block = CourseBlocks.ICE_RAMPS.get(RampBlock.Grade.DOUBLE);
        var lower = helper.absolutePos(new BlockPos(3, 2, 3));
        var upper = lower.above();
        player.setPos(Vec3.atCenterOf(lower.south(2)));
        player.setYRot(-90);
        for (boolean ceiling : new boolean[]{false, true}) {
            var first = ceiling ? upper : lower;
            var second = ceiling ? lower : upper;
            var face = ceiling ? Direction.DOWN : Direction.UP;
            level.setBlockAndUpdate(second, Blocks.OBSIDIAN.defaultBlockState());
            helper.assertFalse(place(player, block, first, face), "replaced occupied cell");
            helper.assertTrue(level.getBlockState(second)
                                   .is(Blocks.OBSIDIAN)
                    && level.getBlockState(first)
                            .isAir(), "partial placement");
            level.removeBlock(second, false);
            var redirected = new ItemStack(block);
            redirected.set(DataComponents.BLOCK_STATE,
                           new BlockItemStateProperties(Map.of("section", ceiling ? "0" : "1")));
            helper.assertFalse(place(player, redirected, first, face), "item changed partner position");
            helper.assertTrue(level.getBlockState(first.relative(face.getOpposite()))
                                   .is(Blocks.STONE)
                    && level.getBlockState(first)
                            .isAir()
                    && level.getBlockState(second)
                            .isAir(), "changed support or placed a partial ramp");
            helper.assertTrue(place(player, block, first, face), "clear placement failed");
            for (int i = 0; i < 2; i++) {
                var state = level.getBlockState(lower.above(i));
                helper.assertTrue(state.is(block), "missing half");
                helper.assertValueEqual(block.section(state), i, "wrong half");
                helper.assertValueEqual(state.getValue(HALF), ceiling ? Half.TOP : Half.BOTTOM, "facing");
            }
            level.destroyBlock(second, false);
            helper.assertTrue(level.getBlockState(first)
                                   .isAir(),
                              "orphaned ramp");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void everyRampSlicesItsTrueFaceAndKeepsTheBaseMaterial(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 2, 3));
        var p = PhysicsParams.DEFAULT;
        var slippery = Surface.slipperyFallback(p, Surface.DEFAULTS);
        for (boolean ice : new boolean[]{false, true}) {
            var ramps = ice ? CourseBlocks.ICE_RAMPS : CourseBlocks.STONE_RAMPS;
            var expected = LevelCollisionAdapter.surfaceOf(ice ? Blocks.ICE : Blocks.STONE,
                                                           p,
                                                           slippery,
                                                           Surface.DEFAULTS);
            for (var ramp : ramps.values()) {
                var material = LevelCollisionAdapter.surfaceOf(ramp, p, slippery, Surface.DEFAULTS);
                helper.assertValueEqual(material, expected, "ramp grip");
                for (var state : ramp.getStateDefinition()
                                     .getPossibleStates()) {
                    var profile = ramp.profile(state);
                    var dir = profile.facing();
                    var angle = Math.toDegrees(Math.atan2(dir.getStepZ(), dir.getStepX()));
                    var boxes = new ArrayList<Box>();
                    LevelCollisionAdapter.sliceBlock(level,
                                                     CollisionContext.empty(),
                                                     pos,
                                                     state,
                                                     new PlaneBasis(angle),
                                                     pos.getX() + .5,
                                                     pos.getZ() + .5,
                                                     material,
                                                     (whole, cut) -> boxes.add(cut));
                    var faces = boxes.stream()
                                     .filter(Box::inclined)
                                     .toList();
                    helper.assertValueEqual(faces.size(), 1, "missing or repeated incline " + state);
                    var slope = faces.getFirst();
                    helper.assertTrue(Math.abs((profile.ceiling() ? slope.lowerGrade() : slope.upperGrade())
                            - profile.rise()) < 1e-8, "wrong grade");
                    helper.assertValueEqual(slope.block(), Block.getId(state), "material id");
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void serverAcceptsPotDriveStandingOnStoneAndSlidingDownIce(GameTestHelper helper) {
        runDescent(helper, false, 0);
        runDescent(helper, true, 0);
        runDescent(helper, false, 25);
        runDescent(helper, true, 25);
        helper.succeed();
    }

    private static void runDescent(GameTestHelper helper, boolean ice, float yaw) {
        var level = helper.getLevel();
        var block = (ice ? CourseBlocks.ICE_RAMPS : CourseBlocks.STONE_RAMPS).get(RampBlock.Grade.HALF);
        var base = helper.absolutePos(new BlockPos(1, 1, 1));
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                var pos = base.offset(x, x / 2, z);
                level.setBlockAndUpdate(pos,
                                        block.withSection(block.defaultBlockState()
                                                               .setValue(HORIZONTAL_FACING, Direction.EAST),
                                                          x % 2));
            }
        }
        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(4.25, 1 + (3.25 + .375) * .5, 3.5));
        pot.setPlane(yaw);
        helper.assertTrue(player.startRiding(pot, true), "mount");
        double x = pot.getX(), y = pot.getY();
        int generation = pot.generation();
        var pose = new PotPhysicsState(x, y, pot.getZ(), yaw);
        pose.setHeadOffset(-1.2, .65);
        pose.aim(-1.2, .65);
        var drive = new PotDrive(pose);
        var world = new LevelCollisionAdapter(level, pot, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State synced) {
                pot.accept(player, generation, synced);
                pot.tick();
                helper.assertValueEqual(pot.generation(),
                                        generation,
                                        "rejected legitimate descent yaw=" + yaw + " ice=" + ice);
                helper.assertValueEqual(pot.getY(), synced.y(), "drift");
            }
        };
        for (int i = 0; i < 14; i++) {
            drive.advance(.05, true, 0, world.forFrame(), PhysicsParams.DEFAULT, events);
        }
        if (ice) {
            helper.assertTrue(pot.getX() < x - 1 && pot.getY() < y - .5,
                              "ice did not slide across a seam " + yaw + " x=" + pot.getX());
        } else {
            helper.assertTrue(Math.abs(pot.getX() - x) < .001 && Math.abs(pot.getY() - y) < .001 && pose.tilt < -.2,
                              "stone did not hold");
        }
        player.stopRiding();
        pot.discard();
    }
}
