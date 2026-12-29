package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.PlatformBox;
import dev.marulabs.potsledge.PlatformEdit;
import dev.marulabs.potsledge.PlatformEntity;
import dev.marulabs.potsledge.SteepStairsBlock;
import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.Comparator;

public final class CourseBlockGameTest implements FabricGameTest {
    @GameTest(template = EMPTY_STRUCTURE)
    public void flowingWaterDoesNotReplaceThePlatform(GameTestHelper helper) {
        var source = new BlockPos(2, 2, 2);
        var target = source.east();
        helper.setBlock(target, CourseBlocks.PLATFORM);
        helper.setBlock(source.below(), Blocks.STONE);
        helper.setBlock(source, Blocks.WATER);
        helper.runAfterDelay(10, () -> {
            helper.assertBlockPresent(Blocks.WATER, source.west());
            helper.assertBlockPresent(CourseBlocks.PLATFORM, target);
            helper.succeed();
        });
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyEmptyHandedBuildersCanChangeTheIncline(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.EAST, pos, false);
        var player = TestPlayers.spawn(helper);
        player.setPos(Vec3.atCenterOf(pos.east(2)));
        for (var block : new Block[]{CourseBlocks.PLATFORM, CourseBlocks.STEEP_STAIRS}) {
            var state = block.defaultBlockState();
            level.setBlockAndUpdate(pos, state);
            player.setGameMode(GameType.SURVIVAL);
            helper.assertValueEqual(state.useWithoutItem(level, player, hit), InteractionResult.PASS, "survival");
            player.setGameMode(GameType.CREATIVE);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            helper.assertValueEqual(state.useWithoutItem(level, player, hit), InteractionResult.PASS, "held item");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            helper.assertValueEqual(level.getBlockState(pos), state, "unauthorized interaction");
        }
        for (int run : new int[]{1, 2, 3}) {
            level.getBlockState(pos)
                 .useWithoutItem(level, player, hit);
            helper.assertValueEqual(level.getBlockState(pos)
                                         .getValue(SteepStairsBlock.RUN),
                                    run,
                                    "incline");
        }
        for (var location : new Vec3[]{Vec3.atBottomCenterOf(pos), Vec3.atCenterOf(pos.east(12))}) {
            player.setPos(location);
            level.getBlockState(pos)
                 .useWithoutItem(level, player, hit);
            helper.assertValueEqual(level.getBlockState(pos)
                                         .getValue(SteepStairsBlock.RUN),
                                    3,
                                    "unsafe edit");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyBuildersInReachCanChangeThePlatform(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 2, 3));
        level.setBlockAndUpdate(pos, CourseBlocks.PLATFORM.defaultBlockState());
        var platform = (PlatformEntity) level.getBlockEntity(pos);
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        var pixel = new PlatformBox(200, 255, 200, 25, 25, 25);
        var edit = new PlatformEdit(pos, pixel);
        player.setPos(Vec3.atCenterOf(pos.east(12)));
        edit.apply(player);
        helper.assertValueEqual(platform.box(), PlatformBox.DEFAULT, "remote edit");
        player.setPos(Vec3.atCenterOf(pos.east(2)));
        for (var mode : new GameType[]{GameType.SPECTATOR, GameType.ADVENTURE, GameType.SURVIVAL}) {
            player.setGameMode(mode);
            edit.apply(player);
            helper.assertValueEqual(platform.box(), PlatformBox.DEFAULT, "edit by " + mode);
        }
        player.setGameMode(GameType.CREATIVE);
        new PlatformEdit(pos, new PlatformBox(1, 0, 0, 400, 10, 10)).apply(player);
        helper.assertValueEqual(platform.box(), PlatformBox.DEFAULT, "outside the cell");
        player.setPos(Vec3.atBottomCenterOf(pos));
        edit.apply(player);
        helper.assertValueEqual(platform.box(), PlatformBox.DEFAULT, "expansion into player");
        player.setPos(Vec3.atCenterOf(pos.east(2)));
        level.setBlockAndUpdate(pos.above(), Blocks.TORCH.defaultBlockState());
        helper.assertTrue(level.getBlockState(pos.above())
                               .canSurvive(level, pos.above()),
                          "supported torch");
        edit.apply(player);
        helper.assertValueEqual(platform.box(), pixel, "valid creative edit");
        helper.assertTrue(level.isEmptyBlock(pos.above()), "torch lost support when platform shrank");
        var state = level.getBlockState(pos);
        var box = state.getCollisionShape(level, pos)
                       .bounds();
        helper.assertTrue(box.getXsize() == .0625 && box.getZsize() == .0625 && box.maxY == .7, "live collision");
        var copy = new PlatformEntity(pos, state);
        var tag = platform.getUpdateTag(level.registryAccess());
        copy.loadWithComponents(tag, level.registryAccess());
        helper.assertValueEqual(copy.box(), pixel, "client update tag");
        tag.putIntArray("Box", new int[]{0, 0, 0, -4, 4, 4});
        copy.loadWithComponents(tag, level.registryAccess());
        helper.assertValueEqual(copy.box(), PlatformBox.DEFAULT, "corrupt NBT");
        var pot = new PotPhysicsState(pos.getX() + .53, pos.getY() + .78, pos.getZ() + .53, 0);
        pot.vv = -HammerPhysics.MAX_POT_SPEED;
        var terrain = new ArrayList<CollisionWorld.Box>();
        LevelCollisionAdapter.sliceBlock(level,
                                         CollisionContext.empty(),
                                         pos,
                                         state,
                                         pot.plane,
                                         pot.originX,
                                         pot.originZ,
                                         Surface.BASE,
                                         (whole, cut) -> terrain.add(cut));
        HammerPhysics.substep(pot, terrain, 0, 0, PhysicsParams.DEFAULT);
        helper.assertTrue(Math.abs(pot.v - pos.getY() - .7) < 1e-8, "full-speed fall through a pixel");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void eachInclineHasThreeSeparateHookableTreads(GameTestHelper helper) {
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        for (var direction : Direction.Plane.HORIZONTAL) {
            for (int run = 1; run <= 3; run++) {
                var state = CourseBlocks.STEEP_STAIRS.defaultBlockState()
                                                     .setValue(HorizontalDirectionalBlock.FACING, direction)
                                                     .setValue(SteepStairsBlock.RUN, run);
                var treads = state.getCollisionShape(helper.getLevel(), pos)
                                  .toAabbs()
                                  .stream()
                                  .sorted(Comparator.comparingDouble(b -> b.minY))
                                  .toList();
                helper.assertValueEqual(treads.size(), 3, "tread count");
                double yaw = Math.toDegrees(Math.atan2(direction.getStepZ(), direction.getStepX()));
                var terrain = new ArrayList<CollisionWorld.Box>();
                LevelCollisionAdapter.sliceBlock(helper.getLevel(),
                                                 CollisionContext.empty(),
                                                 pos,
                                                 state,
                                                 new PlaneBasis(yaw),
                                                 pos.getX() + .5,
                                                 pos.getZ() + .5,
                                                 Surface.BASE,
                                                 (whole, cut) -> terrain.add(cut));
                for (int i = 1; i < treads.size(); i++) {
                    var previous = treads.get(i - 1);
                    var next = treads.get(i);
                    helper.assertTrue(next.minY - previous.maxY > 2 * PotPhysicsState.HEAD, "space to hook");
                    var delta = next.getCenter()
                                    .subtract(previous.getCenter());
                    helper.assertTrue(delta.dot(Vec3.atLowerCornerOf(direction.getNormal())) == run / 8.0, "tread run");
                    double top = pos.getY() + previous.maxY;
                    var pot = new PotPhysicsState(pos.getX() + .5,
                                                  top + PotPhysicsState.HEAD + .05 - PotPhysicsState.SHOULDER,
                                                  pos.getZ() + .5,
                                                  yaw);
                    pot.u = (i - 2) * run / 8.0 - 1.4;
                    pot.setHeadOffset(1.4, 0);
                    pot.aim(1.4, 0);
                    pot.vv = -24;
                    var hit = HammerPhysics.substep(pot, terrain, 0, 0, PhysicsParams.DEFAULT);
                    helper.assertTrue(hit.speed() > 20 && Math.abs(pot.headV() - PotPhysicsState.HEAD - top) < 1e-7,
                                      "hammer must catch each tread from the gap");
                }
            }
        }
        helper.succeed();
    }
}
