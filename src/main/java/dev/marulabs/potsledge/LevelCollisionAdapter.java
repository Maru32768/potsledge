package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

// surfaces is keyed by block id, such as minecraft:ice.
public record LevelCollisionAdapter(Level level, PotEntity pot, PhysicsParams params,
        Map<String, Surface> surfaces) implements CollisionWorld {
    @Override
    public List<Box> slice(PotPhysicsState state) {
        // A block that some mod made slippery has no row of its own, so it slides like the plainest ice.
        var slippery = Surface.slipperyFallback(params, surfaces);
        var result = new ArrayList<Box>();
        var plane = state.plane;
        // Around the shoulder, which a leaning pot carries to one side.
        double x = state.x() + state.shoulderU() * plane.ux(), y = state.v + PotPhysicsState.SHOULDER;
        double z = state.z() + state.shoulderU() * plane.uz();
        double half = PotPhysicsState.WIDTH * .5;
        double ex = Math.abs(plane.ux()) * 4.1 + half;
        double ez = Math.abs(plane.uz()) * 4.1 + half;
        var bounds = new AABB(x - ex, y - 4.1, z - ez, x + ex, y + 4.1, z + ez);
        var context = CollisionContext.of(pot);
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(bounds.minX - 1, bounds.minY - 1, bounds.minZ - 1),
                                              BlockPos.containing(bounds.maxX + 1, bounds.maxY + 1, bounds.maxZ + 1))) {
            var block = level.getBlockState(pos);
            if (block.isAir()) {
                continue;
            }
            var surface = Surface.resolveSurface(BuiltInRegistries.BLOCK.getKey(block.getBlock())
                                                                        .toString(),
                                                 block.getBlock()
                                                      .getFriction() >= Surface.SLIPPERY_VANILLA_FRICTION,
                                                 BlockMaterials.of(block.getBlock())
                                                               .scaled(params),
                                                 slippery,
                                                 surfaces);
            var shape = block.getCollisionShape(level, pos, context);
            for (var local : shape.toAabbs()) {
                var box = local.move(pos);
                if (!bounds.intersects(box)) {
                    continue;
                }
                var sliced = plane.sliceAabb(box.minX - state.originX,
                                             box.maxX - state.originX,
                                             box.minZ - state.originZ,
                                             box.maxZ - state.originZ,
                                             box.minY,
                                             box.maxY,
                                             half,
                                             surface.friction(),
                                             surface.gripSpeed(),
                                             Block.getId(block));
                if (sliced != null) {
                    result.add(sliced);
                }
            }
        }
        return result;
    }
}
