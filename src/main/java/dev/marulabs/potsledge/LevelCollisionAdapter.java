package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.HammerPhysics.Impact;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

// surfaces is keyed by block id, such as minecraft:ice.
public record LevelCollisionAdapter(Level level, PotEntity pot, PhysicsParams params,
        Map<String, Surface> surfaces) implements CollisionWorld {
    // How far from the shoulder, along the plane and in height, the blocks of a slice are taken.
    public static final double REACH = 4.1;

    public Frame forFrame() {
        return new Frame();
    }

    public final class Frame implements CollisionWorld {
        private @Nullable PlaneBasis plane;
        private double shoulderU, baseV;
        private List<Box> boxes = List.of();

        private Frame() {
        }

        public @Nullable CrumblingPlatformEntity predictBreak(@Nullable CrumblingPlatformEntity previous,
                                                              PotPhysicsState pose,
                                                              Impact impact,
                                                              Strike strike) {
            if (previous != null) {
                previous.cancelPrediction();
            }
            var next = CrumblingPlatformBlock.predict(pot, pose, impact, strike);
            if (previous != null || next != null) {
                plane = null;
            }
            return next;
        }

        @Override
        public List<Box> slice(PotPhysicsState state) {
            // REACH covers a full swing within one block of the original shoulder. A fast fall or
            // lean can leave that range in a single frame. Turning also resets the origin of u.
            double u = state.u + state.shoulderU();
            if (plane != state.plane || Math.abs(u - shoulderU) > 1 || Math.abs(state.v - baseV) > 1) {
                boxes = LevelCollisionAdapter.this.slice(state);
                plane = state.plane;
                shoulderU = u;
                baseV = state.v;
            }
            return boxes;
        }
    }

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
        double ex = Math.abs(plane.ux()) * REACH + half;
        double ez = Math.abs(plane.uz()) * REACH + half;
        var bounds = new AABB(x - ex, y - REACH, z - ez, x + ex, y + REACH, z + ez);
        var context = CollisionContext.of(pot);
        BiConsumer<AABB, Box> keep = (whole, cut) -> {
            if (bounds.intersects(whole)) {
                result.add(cut);
            }
        };
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(bounds.minX - 1, bounds.minY - 1, bounds.minZ - 1),
                                              BlockPos.containing(bounds.maxX + 1, bounds.maxY + 1, bounds.maxZ + 1))) {
            var block = level.getBlockState(pos);
            if (block.isAir()) {
                continue;
            }
            sliceBlock(level,
                       context,
                       pos,
                       block,
                       plane,
                       state.originX,
                       state.originZ,
                       surfaceOf(block.getBlock(), params, slippery, surfaces),
                       keep);
        }
        return result;
    }

    // How a block grips: its own row of surfaces, else slippery for one the game makes slide, else its material's.
    public static Surface surfaceOf(Block block,
                                    PhysicsParams params,
                                    Surface slippery,
                                    Map<String, Surface> surfaces) {
        return Surface.resolveSurface(BuiltInRegistries.BLOCK.getKey(block)
                                                             .toString(),
                                      block.getFriction() >= Surface.SLIPPERY_VANILLA_FRICTION,
                                      BlockMaterials.of(block)
                                                    .scaled(params),
                                      slippery,
                                      surfaces);
    }

    static List<AABB> boxes(BlockGetter blocks, BlockPos pos, BlockState block, CollisionContext context) {
        if (block.is(Blocks.LEVER)) {
            return LeverCollision.boxes(block);
        }
        if (block.getBlock() instanceof ButtonBlock) {
            return block.getShape(blocks, pos, context)
                        .toAabbs();
        }
        return block.getCollisionShape(blocks, pos, context)
                    .toAabbs();
    }

    // Hands over each box of the block's collision shape that the plane cuts, whole and as the physics meets it.
    public static void sliceBlock(BlockGetter blocks,
                                  CollisionContext context,
                                  BlockPos pos,
                                  BlockState block,
                                  PlaneBasis plane,
                                  double originX,
                                  double originZ,
                                  Surface surface,
                                  BiConsumer<AABB, Box> consumer) {
        if (block.getBlock() instanceof RampBlock ramp) {
            var belt = ramp.conveyor() ? ramp.belt(block, plane) : null;
            ramp.profile(block)
                .slice(pos,
                       plane,
                       originX,
                       originZ,
                       surface,
                       Block.getId(block),
                       belt == null ? consumer
                               : (whole, cut) -> consumer.accept(whole, cut.inclined() ? cut.withBelt(belt) : cut));
            return;
        }
        for (var local : boxes(blocks, pos, block, context)) {
            var box = local.move(pos);
            var sliced = plane.sliceAabb(box.minX - originX,
                                         box.maxX - originX,
                                         box.minZ - originZ,
                                         box.maxZ - originZ,
                                         box.minY,
                                         box.maxY,
                                         PotPhysicsState.WIDTH * .5,
                                         surface.friction(),
                                         surface.gripSpeed(),
                                         Block.getId(block));
            if (sliced != null) {
                if (block.getBlock() instanceof ConveyorBlock conveyor) {
                    sliced = conveyor.surface(block, pos, plane, originX, originZ, sliced);
                }
                consumer.accept(box, BlockMaterials.springy(block.getBlock()) ? sliced.asSpringy() : sliced);
            }
        }
    }
}
