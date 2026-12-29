package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.PotSledge;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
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
