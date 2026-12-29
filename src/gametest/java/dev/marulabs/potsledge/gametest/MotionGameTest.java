package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.ConveyorBlock;
import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.CourseMotion;
import dev.marulabs.potsledge.CourseMotion.Cleats;
import dev.marulabs.potsledge.CourseMotion.Travel;
import dev.marulabs.potsledge.CourseMotionEntity;
import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.MotionEdit;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.RampBlock;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static java.lang.Math.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

public final class MotionGameTest implements FabricGameTest {
    private static final PhysicsParams P = PhysicsParams.DEFAULT;

    private static CourseMotionEntity motion(GameTestHelper helper, BlockPos pos) {
        return (CourseMotionEntity) helper.getLevel()
                                          .getBlockEntity(pos);
    }

    private static ServerPlayer builder(GameTestHelper helper, BlockPos pos) {
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        player.setPos(Vec3.atCenterOf(pos.south(2)));
        return player;
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theServerChecksModeReachBoundsAndBlockTypeBeforeSaving(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 2, 3));
        var player = builder(helper, pos);
        level.setBlockAndUpdate(pos, CourseBlocks.MOVING_PLATFORM.defaultBlockState());
        level.setBlockAndUpdate(pos.east(), CourseBlocks.CLEATED_CONVEYOR.defaultBlockState());
        for (var target : List.of(pos, pos.east())) {
            boolean platform = pos.equals(target);
            var entity = motion(helper, target);
            var previous = entity.motion();
            var initialTick = entity.startTick();
            var edit = new MotionEdit(target, platform ? new Travel(231, 83) : new Cleats(37));
            player.setPos(Vec3.atCenterOf(pos.east(12)));
            edit.apply(player);
            helper.assertValueEqual(entity.motion(), previous, "out of reach");
            player.setPos(Vec3.atCenterOf(pos.south(2)));
            for (var mode : List.of(GameType.SURVIVAL, GameType.ADVENTURE, GameType.SPECTATOR)) {
                player.setGameMode(mode);
                edit.apply(player);
                helper.assertValueEqual(entity.motion(), previous, "unauthorized mode " + mode);
            }
            player.setGameMode(GameType.CREATIVE);
            var invalid = platform
                    ? List.<CourseMotion>of(new Cleats(33),
                                            new Travel(0, 60),
                                            new Travel(401, 60),
                                            new Travel(100, 19),
                                            new Travel(100, 1201))
                    : List.<CourseMotion>of(new Travel(75, 99), new Cleats(-1), new Cleats(19), new Cleats(1601));
            for (var value : invalid) {
                new MotionEdit(target, value).apply(player);
                helper.assertValueEqual(entity.motion(), previous, "invalid motion " + value);
                helper.assertValueEqual(entity.startTick(), initialTick, "invalid edit restarted the deck");
            }
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
            try {
                MotionEdit.CODEC.encode(buffer, edit);
                var decoded = MotionEdit.CODEC.decode(buffer);
                helper.assertValueEqual(decoded, edit, "editor payload");
                helper.assertValueEqual(buffer.readableBytes(), 0, "trailing bytes");
                decoded.apply(player);
            } finally {
                buffer.release();
            }
            helper.assertValueEqual(entity.motion(), edit.motion(), "valid edit");
            if (platform) {
                helper.assertValueEqual(entity.startTick(), level.getGameTime(), "server epoch");
            }
            var copy = new CourseMotionEntity(target, level.getBlockState(target));
            for (var tag : List.of(entity.getUpdateTag(level.registryAccess()),
                                   entity.saveWithFullMetadata(level.registryAccess()))) {
                copy.loadWithComponents(tag, level.registryAccess());
                helper.assertValueEqual(copy.motion(), entity.motion(), "saved settings");
                helper.assertValueEqual(copy.startTick(), entity.startTick(), "saved epoch");
                tag.putInt(platform ? "Period" : "Spacing", -30);
                copy.loadWithComponents(tag, level.registryAccess());
                helper.assertValueEqual(copy.motion(), previous, "invalid NBT");
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void thePlacementFaceSelectsTheTravelAxisAndTheServerStartsTheClock(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(3, 3, 3));
        var player = builder(helper, pos);
        for (var face : Direction.values()) {
            helper.assertTrue(RampGameTest.place(player, CourseBlocks.MOVING_PLATFORM, pos, face), "place " + face);
            var state = level.getBlockState(pos);
            helper.assertValueEqual(state.getValue(AXIS), face.getAxis(), "travel axis");
            helper.assertValueEqual(motion(helper, pos).startTick(), level.getGameTime(), "placement epoch");
            helper.assertValueEqual(state.getCollisionShape(level, pos)
                                         .bounds().maxY,
                                    .6875,
                                    "deck at rest");
            level.removeBlock(pos, false);
            level.removeBlock(pos.relative(face.getOpposite()), false);
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void steepCleatsShareSpacingAndSurviveSpeedAndDirectionEdits(GameTestHelper helper) {
        var level = helper.getLevel();
        var lower = helper.absolutePos(new BlockPos(3, 2, 3));
        var player = builder(helper, lower);
        var block = CourseBlocks.CLEATED_RAMPS.get(RampBlock.Grade.DOUBLE);
        for (var face : List.of(Direction.UP, Direction.DOWN)) {
            var first = face == Direction.UP ? lower : lower.above();
            helper.assertTrue(RampGameTest.place(player, block, first, face), "steep belt");
            var settings = new Cleats(83);
            new MotionEdit(lower.above(), settings).apply(player);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            ConveyorGameTest.use(player, lower, false);
            helper.assertValueEqual(ConveyorBlock.speed(level.getBlockState(lower)), 2, "stick changed speed");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            ConveyorGameTest.use(player, lower, true);
            ConveyorGameTest.use(player, lower.above(), false);
            for (var pos : List.of(lower, lower.above())) {
                helper.assertValueEqual(motion(helper, pos).motion(), settings, "two halves disagree");
                helper.assertValueEqual(ConveyorBlock.speed(level.getBlockState(pos)), -3, "speed");
            }
            level.removeBlock(first, false);
            helper.assertTrue(motion(helper, lower) == null && motion(helper, lower.above()) == null,
                              "orphaned motion");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void copyingAnEditedSteepBeltRestoresBothHalves(GameTestHelper helper) {
        var level = helper.getLevel();
        var lower = helper.absolutePos(new BlockPos(3, 2, 3));
        var player = builder(helper, lower);
        var block = CourseBlocks.CLEATED_RAMPS.get(RampBlock.Grade.DOUBLE);
        for (var face : List.of(Direction.UP, Direction.DOWN)) {
            var first = face == Direction.UP ? lower : lower.above();
            helper.assertTrue(RampGameTest.place(player, block, first, face), "original belt");
            var spacing = new Cleats(37);
            new MotionEdit(first, spacing).apply(player);
            var copy = new ItemStack(block);
            motion(helper, first).saveToItem(copy, level.registryAccess());
            level.removeBlock(first, false);
            helper.assertTrue(RampGameTest.place(player, copy, first, face), "copied belt");
            helper.assertValueEqual(motion(helper, first).motion(), spacing, "item lost spacing");
            helper.assertValueEqual(motion(helper, first.relative(face)).motion(), spacing, "partner lost spacing");
            level.removeBlock(first, false);
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aDeckCanCrossThePlayPlaneFromOutsideTheBlockScan(GameTestHelper helper) {
        var level = helper.getLevel();
        var base = helper.absolutePos(new BlockPos(3, 2, 1));
        var player = builder(helper, base);
        var state = CourseBlocks.MOVING_PLATFORM.defaultBlockState()
                                                .setValue(AXIS, Direction.Axis.Z);
        level.setBlockAndUpdate(base, state);
        new MotionEdit(base, new Travel(400, 100)).apply(player);
        var pot = helper.spawn(PotSledge.POT, new Vec3(3.5, 2.6875, 5.5));
        var pose = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), 0);
        var adapter = new LevelCollisionAdapter(level, pot, P, Surface.DEFAULTS);
        var frame = adapter.forFrame(50);
        for (int elapsed : new int[]{0, 25, 50}) {
            frame.beginStep((50 - elapsed) / 20.0);
            var decks = frame.slice(pose)
                             .stream()
                             .filter(box -> box.block() == Block.getId(state))
                             .toList();
            helper.assertValueEqual(decks.size(), elapsed == 25 ? 1 : 0, "deck count at " + elapsed);
            if (!decks.isEmpty()) {
                var cut = decks.getFirst();
                helper.assertValueEqual(cut.top(), pot.getY(), "deck height");
                helper.assertTrue(cut.velocityU() == 0, "crossing propelled the pot");
                helper.assertValueEqual(cut.right() - cut.left(), 1.0, "deck width");
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aRisingWallCleatCatchesTheHeadWithoutTouchingTheWall(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 3, 3));
        var state = CourseBlocks.CLEATED_WALL_CONVEYOR.defaultBlockState()
                                                      .setValue(HORIZONTAL_FACING, Direction.EAST)
                                                      .setValue(ConveyorBlock.SPEED, 4);
        level.setBlockAndUpdate(pos, state);
        new MotionEdit(pos, new Cleats(100)).apply(builder(helper, pos));
        var pot = helper.spawn(PotSledge.POT, new Vec3(3.85, 3.5625 + HEAD + .004 - SHOULDER, 3.5));
        var pose = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), 0);
        pose.setHeadOffset(-1.4, 0);
        pose.aim(-1.4, 0);
        var adapter = new LevelCollisionAdapter(level, pot, P, Surface.DEFAULTS);
        var frame = adapter.forFrame(floorMod(-level.getGameTime(), 5) + 2.5);
        var terrain = frame.slice(pose);
        var cleat = terrain.stream()
                           .filter(box -> box.velocityV() > 0)
                           .findFirst()
                           .orElseThrow();
        helper.assertValueEqual(cleat.top(), pos.getY() + .5625, "world phase");
        helper.assertTrue(pose.headU() - HEAD > cleat.right() - Cleats.HEIGHT, "head reached the casing");
        var impact = HammerPhysics.substep(pose, terrain, 0, 0, P);
        helper.assertValueEqual(impact.strikeBlock(), Block.getId(state), "missed the moving tooth");
        helper.assertTrue(impact.speed() > 3.9 && pose.headV() >= cleat.top() + HEAD + .01, "moving support");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theServerAcceptsAWholeLiftCycleWithAnOutOfPhaseDeck(GameTestHelper helper) {
        ride(helper, Direction.Axis.Y);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theDeckCarriesThePotInBothHorizontalDirections(GameTestHelper helper) {
        ride(helper, Direction.Axis.X);
        helper.succeed();
    }

    private static void ride(GameTestHelper helper, Direction.Axis axis) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(3, 3, 3));
        level.setBlockAndUpdate(origin,
                                CourseBlocks.MOVING_PLATFORM.defaultBlockState()
                                                            .setValue(AXIS, axis));
        var player = builder(helper, origin);
        new MotionEdit(origin, Travel.DEFAULT).apply(player);
        var pot = helper.spawn(PotSledge.POT, new Vec3(3.5, 3.6875, 3.5));
        helper.assertTrue(player.startRiding(pot, true), "mount");
        int generation = pot.generation();
        double x = pot.getX(), y = pot.getY();
        var pose = new PotPhysicsState(x, y, pot.getZ(), 0);
        pose.setHeadOffset(0, 1.25);
        pose.aim(0, 1.25);
        pose.vu = axis == Direction.Axis.X ? 2 * PI / 5 : 0;
        var drive = new PotDrive(pose);
        var adapter = new LevelCollisionAdapter(level, pot, P, Surface.DEFAULTS);
        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State state) {
                pot.accept(player, generation, state);
                pot.tick();
                helper.assertValueEqual(pot.generation(), generation, "valid ride rejected");
                helper.assertValueEqual(pot.getX(), state.x(), "horizontal drift");
                helper.assertValueEqual(pot.getY(), state.y(), "vertical drift");
            }
        };
        for (int tick = 1; tick <= 100; tick++) {
            drive.advance(.05, true, 0, adapter.forFrame(tick), P, events);
            double offset = sin(2 * PI * tick / 100);
            double dx = pot.getX() - x - (axis == Direction.Axis.X ? offset : 0);
            double dy = pot.getY() - y - (axis == Direction.Axis.Y ? offset : 0);
            helper.assertTrue(abs(dx) < .005 && abs(dy) < .005, "lost deck at tick " + tick + " by " + dx + "," + dy);
        }
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyMotionWithinReachCanExtendTheMovementBudget(GameTestHelper helper) {
        var level = helper.getLevel();
        var base = helper.absolutePos(new BlockPos(3, 2, 3));
        var player = builder(helper, base);
        var pot = helper.spawn(PotSledge.POT, new Vec3(.3, 2.6875, 3.5));
        helper.assertTrue(player.startRiding(pot, true), "mount");
        var step = new State(pot.getX() + PacketValidation.MAX_STEP_DIST
                + .2, pot.getY(), pot.getZ(), 0, 0, 1, 1, 0, 0, 0);
        for (var pos : List.of(base.north(2), base)) {
            level.setBlockAndUpdate(pos,
                                    CourseBlocks.MOVING_PLATFORM.defaultBlockState()
                                                                .setValue(AXIS, Direction.Axis.X));
            new MotionEdit(pos, new Travel(400, 20)).apply(player);
            int generation = pot.generation();
            pot.accept(player, generation, step);
            pot.tick();
            helper.assertValueEqual(pot.generation() == generation, pos.equals(base), "travel allowance for " + pos);
        }
        helper.assertValueEqual(pot.getX(), step.x(), "movement near deck");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aMovingDeckNeverExcusesPassingThroughAWallOrTheBeltShell(GameTestHelper helper) {
        var level = helper.getLevel();
        var base = helper.absolutePos(new BlockPos(3, 2, 3));
        var player = builder(helper, base);
        level.setBlockAndUpdate(base, CourseBlocks.MOVING_PLATFORM.defaultBlockState());
        new MotionEdit(base, Travel.DEFAULT).apply(player);
        var pot = helper.spawn(PotSledge.POT, new Vec3(1.5, 2.25, 3.5));
        helper.assertTrue(player.startRiding(pot, true), "mount");
        double start = pot.getX();
        var step = new State(start + 4, pot.getY(), pot.getZ(), 0, 0, 1, 1, 0, 0, 0);
        for (var wall : List.of(Blocks.STONE.defaultBlockState(),
                                CourseBlocks.CLEATED_WALL_CONVEYOR.defaultBlockState()
                                                                  .setValue(HORIZONTAL_FACING, Direction.EAST),
                                Blocks.AIR.defaultBlockState())) {
            level.setBlockAndUpdate(base.east(), wall);
            int generation = pot.generation();
            pot.accept(player, generation, step);
            pot.tick();
            helper.assertValueEqual(pot.generation() == generation, wall.isAir(), "static validation " + wall);
            helper.assertValueEqual(pot.getX(), wall.isAir() ? step.x() : start, "crossing " + wall);
        }
        helper.succeed();
    }
}
