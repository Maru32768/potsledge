package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.CrumblingPlatformEntity;
import dev.marulabs.potsledge.LevelCollisionAdapter;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.HammerPhysics.Impact;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;

public final class CrumbleSmoke {
    private static final BlockPos ACCEPTED = new BlockPos(2, -59, -2);
    private static final BlockPos REJECTED = ACCEPTED.south(2);

    private boolean confirmed;

    public static void place(ServerLevel level) {
        level.setBlockAndUpdate(ACCEPTED, CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState());
        level.setBlockAndUpdate(REJECTED, CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState());
    }

    public static State predict(PotEntity pot) {
        var player = Minecraft.getInstance().player;
        expectSolid(pot);
        if (!player.startRiding(pot, true)) {
            throw new AssertionError("failed to remount the client pot");
        }
        try {
            var range = player.getAttribute(Attributes.BLOCK_INTERACTION_RANGE);
            double original = range.getBaseValue();
            var border = pot.level()
                            .getWorldBorder();
            double size = border.getSize();
            try {
                range.setBaseValue(0);
                expectSolid(pot);
                range.setBaseValue(original);
                border.setSize(2);
                expectSolid(pot);
            } finally {
                border.setSize(size);
                range.setBaseValue(original);
            }
            return predictAsRider(pot);
        } finally {
            player.stopRiding();
        }
    }

    private static void expectSolid(PotEntity pot) {
        var pose = initialPose();
        pose.u += .01;
        var world = new LevelCollisionAdapter(pot.level(), pot, PhysicsParams.DEFAULT, Surface.DEFAULTS).forFrame();
        int id = Block.getId(pot.level()
                                .getBlockState(ACCEPTED));
        if (world.predictBreak(null, pose, new Impact(36, 0, id, 0, 0), Strike.at(pose, 1)) != null
                || collapsed(pot.level(), ACCEPTED)) {
            throw new AssertionError("predicted a break without a rider in range and inside the border");
        }
    }

    private static State predictAsRider(PotEntity pot) {
        swing(pot);
        ClientPotController.cancelPredictions();
        if (collapsed(pot.level(), ACCEPTED)) {
            throw new AssertionError("sent prediction survived correction");
        }
        var state = swing(pot);
        predictUnanswered(pot, REJECTED);
        return state;
    }

    private static PotPhysicsState initialPose() {
        var pose = new PotPhysicsState(ACCEPTED.getX() - 1.5 - PotPhysicsState.HEAD - .01,
                                       ACCEPTED.getY() + .5 - PotPhysicsState.SHOULDER,
                                       ACCEPTED.getZ() + .5,
                                       0);
        pose.setHeadOffset(1.5, 0);
        pose.aim(1.5, 0);
        pose.vu = 36;
        return pose;
    }

    private static State swing(PotEntity pot) {
        var driver = new PotDrive(initialPose());
        var states = new ArrayList<State>();
        var world = new LevelCollisionAdapter(pot.level(), pot, PhysicsParams.DEFAULT, Surface.DEFAULTS).forFrame();
        var events = ClientPotController.frameEvents(Minecraft.getInstance(), pot, world, states::add);
        driver.advance(HammerPhysics.STEP_DT, true, 0, world, PhysicsParams.DEFAULT, events);
        if (!collapsed(pot.level(), ACCEPTED) || !states.isEmpty()) {
            throw new AssertionError("the first strike did not open the gap before sync");
        }
        driver.advance(.05 - HammerPhysics.STEP_DT, true, 0, world, PhysicsParams.DEFAULT, events);
        var state = states.getFirst();
        if (states.size() != 1 || state.strike() == null || state.strike()
                                                                 .step() != 1
                || state.x() <= ACCEPTED.getX() || !collapsed(pot.level(), ACCEPTED)) {
            throw new AssertionError("expected same-tick entry into the gap, got " + state);
        }
        return state;
    }

    private static void predictUnanswered(PotEntity pot, BlockPos pos) {
        var level = pot.level();
        var pose = new PotPhysicsState(pos.getX() - 1.5 - PotPhysicsState.HEAD,
                                       pos.getY() + .5 - PotPhysicsState.SHOULDER,
                                       pos.getZ() + .5,
                                       0);
        pose.setHeadOffset(1.5, 0);
        var world = new LevelCollisionAdapter(level, pot, PhysicsParams.DEFAULT, Surface.DEFAULTS).forFrame();
        int id = Block.getId(level.getBlockState(pos));
        if (world.slice(pose)
                 .stream()
                 .noneMatch(box -> box.block() == id)
                || world.predictBreak(null, pose, new Impact(20, 0, id, 0, 0), Strike.at(pose, 1)) != null) {
            throw new AssertionError("prediction threshold at " + pos);
        }
        var first = world.predictBreak(null, pose, new Impact(22, 0, id, 0, 0), Strike.at(pose, 2));
        if (!collapsed(level, pos) || world.slice(pose)
                                           .stream()
                                           .anyMatch(box -> box.block() == id)) {
            throw new AssertionError("predicted block still solid in same frame at " + pos);
        }
        if (world.predictBreak(first, pose, new Impact(25, 0, 0, 0, 0), Strike.at(pose, 3)) != null
                || collapsed(level, pos) || world.slice(pose)
                                                 .stream()
                                                 .noneMatch(box -> box.block() == id)) {
            throw new AssertionError("superseded prediction remained hidden at " + pos);
        }
        if (world.predictBreak(null, pose, new Impact(30, 0, id, 0, 0), Strike.at(pose, 4)) == null) {
            throw new AssertionError("winning prediction missing at " + pos);
        }
    }

    public static void confirm(ServerPlayer player, State strike) {
        var level = player.serverLevel();
        if (collapsed(level, ACCEPTED) || collapsed(level, REJECTED)) {
            throw new AssertionError("client prediction altered server");
        }
        var start = initialPose();
        var saved = player.position();
        var pot = new PotEntity(PotSledge.POT, level);
        pot.setPos(start.x(), start.v, start.z());
        pot.setPlane(0);
        pot.setNoGravity(true);
        if (!level.addFreshEntity(pot) || !player.startRiding(pot, true)) {
            throw new AssertionError("failed to set up the striking rider");
        }
        int generation = pot.generation();
        pot.accept(player, generation, strike);
        pot.tick();
        if (pot.generation() != generation || pot.getX() != strike.x() || !collapsed(level, ACCEPTED)) {
            throw new AssertionError("server rejected the simulated strike and entry");
        }
        player.stopRiding();
        pot.discard();
        player.connection.teleport(saved.x, saved.y, saved.z, player.getYRot(), player.getXRot());
    }

    public boolean recovered(Level level) {
        if (!collapsed(level, REJECTED) && collapsed(level, ACCEPTED)) {
            ClientPotController.cancelPredictions();
            if (!collapsed(level, ACCEPTED)) {
                throw new AssertionError("cancelled an authoritative break");
            }
            confirmed = true;
        }
        return confirmed && !collapsed(level, REJECTED) && !collapsed(level, ACCEPTED);
    }

    private static boolean collapsed(Level level, BlockPos pos) {
        var platform = (CrumblingPlatformEntity) level.getBlockEntity(pos);
        if (platform.collapsed() != level.getBlockState(pos)
                                         .getCollisionShape(level, pos)
                                         .isEmpty()) {
            throw new AssertionError("wrong collision at " + pos);
        }
        return platform.collapsed();
    }
}
