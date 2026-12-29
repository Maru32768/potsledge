package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.CourseMotion;
import dev.marulabs.potsledge.CrumblingPlatformBlock;
import dev.marulabs.potsledge.CrumblingPlatformEntity;
import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.MotionEdit;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.RampBlock;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;
import net.minecraft.world.phys.Vec3;

public final class HammerStrikeGameTest implements FabricGameTest {
    private static PotEntity spawnRider(GameTestHelper helper, ServerPlayer player, Vec3 relPos) {
        var pot = helper.spawn(PotSledge.POT, relPos);
        pot.setNoGravity(true);
        pot.setPlane(0f);
        helper.assertTrue(player.startRiding(pot, true), "Failed to mount test player");
        return pot;
    }

    private static void sendStrike(GameTestHelper helper,
                                   PotEntity pot,
                                   ServerPlayer player,
                                   Vec3 headAbs,
                                   BlockState hitState,
                                   float impact) {
        double dx = headAbs.x - pot.getX();
        double dy = headAbs.y - (pot.getY() + PotPhysicsState.SHOULDER);
        float len = (float) Math.hypot(dx, dy);
        float ang = (float) Math.atan2(dy, dx);
        var strike = new Strike(headAbs.x, headAbs.y, headAbs.z, 0f, HammerPhysics.STEPS);
        var state = new State(pot.getX(),
                              pot.getY(),
                              pot.getZ(),
                              0f,
                              ang,
                              len,
                              (float) dx,
                              (float) dy,
                              impact,
                              0f,
                              Block.getId(hitState),
                              0f,
                              0f,
                              strike);
        helper.assertTrue(pot.getFirstPassenger() == player, "Player must be riding pot before strike");
        int genBefore = pot.generation();
        pot.accept(player, genBefore, state);
        pot.tick();
        helper.assertValueEqual(pot.generation(),
                                genBefore,
                                "Expected strike pose to be accepted by PacketValidation (len=" + len + ")");
    }

