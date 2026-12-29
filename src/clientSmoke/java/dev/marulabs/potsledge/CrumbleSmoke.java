package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.HammerPhysics.Impact;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.List;

public final class CrumbleSmoke {
    private static final BlockPos ACCEPTED = new BlockPos(2, -59, 0);
    private static final BlockPos REJECTED = ACCEPTED.north(2);

    private boolean confirmed;

    public static void place(ServerLevel level) {
        level.setBlockAndUpdate(ACCEPTED, CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState());
        level.setBlockAndUpdate(REJECTED, CourseBlocks.CRUMBLING_PLATFORM.defaultBlockState());
    }

    public static void predict(PotEntity pot) {
        var level = pot.level();
        for (var pos : List.of(ACCEPTED, REJECTED)) {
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
    }

    public static void confirm(ServerLevel level) {
        if (collapsed(level, ACCEPTED) || collapsed(level, REJECTED)) {
            throw new AssertionError("client prediction altered server");
        }
        ((CrumblingPlatformEntity) level.getBlockEntity(ACCEPTED)).collapse(level);
    }

    public boolean recovered(Level level) {
        if (!collapsed(level, REJECTED) && collapsed(level, ACCEPTED)) {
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
