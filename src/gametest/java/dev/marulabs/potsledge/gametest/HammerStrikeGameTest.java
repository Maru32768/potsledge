package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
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
import net.minecraft.server.level.ServerPlayer;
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

    private static void sendStrike(PotEntity pot,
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
        pot.accept(player, pot.generation(), state);
        pot.tick();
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
        sendStrike(pot,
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
        sendStrike(pot1,
                   p1,
                   new Vec3(abs1.getX() + 1.0 - .125 - PotPhysicsState.HEAD, abs1.getY() + .5, abs1.getZ() + .5),
                   stoneBtn,
                   15f);

        var p2 = TestPlayers.spawn(helper);
        var pot2 = spawnRider(helper, p2, new Vec3(2.5, 1.44, 4.5));
        var abs2 = helper.absolutePos(blackBtnPos);
        sendStrike(pot2,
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
        var pot = spawnRider(helper, player, new Vec3(3.5, 2.0, 2.5));
        var absButton = helper.absolutePos(buttonPos);
        // Strike from above (UP face), not the outward WEST face.
        sendStrike(pot,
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
        sendStrike(pot,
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
        sendStrike(pot,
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
            sendStrike(pot,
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
            sendStrike(pot,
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
        sidePot.accept(player,
                       sidePot.generation(),
                       new State(sidePot.getX() + .4, sidePot.getY() + .3, sidePot.getZ(), 0, 0, 1, 1, 0, 0, 0));
        sidePot.tick();
        helper.assertBlockProperty(leverPos, LeverBlock.POWERED, false);
        sidePot.discard();

        // Spectator launch should NOT flip.
        var specPot = spawnRider(helper, player, new Vec3(3.53, relY, 2.5));
        player.setGameMode(GameType.SPECTATOR);
        specPot.accept(player,
                       specPot.generation(),
                       new State(specPot.getX(), specPot.getY() + .3, specPot.getZ(), 0, 0, 1, 1, 0, 0, 0));
        specPot.tick();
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

        sendStrike(pot, player, hit, Blocks.TARGET.defaultBlockState(), PotEntity.STRIKE);
        helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 1);

        helper.runAfterDelay(8, () -> {
            helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 0);
            sendStrike(pot, player, hit, Blocks.TARGET.defaultBlockState(), 40f);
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
        sendStrike(pot1,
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
        sendStrike(pot2,
                   p2,
                   new Vec3(absNote.getX() - PotPhysicsState.HEAD, absNote.getY() + .5, absNote.getZ() + .5),
                   noteState,
                   20f);
        helper.assertBlockProperty(notePos, NoteBlock.NOTE, 7);
        helper.succeed();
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
            sendStrike(pot,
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
            sendStrike(pot,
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
        helper.setBlock(wallPos, Blocks.STONE);
        helper.setBlock(targetPos, Blocks.TARGET);
        var player = TestPlayers.spawn(helper);
        var pot = spawnRider(helper, player, new Vec3(2.5, 1.44, 2.5));
        var absTarget = helper.absolutePos(targetPos);
        var blockedHit = new Vec3(absTarget.getX() + 1.0 + PotPhysicsState.HEAD,
                                  absTarget.getY() + .5,
                                  absTarget.getZ() + .5);

        // Obstructed by wallPos + targetPos.
        sendStrike(pot, player, blockedHit, Blocks.TARGET.defaultBlockState(), 30f);
        helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 0);

        // Clear wall and test spectator mode.
        helper.setBlock(wallPos, Blocks.AIR);
        player.setGameMode(GameType.SPECTATOR);
        var clearHit = new Vec3(absTarget.getX() - PotPhysicsState.HEAD, absTarget.getY() + .5, absTarget.getZ() + .5);
        sendStrike(pot, player, clearHit, Blocks.TARGET.defaultBlockState(), 30f);
        helper.assertBlockProperty(targetPos, BlockStateProperties.POWER, 0);

        // Out-of-range strike (too far along X).
        player.setGameMode(GameType.SURVIVAL);
        var farPos = new BlockPos(7, 2, 2);
        helper.setBlock(farPos, Blocks.TARGET);
        var absFar = helper.absolutePos(farPos);
        sendStrike(pot,
                   player,
                   new Vec3(absFar.getX() - PotPhysicsState.HEAD, absFar.getY() + .5, absFar.getZ() + .5),
                   Blocks.TARGET.defaultBlockState(),
                   30f);
        helper.assertBlockProperty(farPos, BlockStateProperties.POWER, 0);
        helper.succeed();
    }
}