    private static void assertCollapsed(GameTestHelper helper, BlockPos target, boolean expected) {
        var pos = helper.absolutePos(target);
        var level = helper.getLevel();
        var platform = (CrumblingPlatformEntity) level.getBlockEntity(pos);
        helper.assertValueEqual(platform.collapsed(), expected, "collapse state");
        helper.assertValueEqual(level.getBlockState(pos)
                                     .getCollisionShape(level, pos)
                                     .isEmpty(),
                                expected,
                                "live collision");
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void importedPlatformCannotWaitLongerThanOneRecovery(GameTestHelper helper) {
        var target = new BlockPos(4, 2, 2);
        helper.setBlock(target, CourseBlocks.CRUMBLING_PLATFORM);
        var level = helper.getLevel();
        var platform = (CrumblingPlatformEntity) level.getBlockEntity(helper.absolutePos(target));
        var tag = platform.getUpdateTag(level.registryAccess());
        tag.putLong("RestoreAt", Long.MAX_VALUE);
        platform.loadWithComponents(tag, level.registryAccess());
        helper.runAfterDelay(59, () -> assertCollapsed(helper, target, true));
        helper.runAfterDelay(63, () -> {
            assertCollapsed(helper, target, false);
            helper.succeed();
        });
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void blockedStrikeCorrectsThePredictedHoleWithoutRejectingThePose(GameTestHelper helper) {
        var target = new BlockPos(4, 2, 2);
        var block = CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState();
        helper.setBlock(target, block);
        helper.setBlock(target.west(), Blocks.STONE);
        var session = TestPlayers.connect(helper, GameType.SURVIVAL);
        var pot = spawnRider(helper, session.player(), new Vec3(2.5, 1.44, 2.5));
        var pos = helper.absolutePos(target);
        var head = Vec3.atCenterOf(pos)
                       .add(-.5 - PotPhysicsState.HEAD, 0, 0);
        session.channel()
               .outboundMessages()
               .clear();
        sendStrike(helper, pot, session.player(), head, block, 40);
        assertCollapsed(helper, target, false);
        helper.assertTrue(session.channel()
                                 .outboundMessages()
                                 .stream()
                                 .anyMatch(message -> message instanceof ClientboundBlockEntityDataPacket packet
                                         && packet.getPos()
                                                  .equals(pos)
                                         && packet.getTag()
                                                  .getLong("RestoreAt") == 0),
                          "intact platform not sent to driver");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void platformThresholdAndOccupiedRecovery(GameTestHelper helper) {
        var target = new BlockPos(4, 2, 2);
        var block = CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState()
                                                   .setValue(CrumblingPlatformBlock.THRESHOLD, 8);
        helper.setBlock(target, block);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        var head = Vec3.atCenterOf(helper.absolutePos(target))
                       .add(-.5 - PotPhysicsState.HEAD, 0, 0);
        sendStrike(helper, pot, player, head, block, 20f);
        assertCollapsed(helper, target, false);
        sendStrike(helper, pot, player, head, block, 22f);
        assertCollapsed(helper, target, true);
        var pos = helper.absolutePos(target);
        var level = helper.getLevel();
        var gone = level.getBlockState(pos);
        helper.assertTrue(gone.getCollisionShape(level, pos)
                              .isEmpty()
                && gone.getShape(level, pos)
                       .isEmpty(), "broken platform still has a shape");
        var platform = (CrumblingPlatformEntity) level.getBlockEntity(pos);
        var copy = new CrumblingPlatformEntity(pos, gone);
        copy.loadWithComponents(platform.getUpdateTag(level.registryAccess()), level.registryAccess());
        helper.assertTrue(copy.collapsed(), "joining clients must see the hole");
        var stand = helper.spawn(EntityType.ARMOR_STAND, Vec3.atBottomCenterOf(target));
        stand.setNoGravity(true);
        helper.runAfterDelay(59, () -> assertCollapsed(helper, target, true));
        helper.runAfterDelay(62, () -> {
            assertCollapsed(helper, target, true);
            stand.discard();
        });
        helper.runAfterDelay(64, () -> {
            assertCollapsed(helper, target, false);
            helper.assertBlockProperty(target, CrumblingPlatformBlock.THRESHOLD, 8);
            helper.succeed();
        });
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aDeckAtAnotherTickCannotBlockBreakingAndEnteringTheSameCell(GameTestHelper helper) {
        var target = new BlockPos(4, 2, 2);
        var block = CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState();
        helper.setBlock(target, block);
        var player = TestPlayers.spawn(helper, GameType.CREATIVE);
        var obstacle = helper.absolutePos(target.west());
        player.setPos(Vec3.atCenterOf(obstacle.south(2)));
        var head = Vec3.atCenterOf(helper.absolutePos(target))
                       .add(-.5 - PotPhysicsState.HEAD, .09375, 0);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.53375, 2.5));
        var level = helper.getLevel();
        level.setBlockAndUpdate(obstacle,
                                CourseBlocks.CLEATED_WALL_CONVEYOR.defaultBlockState()
                                                                  .setValue(BlockStateProperties.HORIZONTAL_FACING,
                                                                            Direction.EAST));
        sendStrike(helper, pot, player, head, block, 40);
        assertCollapsed(helper, target, false);
        var deck = CourseBlocks.MOVING_PLATFORM.defaultBlockState();
        level.setBlockAndUpdate(obstacle, deck);
        new MotionEdit(obstacle, CourseMotion.Travel.DEFAULT).apply(player);
        helper.assertTrue(deck.getCollisionShape(level, obstacle)
                              .bounds()
                              .move(obstacle)
                              .contains(Vec3.atCenterOf(obstacle)
                                            .add(0, .09375, 0)),
                          "server deck across the shaft");
        var strike = new Strike(head.x, head.y, head.z, 0, 1);
        var end = pot.position()
                     .add(1.8, 0, 0);
        var state = new State(end.x, end.y, end.z, 0, 0, 1, 1, 0, 40, 0, Block.getId(block), 0, 0, strike);
        int generation = pot.generation();
        pot.accept(player, generation, state);
        pot.tick();
        helper.assertValueEqual(pot.generation(), generation, "motion blocked the strike");
        helper.assertValueEqual(pot.getX(), end.x, "motion blocked the entry");
        assertCollapsed(helper, target, true);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void onlyAValidatedBreakCanClearThePathOfThatPose(GameTestHelper helper) {
        var target = new BlockPos(4, 2, 2);
        var block = CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState()
                                                   .setValue(CrumblingPlatformBlock.THRESHOLD, 15);
        helper.setBlock(target, block);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        var head = Vec3.atCenterOf(helper.absolutePos(target))
                       .add(-.5 - PotPhysicsState.HEAD, 0, 0);
        var strike = new Strike(head.x, head.y, head.z, 0f, 1);
        helper.setBlock(target.east(), Blocks.STONE);
        for (double distance : new double[]{2.7, 4}) {
            var blocked = pot.position()
                             .add(distance, 0, 0);
            var throughStone = new State(blocked.x,
                                         blocked.y,
                                         blocked.z,
                                         0f,
                                         0f,
                                         1f,
                                         1f,
                                         0f,
                                         40f,
                                         0f,
                                         Block.getId(block),
                                         0f,
                                         0f,
                                         strike);
            int before = pot.generation();
            pot.accept(player, before, throughStone);
            pot.tick();
            helper.assertTrue(pot.generation() != before, "approved break bypassed stone at distance " + distance);
            assertCollapsed(helper, target, false);
        }
        var end = pot.position()
                     .add(1.8, 0, 0);
        for (int id : new int[]{Block.getId(Blocks.STONE.defaultBlockState()), Block.getId(block)}) {
            int generation = pot.generation();
            var state = new State(end.x, end.y, end.z, 0f, 0f, 1f, 1f, 0f, 40f, 0f, id, 0f, 0f, strike);
            pot.accept(player, generation, state);
            pot.tick();
            if (id != Block.getId(block)) {
                helper.assertTrue(pot.generation() != generation, "wrong block id bypassed path checks");
                assertCollapsed(helper, target, false);
            } else {
                helper.assertValueEqual(pot.generation(), generation, "legitimate break and entry rejected");
                assertCollapsed(helper, target, true);
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 90)
    public void lightestStrikeBreaksOnlyTheLowestThresholdAndItWaitsThreeSeconds(GameTestHelper helper) {
        var target = new BlockPos(4, 2, 2);
        var state = CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState()
                                                   .setValue(CrumblingPlatformBlock.THRESHOLD, 1);
        helper.setBlock(target, state);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        var head = Vec3.atCenterOf(helper.absolutePos(target))
                       .add(-.5 - PotPhysicsState.HEAD, 0, 0);
        sendStrike(helper, pot, player, head, state, Math.nextDown(PotEntity.STRIKE));
        assertCollapsed(helper, target, false);
        sendStrike(helper, pot, player, head, state, PotEntity.STRIKE);
        assertCollapsed(helper, target, true);
        helper.runAfterDelay(59, () -> assertCollapsed(helper, target, true));
        helper.runAfterDelay(61, () -> {
            assertCollapsed(helper, target, false);
            sendStrike(helper, pot, player, head, state, 40f);
            assertCollapsed(helper, target, true);
            helper.succeed();
        });
    }

    private static Box findBoxForBlock(GameTestHelper helper, PotEntity pot, BlockState target, boolean lowest) {
        var adapter = new LevelCollisionAdapter(helper.getLevel(), pot, PhysicsParams.DEFAULT, Surface.DEFAULTS);
        var st = new PotPhysicsState(pot.getX(), pot.getY(), pot.getZ(), 0);
        int id = Block.getId(target);
        Box best = null;
        for (var box : adapter.slice(st)) {
            if (box.block() == id
                    && (best == null || (lowest ? box.bottom() < best.bottom() : box.top() > best.top()))) {
                best = box;
            }
        }
        helper.assertTrue(best != null, "Expected collision box for " + target);
        return best;
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void woodenButtonUnpowersAfter30Ticks(GameTestHelper helper) {
        var support = new BlockPos(4, 2, 2);
        var buttonPos = new BlockPos(3, 2, 2);
        helper.setBlock(support, Blocks.STONE);
        var button = Blocks.OAK_BUTTON.defaultBlockState()
                                      .setValue(ButtonBlock.FACE, AttachFace.WALL)
                                      .setValue(ButtonBlock.FACING, Direction.WEST);
        helper.setBlock(buttonPos, button);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        var absButton = helper.absolutePos(buttonPos);
        // Unpowered west-facing wall button extends 2/16 west from support at absButton.getX() + 1.
        sendStrike(helper,
                   pot,
                   player,
                   new Vec3(absButton.getX() + 1.0 - .125 - PotPhysicsState.HEAD,
                            absButton.getY() + .5,
                            absButton.getZ() + .5),
                   button,
                   15f);
        helper.assertBlockProperty(buttonPos, ButtonBlock.POWERED, true);
        helper.runAfterDelay(29, () -> helper.assertBlockProperty(buttonPos, ButtonBlock.POWERED, true));
        helper.runAfterDelay(30, () -> {
            helper.assertBlockProperty(buttonPos, ButtonBlock.POWERED, false);
            helper.succeed();
        });
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void stoneAndBlackstoneButtonsUnpowerAfter20Ticks(GameTestHelper helper) {
        var stoneSupport = new BlockPos(4, 2, 1);
        var stoneBtnPos = new BlockPos(3, 2, 1);
        var blackSupport = new BlockPos(4, 2, 4);
        var blackBtnPos = new BlockPos(3, 2, 4);
        var stoneBtn = Blocks.STONE_BUTTON.defaultBlockState()
                                          .setValue(ButtonBlock.FACE, AttachFace.WALL)
                                          .setValue(ButtonBlock.FACING, Direction.WEST);
        var blackBtn = Blocks.POLISHED_BLACKSTONE_BUTTON.defaultBlockState()
                                                        .setValue(ButtonBlock.FACE, AttachFace.WALL)
                                                        .setValue(ButtonBlock.FACING, Direction.WEST);
        helper.setBlock(stoneSupport, Blocks.STONE);
        helper.setBlock(stoneBtnPos, stoneBtn);
        helper.setBlock(blackSupport, Blocks.STONE);
        helper.setBlock(blackBtnPos, blackBtn);

        var p1 = TestPlayers.spawn(helper);
        var pot1 = spawnRider(helper, p1, new Vec3(2.5, 1.44, 1.5));
        var abs1 = helper.absolutePos(stoneBtnPos);
        sendStrike(helper,
                   pot1,
                   p1,
                   new Vec3(abs1.getX() + 1.0 - .125 - PotPhysicsState.HEAD, abs1.getY() + .5, abs1.getZ() + .5),
                   stoneBtn,
                   15f);

        var p2 = TestPlayers.spawn(helper);
        var pot2 = spawnRider(helper, p2, new Vec3(2.5, 1.44, 4.5));
        var abs2 = helper.absolutePos(blackBtnPos);
        sendStrike(helper,
                   pot2,
                   p2,
                   new Vec3(abs2.getX() + 1.0 - .125 - PotPhysicsState.HEAD, abs2.getY() + .5, abs2.getZ() + .5),
                   blackBtn,
                   15f);

        helper.assertBlockProperty(stoneBtnPos, ButtonBlock.POWERED, true);
        helper.assertBlockProperty(blackBtnPos, ButtonBlock.POWERED, true);
        helper.runAfterDelay(19, () -> {
            helper.assertBlockProperty(stoneBtnPos, ButtonBlock.POWERED, true);
            helper.assertBlockProperty(blackBtnPos, ButtonBlock.POWERED, true);
        });
        helper.runAfterDelay(20, () -> {
            helper.assertBlockProperty(stoneBtnPos, ButtonBlock.POWERED, false);
            helper.assertBlockProperty(blackBtnPos, ButtonBlock.POWERED, false);
            helper.succeed();
        });
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void sideStrikeDoesNotPressButton(GameTestHelper helper) {
        var support = new BlockPos(4, 2, 2);
        var buttonPos = new BlockPos(3, 2, 2);
        var button = Blocks.OAK_BUTTON.defaultBlockState()
                                      .setValue(ButtonBlock.FACE, AttachFace.WALL)
                                      .setValue(ButtonBlock.FACING, Direction.WEST);
        helper.setBlock(support, Blocks.STONE);
        helper.setBlock(buttonPos, button);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.9, 2.0, 2.5));
        var absButton = helper.absolutePos(buttonPos);
        // Strike from above (UP face), not the outward WEST face; x=2.9 keeps shaft length ~1.08 (valid).
        sendStrike(helper,
                   pot,
                   player,
                   new Vec3(absButton.getX() + .94,
                            absButton.getY() + .625 + PotPhysicsState.HEAD,
                            absButton.getZ() + .5),
                   button,
                   15f);
        helper.assertBlockProperty(buttonPos, ButtonBlock.POWERED, false);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void leverHandleFlipsWithFiveTickDebounceAndBaseIgnoresHits(GameTestHelper helper) {
        var support = new BlockPos(4, 2, 2);
        var leverPos = new BlockPos(3, 2, 2);
        var leverOff = Blocks.LEVER.defaultBlockState()
                                   .setValue(LeverBlock.FACE, AttachFace.WALL)
                                   .setValue(LeverBlock.FACING, Direction.WEST)
                                   .setValue(LeverBlock.POWERED, false);
        helper.setBlock(support, Blocks.STONE);
        helper.setBlock(leverPos, leverOff);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 2.0, 2.5));
        var absLever = helper.absolutePos(leverPos);

        // Striking the base box on the west face does not flip the lever.
        sendStrike(helper,
                   pot,
                   player,
                   new Vec3(absLever.getX() + 1.0 - 2.98 / 16 - PotPhysicsState.HEAD,
                            absLever.getY() + .5,
                            absLever.getZ() + .5),
                   leverOff,
                   20f);
        helper.assertBlockProperty(leverPos, LeverBlock.POWERED, false);

        // Strike the top of the raised handle (from UP).
        Box handleOff = findBoxForBlock(helper, pot, leverOff, false);
        double tipX = pot.getX() + (handleOff.left() + handleOff.right()) * .5;
        sendStrike(helper,
                   pot,
                   player,
                   new Vec3(tipX, handleOff.top() + PotPhysicsState.HEAD, absLever.getZ() + .5),
                   leverOff,
                   20f);
        helper.assertBlockProperty(leverPos, LeverBlock.POWERED, true);

        // Rebound strike 1 tick later must be ignored by the 5-tick debounce.
        var leverOn = leverOff.setValue(LeverBlock.POWERED, true);
        helper.runAfterDelay(1, () -> {
            Box handleOn = findBoxForBlock(helper, pot, leverOn, true);
            double onX = pot.getX() + (handleOn.left() + handleOn.right()) * .5;
            sendStrike(helper,
                       pot,
                       player,
                       new Vec3(onX, handleOn.bottom() - PotPhysicsState.HEAD, absLever.getZ() + .5),
                       leverOn,
                       20f);
            helper.assertBlockProperty(leverPos, LeverBlock.POWERED, true);
        });

        // After the 5-tick scheduled debounce clears, hitting the lowered handle from DOWN toggles back off.
        helper.runAfterDelay(6, () -> {
            Box handleOn = findBoxForBlock(helper, pot, leverOn, true);
            double onX = pot.getX() + (handleOn.left() + handleOn.right()) * .5;
            sendStrike(helper,
                       pot,
                       player,
                       new Vec3(onX, handleOn.bottom() - PotPhysicsState.HEAD, absLever.getZ() + .5),
                       leverOn,
                       20f);
            helper.assertBlockProperty(leverPos, LeverBlock.POWERED, false);
            helper.succeed();
        });
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void verticalTakeoffFromWallLeverFlipsItUnlessSpectatorOrSideways(GameTestHelper helper) {
        var support = new BlockPos(4, 2, 2);
        var leverPos = new BlockPos(3, 2, 2);
        var lever = Blocks.LEVER.defaultBlockState()
                                .setValue(LeverBlock.FACE, AttachFace.WALL)
                                .setValue(LeverBlock.FACING, Direction.WEST)
                                .setValue(LeverBlock.POWERED, false);
        helper.setBlock(support, Blocks.STONE);
        helper.setBlock(leverPos, lever);
        var player = TestPlayers.spawn(helper);
        var tempPot = spawnRider(helper, player, new Vec3(3.5, 2.5, 2.5));
        double topY = findBoxForBlock(helper, tempPot, lever, false).top();
        double relY = topY - helper.absolutePos(BlockPos.ZERO)
                                   .getY();
        tempPot.discard();

        // Sideways movement should NOT flip.
        var sidePot = spawnRider(helper, player, new Vec3(3.53, relY, 2.5));
        int sideGenBefore = sidePot.generation();
        sidePot.accept(player,
                       sideGenBefore,
                       new State(sidePot.getX() + .4, sidePot.getY() + .3, sidePot.getZ(), 0, 0, 1, 1, 0, 0, 0));
        sidePot.tick();
        helper.assertValueEqual(sidePot.generation(), sideGenBefore, "Sideways takeoff pose should be accepted");
        helper.assertBlockProperty(leverPos, LeverBlock.POWERED, false);
        sidePot.discard();

        // Set SPECTATOR before mounting because setGameMode(SPECTATOR) calls stopRiding().
        player.setGameMode(GameType.SPECTATOR);
        var specPot = spawnRider(helper, player, new Vec3(3.53, relY, 2.5));
        helper.assertTrue(specPot.getFirstPassenger() == player && player.isSpectator(),
                          "Spectator player must remain mounted");
        int specGenBefore = specPot.generation();
        specPot.accept(player,
                       specGenBefore,
                       new State(specPot.getX(), specPot.getY() + .3, specPot.getZ(), 0, 0, 1, 1, 0, 0, 0));
        specPot.tick();
        helper.assertValueEqual(specPot.generation(), specGenBefore, "Spectator takeoff pose should be accepted");
        helper.assertBlockProperty(leverPos, LeverBlock.POWERED, false);
        specPot.discard();

        // Survival vertical launch flips the lever.
        player.setGameMode(GameType.SURVIVAL);
        var pot = spawnRider(helper, player, new Vec3(3.53, relY, 2.5));
        pot.accept(player, pot.generation(), new State(pot.getX(), pot.getY() + .3, pot.getZ(), 0, 0, 1, 1, 0, 0, 0));
        pot.tick();
        helper.assertBlockProperty(leverPos, LeverBlock.POWERED, true);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void targetBlockScalesPowerAndClearsAfter8Ticks(GameTestHelper helper) {
        var targetPos = new BlockPos(4, 2, 2);
        helper.setBlock(targetPos, Blocks.TARGET);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        var absTarget = helper.absolutePos(targetPos);
        var hit = new Vec3(absTarget.getX() - PotPhysicsState.HEAD, absTarget.getY() + .5, absTarget.getZ() + .5);

        sendStrike(helper, pot, player, hit, Blocks.TARGET.defaultBlockState(), PotEntity.STRIKE);
        helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 1);

        helper.runAfterDelay(8, () -> {
            helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 0);
            sendStrike(helper, pot, player, hit, Blocks.TARGET.defaultBlockState(), 40f);
            helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 15);
            helper.runAfterDelay(8, () -> {
                helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 0);
                helper.succeed();
            });
        });
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void bellRingsAndNoteBlockPreservesPitch(GameTestHelper helper) {
        var bellPos = new BlockPos(4, 2, 1);
        var notePos = new BlockPos(4, 2, 4);
        helper.setBlock(bellPos, Blocks.BELL);
        helper.setBlock(notePos,
                        Blocks.NOTE_BLOCK.defaultBlockState()
                                         .setValue(NoteBlock.NOTE, 7));

        var p1 = TestPlayers.spawn(helper);
        var pot1 = spawnRider(helper, p1, new Vec3(2.5, 1.44, 1.5));
        var absBell = helper.absolutePos(bellPos);
        sendStrike(helper,
                   pot1,
                   p1,
                   new Vec3(absBell.getX() - PotPhysicsState.HEAD, absBell.getY() + .5, absBell.getZ() + .5),
                   Blocks.BELL.defaultBlockState(),
                   20f);
        helper.assertBlockEntityData(bellPos, (BellBlockEntity bell) -> bell.shaking, () -> "Bell should shake");

        var p2 = TestPlayers.spawn(helper);
        var pot2 = spawnRider(helper, p2, new Vec3(2.5, 1.44, 4.5));
        var absNote = helper.absolutePos(notePos);
        var noteState = Blocks.NOTE_BLOCK.defaultBlockState()
                                         .setValue(NoteBlock.NOTE, 7);
        sendStrike(helper,
                   pot2,
                   p2,
                   new Vec3(absNote.getX() - PotPhysicsState.HEAD, absNote.getY() + .5, absNote.getZ() + .5),
                   noteState,
                   20f);
        helper.assertBlockProperty(notePos, NoteBlock.NOTE, 7);
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void aStrikeBetweenVanillaStepsReachesTheSculkSensor(GameTestHelper helper) {
        var target = new BlockPos(4, 2, 2);
        var sensor = new BlockPos(4, 2, 4);
        var ramp = CourseBlocks.STONE_RAMPS.get(RampBlock.Grade.FULL)
                                           .defaultBlockState()
                                           .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        helper.setBlock(target, ramp);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        helper.runAfterDelay(2, () -> {
            helper.setBlock(sensor, Blocks.SCULK_SENSOR);
            // At the midpoint the nearest vanilla step misses both head faces by 1/32.
            double q = 17.0 / 32;
            var head = Vec3.atLowerCornerOf(helper.absolutePos(target))
                           .add(q - PotPhysicsState.HEAD, q + PotPhysicsState.HEAD, .5);
            sendStrike(helper, pot, player, head, ramp, 20f);
            helper.runAfterDelay(5, () -> {
                helper.assertBlockProperty(sensor, SculkSensorBlock.PHASE, SculkSensorPhase.ACTIVE);
                helper.succeed();
            });
        });
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void sculkSensorDetectsStrike(GameTestHelper helper) {
        var stone = new BlockPos(4, 2, 2);
        var sensor = new BlockPos(4, 2, 4);
        helper.setBlock(stone, Blocks.STONE);
        var p = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, p, new Vec3(2.5, 1.44, 2.5));
        helper.runAfterDelay(2, () -> {
            helper.setBlock(sensor, Blocks.SCULK_SENSOR);
            var abs = helper.absolutePos(stone);
            sendStrike(helper,
                       pot,
                       p,
                       new Vec3(abs.getX() - PotPhysicsState.HEAD, abs.getY() + .5, abs.getZ() + .5),
                       Blocks.STONE.defaultBlockState(),
                       20f);
            helper.runAfterDelay(5, () -> {
                helper.assertBlockProperty(sensor, SculkSensorBlock.PHASE, SculkSensorPhase.ACTIVE);
                helper.succeed();
            });
        });
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void woolOccludesStrikeVibrationFromSculkSensor(GameTestHelper helper) {
        var stone = new BlockPos(4, 2, 2);
        var sensor = new BlockPos(4, 2, 6);
        helper.setBlock(stone, Blocks.STONE);
        for (int x = 2; x <= 6; x++) {
            for (int y = 0; y <= 4; y++) {
                helper.setBlock(new BlockPos(x, y, 4), Blocks.WHITE_WOOL);
            }
        }
        var p = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, p, new Vec3(2.5, 1.44, 2.5));
        helper.runAfterDelay(2, () -> {
            helper.setBlock(sensor, Blocks.SCULK_SENSOR);
            var abs = helper.absolutePos(stone);
            sendStrike(helper,
                       pot,
                       p,
                       new Vec3(abs.getX() - PotPhysicsState.HEAD, abs.getY() + .5, abs.getZ() + .5),
                       Blocks.STONE.defaultBlockState(),
                       20f);
            helper.runAfterDelay(5, () -> {
                helper.assertBlockProperty(sensor, SculkSensorBlock.PHASE, SculkSensorPhase.INACTIVE);
                helper.succeed();
            });
        });
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void obstructedSpectatorAndOutOfRangeStrikesAreIgnored(GameTestHelper helper) {
        var wallPos = new BlockPos(3, 2, 2);
        var targetPos = new BlockPos(4, 2, 2);
        helper.setBlock(wallPos, Blocks.IRON_BARS);
        helper.setBlock(targetPos, Blocks.TARGET);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        var absTarget = helper.absolutePos(targetPos);
        var clearHit = new Vec3(absTarget.getX() - PotPhysicsState.HEAD, absTarget.getY() + .5, absTarget.getZ() + .5);

        // Unconnected iron bars block the shoulder-to-head ray while shaft length remains valid (1.36).
        sendStrike(helper, pot, player, clearHit, Blocks.TARGET.defaultBlockState(), 30f);
        helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 0);

        // Clear bars, switch to SPECTATOR before re-mounting (setGameMode dismounts).
        helper.setBlock(wallPos, Blocks.AIR);
        player.setGameMode(GameType.SPECTATOR);
        helper.assertTrue(player.startRiding(pot, true), "Spectator player must re-mount pot");
        helper.assertTrue(pot.getFirstPassenger() == player && player.isSpectator(),
                          "Spectator player must be riding before strike");
        sendStrike(helper, pot, player, clearHit, Blocks.TARGET.defaultBlockState(), 30f);
        helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 0);

        // Out-of-range strike: valid pose carrying a step-1 strike beyond HammerStrike.reachable().
        player.setGameMode(GameType.SURVIVAL);
        if (pot.getFirstPassenger() != player) {
            helper.assertTrue(player.startRiding(pot, true), "Survival player must mount pot");
        }
        var farPos = new BlockPos(7, 2, 2);
        helper.setBlock(farPos, Blocks.TARGET);
        var absFar = helper.absolutePos(farPos);
        var farStrike = new Strike(absFar.getX() - PotPhysicsState.HEAD, absFar.getY() + .5, absFar.getZ() + .5, 0f, 1);
        int genBeforeFar = pot.generation();
        pot.accept(player,
                   genBeforeFar,
                   new State(pot.getX(),
                             pot.getY(),
                             pot.getZ(),
                             0f,
                             0f,
                             1.5f,
                             1.5f,
                             0f,
                             30f,
                             0f,
                             Block.getId(Blocks.TARGET.defaultBlockState()),
                             0f,
                             0f,
                             farStrike));
        pot.tick();
        helper.assertValueEqual(pot.generation(),
                                genBeforeFar,
                                "Valid pose with out-of-range strike should be accepted");
        helper.assertBlockProperty(farPos, BlockStateProperties.POWER, 0);
        helper.succeed();
    }
}
