package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.PotPhysicsState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

record SwitchSupport(BlockPos pos, BlockState block, AABB box) {
    double height() {
        return pos.getY() + box.maxY;
    }

    boolean raisedHandle() {
        return LeverCollision.isHandle(block, box) && block.getValue(LeverBlock.FACE) == AttachFace.WALL
                && !block.getValue(LeverBlock.POWERED);
    }

    static @Nullable SwitchSupport below(BlockGetter level, Predicate<BlockPos> loaded, Vec3 feet, double drop) {
        double half = PotPhysicsState.WIDTH / 2;
        double bottom = feet.y - drop - 1e-6;
        var min = BlockPos.containing(feet.x - half, bottom, feet.z - half);
        var max = BlockPos.containing(feet.x + half, feet.y + 1e-6, feet.z + half);
        SwitchSupport best = null;
        for (var pos : BlockPos.betweenClosed(min, max)) {
            if (!loaded.test(pos)) {
                continue;
            }
            var block = level.getBlockState(pos);
            if (!block.is(Blocks.LEVER) && !(block.getBlock() instanceof ButtonBlock)) {
                continue;
            }
            double ceiling = feet.y + 1e-6;
            // A released floor button rises one pixel through an empty pot between gravity ticks.
            if (drop > 0 && block.getBlock() instanceof ButtonBlock
                    && block.getValue(ButtonBlock.FACE) == AttachFace.FLOOR && !block.getValue(ButtonBlock.POWERED)) {
                ceiling += 1.0 / 16;
            }
            for (var box : LevelCollisionAdapter.boxes(level, pos, block, CollisionContext.empty())) {
                double top = pos.getY() + box.maxY;
                if (top < bottom || top > ceiling || (best != null && top <= best.height())) {
                    continue;
                }
                double x = feet.x - pos.getX(), z = feet.z - pos.getZ();
                if (x + half > box.minX && x - half < box.maxX && z + half > box.minZ && z - half < box.maxZ) {
                    best = new SwitchSupport(pos.immutable(), block, box);
                }
            }
        }
        return best;
    }
}
