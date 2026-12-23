package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

final class LeverCollision {
    private static final Map<BlockState, List<AABB>> SHAPES = Blocks.LEVER.getStateDefinition()
                                                                          .getPossibleStates()
                                                                          .stream()
                                                                          .collect(Collectors.toUnmodifiableMap(Function.identity(),
                                                                                                                LeverCollision::model));

    private LeverCollision() {
    }

    static List<AABB> boxes(BlockState state) {
        return Objects.requireNonNull(SHAPES.get(state));
    }

    private static Direction lean(BlockState state) {
        var off = state.getValue(LeverBlock.FACE) == AttachFace.WALL ? Direction.UP : state.getValue(LeverBlock.FACING)
                                                                                           .getOpposite();
        return state.getValue(LeverBlock.POWERED) ? off.getOpposite() : off;
    }

    static boolean canFlipFrom(BlockState state, Direction hitFace) {
        return state.getValue(LeverBlock.FACE) != AttachFace.WALL || hitFace.getAxis()
                                                                            .isHorizontal()
                || hitFace == lean(state);
    }

    private static List<AABB> model(BlockState state) {
        var face = state.getValue(LeverBlock.FACE);
        var facing = state.getValue(LeverBlock.FACING);
        var outward = switch (face) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> facing;
        };
        var normal = Vec3.atLowerCornerOf(outward.getNormal());
        var along = Vec3.atLowerCornerOf(lean(state).getNormal());
        var across = normal.cross(along);
        var origin = new Vec3(.5, .5, .5).subtract(normal.scale(.5));
        var boxes = new ArrayList<AABB>();
        var corner = across.scale(3.0 / 16)
                           .add(along.scale(4.0 / 16));
        boxes.add(new AABB(origin.subtract(corner),
                           origin.add(corner)
                                 .add(normal.scale(2.98 / 16))));

        // The model pivots a 10 by 2 pixel handle at 45 degrees, one pixel above the support.
        // In half-diagonal units its sides are v = u ± 2 and its tip is v = 20 - u.
        var pivot = origin.add(normal.scale(1.0 / 16));
        double unit = Math.sqrt(.5) / 16;
        var edge = across.scale(1.0 / 16);
        for (int u = 2; u < 11; u++) {
            var low = pivot.add(normal.scale(u * unit))
                           .add(along.scale((u - 2) * unit));
            var high = pivot.add(normal.scale((u + 1) * unit))
                            .add(along.scale(Math.min(u + 3, 20 - u) * unit));
            boxes.add(new AABB(low.subtract(edge), high.add(edge)));
        }
        return List.copyOf(boxes);
    }

    record Support(BlockPos pos, BlockState lever, double height, boolean handle) {
        boolean raised() {
            return handle && lever.getValue(LeverBlock.FACE) == AttachFace.WALL && !lever.getValue(LeverBlock.POWERED);
        }
    }

    static @Nullable Support below(Function<BlockPos, BlockState> blocks, Vec3 feet, double drop) {
        double half = PotPhysicsState.WIDTH / 2;
        double bottom = feet.y - drop - 1e-6;
        var min = BlockPos.containing(feet.x - half, bottom, feet.z - half);
        var max = BlockPos.containing(feet.x + half, feet.y + 1e-6, feet.z + half);
        Support best = null;
        for (var pos : BlockPos.betweenClosed(min, max)) {
            var block = blocks.apply(pos);
            if (!block.is(Blocks.LEVER)) {
                continue;
            }
            var shape = boxes(block);
            for (var box : shape) {
                double top = pos.getY() + box.maxY;
                if (top < bottom || top > feet.y + 1e-6 || (best != null && top <= best.height)) {
                    continue;
                }
                double x = feet.x - pos.getX(), z = feet.z - pos.getZ();
                if (x + half > box.minX && x - half < box.maxX && z + half > box.minZ && z - half < box.maxZ) {
                    best = new Support(pos.immutable(), block, top, box != shape.getFirst());
                }
            }
        }
        return best;
    }

    static final class Takeoff {
        private static final int LAUNCH_TICKS = 4;
        private static final double MIN_RISE_PER_TICK = .25;
        private int risingTicks;
        private @Nullable Support support;

        void reset() {
            risingTicks = 0;
            support = null;
        }

        // A planted head has no impact speed. The pot needs several sync ticks to accelerate off it.
        @Nullable
        Support advance(Function<BlockPos, BlockState> blocks, Vec3 start, State end) {
            double rise = end.y() - start.y;
            if (rise <= 1e-6 || Math.hypot(end.x() - start.x, end.z() - start.z) > .01 + rise * .5) {
                reset();
                return null;
            }
            if (++risingTicks == 1) {
                support = below(blocks, start, 0);
            }
            var contact = support;
            if (contact == null || risingTicks > LAUNCH_TICKS || !contact.raised()
                    || blocks.apply(contact.pos) != contact.lever) {
                support = null;
                return null;
            }
            if (rise < MIN_RISE_PER_TICK) {
                return null;
            }
            support = null;
            return contact;
        }
    }

    static void pull(ServerLevel level, BlockPos pos, BlockState state) {
        if (!level.getBlockTicks()
                  .hasScheduledTick(pos, Blocks.LEVER)) {
            ((LeverBlock) Blocks.LEVER).pull(state, level, pos, null);
            // A vanilla lever's tick does nothing, so its pending tick can guard against rebounds.
            level.scheduleTick(pos, Blocks.LEVER, 5);
        }
    }
}
