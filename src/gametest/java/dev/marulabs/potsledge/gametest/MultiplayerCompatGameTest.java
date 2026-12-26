package dev.marulabs.potsledge.gametest;

import dev.marulabs.potsledge.PhysicsRulesPatchC2SPayload;
import dev.marulabs.potsledge.PhysicsRulesS2CPayload;
import dev.marulabs.potsledge.PotCorrection;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.PotStateSyncC2SPayload;
import dev.marulabs.potsledge.PotStateSyncC2SPayload.Layout;
import dev.marulabs.potsledge.WorldRules;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsRules;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public final class MultiplayerCompatGameTest implements FabricGameTest {
    @GameTest(template = EMPTY_STRUCTURE)
    public void legacySyncLayoutsUpdatePoseWithoutStrikesAndRejectInvalidMoves(GameTestHelper helper) {
        var level = helper.getLevel();
        var target = new BlockPos(4, 2, 2);
        helper.setBlock(target, Blocks.TARGET);
        var player = TestPlayers.spawn(helper);
        var pot = helper.spawn(PotSledge.POT, new Vec3(2.5, 1.0, 2.5));
        pot.setNoGravity(true);
        pot.setPlane(0f);
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");

        for (var layout : List.of(Layout.PLAIN, Layout.EFFECTS, Layout.TILT)) {
            var next = new State(pot.getX() + .2, pot.getY(), pot.getZ(), 0f, .5f, 1.5f, 1f, 0f, 30f, 0f, 0, 0f, .35f);
            var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
            try {
                var encoded = new PotStateSyncC2SPayload(pot.getId(), pot.generation(), next, layout);
                layout.codec.encode(buf, encoded);
                var decoded = layout.codec.decode(buf);
                int genBefore = pot.generation();
                pot.accept(player, decoded.generation(), decoded.state());
                pot.tick();
                helper.assertValueEqual(pot.generation(), genBefore, "Valid legacy layout rejected: " + layout);
                helper.assertTrue(Math.abs(pot.getX() - next.x()) < 1e-6, "Position updated for " + layout);
                helper.assertValueEqual(pot.angle(), .5f, "Angle updated for " + layout);
                helper.assertValueEqual(pot.length(), 1.5f, "Length updated for " + layout);
                if (layout == Layout.TILT) {
                    helper.assertTrue(Math.abs(pot.tilt() - .35f) < .05f, "Tilt transferred for TILT: " + pot.tilt());
                } else {
                    helper.assertValueEqual(pot.tilt(), 0f, "Tilt defaults to 0 for " + layout);
                }
            } finally {
                buf.release();
            }
        }
        helper.assertBlockProperty(target, BlockStateProperties.POWER, 0);

        int genBeforeInvalid = pot.generation();
        var invalid = new State(pot.getX() + 20.0, pot.getY(), pot.getZ(), 0f, 0f, 1f, 1f, 0f, 0f, 0f);
        pot.accept(player, pot.generation(), invalid);
        pot.tick();
        helper.assertTrue(pot.generation() > genBeforeInvalid, "Invalid legacy state must trigger rejection");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void aRejectedBurstCorrectsOnceAndResumesFromTheLastAcceptedPose(GameTestHelper helper) {
        var session = TestPlayers.connect(helper, GameType.SURVIVAL);
        var player = session.player();
        var pot = helper.spawn(PotSledge.POT, new Vec3(2.5, 1, 2.5));
        pot.setPlane(0f);
        helper.assertTrue(player.startRiding(pot, true), "Player should mount pot");

        int old = pot.generation();
        double x = pot.getX(), y = pot.getY(), z = pot.getZ();
        var first = new State(x + .125, y, z, 0, .25f, 1, 1, 0, 0, 0);
        var impossible = new State(x + 20, y, z, 0, 0, 1, 1, 0, 0, 0);
        var tail = new State(x + .375, y, z, 0, 0, 1, 1, 0, 0, 0);
        pot.accept(player, old, first);
        pot.accept(player, old, impossible);
        pot.accept(player, old, tail);
        pot.tick();
        helper.assertValueEqual(pot.generation(), old + 1, "Rejected burst generation");
        for (int tick = 0; tick < 30; tick++) {
            pot.accept(player, old, tail);
            pot.accept(player, old, impossible);
            pot.tick();
            helper.assertValueEqual(pot.getX(), first.x(), "Discarded packets moved the pot");
        }
        var next = new State(x + .5, y, z, 0, .5f, 1, 1, 0, 0, 0);
        pot.accept(player, old + 1, next);
        pot.accept(player, old, tail);
        pot.tick();
        helper.assertValueEqual(pot.getX(), next.x(), "First packet after the correction");
        helper.assertValueEqual(pot.generation(), old + 1, "Stale packets changed the generation");

        var corrections = new ArrayList<PotCorrection>();
        for (var message : session.channel()
                                  .outboundMessages()) {
            if (message instanceof ClientboundCustomPayloadPacket packet
                    && packet.payload() instanceof PotCorrection correction) {
                corrections.add(correction);
            }
        }
        helper.assertValueEqual(corrections.size(), 1, "Corrections during high RTT");
        var correction = corrections.getFirst()
                                    .snapshot();
        helper.assertValueEqual(correction.entityId(), pot.getId(), "Corrected entity");
        helper.assertValueEqual(correction.generation(), old + 1, "Correction generation");
        helper.assertValueEqual(correction.state()
                                          .x(),
                                first.x(),
                                "Corrected position");
        helper.assertValueEqual(correction.state()
                                          .angle(),
                                first.angle(),
                                "Corrected angle");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void opPermissionsAndRawJsonRulePayloadsWorkAcrossTwoPlayers(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var playerList = server.getPlayerList();
        var opPlayer = TestPlayers.spawn(helper);
        var normalPlayer = TestPlayers.spawn(helper);
        String rawPatch = "{\"schemaVersion\":9,\"gravity\":30.0}";
        var worldFile = server.getWorldPath(LevelResource.ROOT)
                              .resolve("potsledge.json");
        try {
            playerList.getOps()
                      .add(new ServerOpListEntry(opPlayer.getGameProfile(), 2, false));
            helper.assertFalse(WorldRules.applyPatch(normalPlayer, rawPatch), "Non-OP player patch must be rejected");
            helper.assertTrue(WorldRules.applyPatch(opPlayer, rawPatch), "OP player patch must be accepted");
            try {
                var saved = PhysicsRules.parse(Files.readString(worldFile));
                helper.assertTrue(Math.abs(saved.params()
                                                .gravity()
                        - 30.0) < 1e-9, "Persisted gravity should equal 30.0");
            } catch (IOException e) {
                throw new AssertionError("Failed to read " + worldFile, e);
            }

            playerList.getOps()
                      .remove(opPlayer.getGameProfile());
            helper.assertFalse(WorldRules.applyPatch(opPlayer, "{\"schemaVersion\":9,\"gravity\":20.0}"),
                               "De-opped player patch must be rejected");
        } finally {
            playerList.getOps()
                      .add(new ServerOpListEntry(opPlayer.getGameProfile(), 2, false));
            WorldRules.applyPatch(opPlayer,
                                  PhysicsRules.DEFAULT.toTree()
                                                      .toString());
            playerList.getOps()
                      .remove(opPlayer.getGameProfile());
        }
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            var patch = new PhysicsRulesPatchC2SPayload(7, rawPatch);
            PhysicsRulesPatchC2SPayload.CODEC.encode(buf, patch);
            var decodedPatch = PhysicsRulesPatchC2SPayload.CODEC.decode(buf);
            helper.assertValueEqual(decodedPatch.id(), 7, "patch id");
            helper.assertValueEqual(decodedPatch.patch(), rawPatch, "patch json");

            buf.clear();
            String json = PhysicsRules.DEFAULT.toTree()
                                              .toString();
            var rules = new PhysicsRulesS2CPayload(7, true, json);
            PhysicsRulesS2CPayload.CODEC.encode(buf, rules);
            var decodedRules = PhysicsRulesS2CPayload.CODEC.decode(buf);
            helper.assertValueEqual(decodedRules.answered(), 7, "rules answered id");
            helper.assertTrue(decodedRules.canEdit(), "rules canEdit");
            helper.assertValueEqual(PhysicsRules.parse(decodedRules.rules()), PhysicsRules.DEFAULT, "rules round-trip");
        } finally {
            buf.release();
        }
        helper.succeed();
    }
}
