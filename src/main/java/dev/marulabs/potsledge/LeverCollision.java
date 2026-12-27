package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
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
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class LeverCollision {
    private record Shape(AABB base, List<AABB> handle, List<AABB> all) {
    }

    private static final Map<BlockState, Shape> SHAPES = Blocks.LEVER.getStateDefinition()
                                                                     .getPossibleStates()
                                                                     .stream()
                                                                     .collect(Collectors.toUnmodifiableMap(Function.identity(),
                                                                                                           LeverCollision::model));

    private LeverCollision() {
    }

    private static Shape shape(BlockState state) {
        return Objects.requireNonNull(SHAPES.get(state));
    }

    static List<AABB> boxes(BlockState state) {
        return shape(state).all();
    }

    static AABB base(BlockState state) {
        return shape(state).base();
    }

    static List<AABB> handle(BlockState state) {
        return shape(state).handle();
    }

    static boolean isHandle(BlockState state, AABB localBox) {
        return state.is(Blocks.LEVER) && shape(state).handle()
                                                     .contains(localBox);
    }

    private static Direction lean(BlockState state) {
        var off = state.getValue(LeverBlock.FACE) == AttachFace.WALL ? Direction.UP : state.getValue(LeverBlock.FACING)
                                                                                           .getOpposite();
        return state.getValue(LeverBlock.POWERED) ? off.getOpposite() : off;
    }

    static boolean canFlipFrom(BlockState state, Direction hitFace) {
        return hitFace == lean(state);
    }

    private static Shape model(BlockState state) {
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
        var corner = across.scale(3.0 / 16)
                           .add(along.scale(4.0 / 16));
        var base = new AABB(origin.subtract(corner),
                            origin.add(corner)
                                  .add(normal.scale(2.98 / 16)));
        var handle = new ArrayList<AABB>();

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
            handle.add(new AABB(low.subtract(edge), high.add(edge)));
        }
        var all = new ArrayList<AABB>(handle.size() + 1);
        all.add(base);
        all.addAll(handle);
        return new Shape(base, List.copyOf(handle), List.copyOf(all));
    }

    static final class Takeoff {
        private static final int LAUNCH_TICKS = 4;
        private static final double MIN_RISE_PER_TICK = .25;
        private int risingTicks;
        private @Nullable SwitchSupport support;

        void reset() {
            risingTicks = 0;
            support = null;
        }

        // The endpoint is rounded to world coordinates. Subtracting the start can make a move
        // exactly on the launch cone appear too long, especially far from the origin.
        private static double minTravel(double start, double end) {
            double halfStep = Math.abs(end - Math.nextAfter(end, start)) * .5;
            return Math.abs(end - start) - halfStep;
        }

        private static boolean withinTravel(Vec3 start, State end, double limit) {
            // Check the rounded axis limits directly so a tie at half a step cannot admit the next value.
            return end.x() >= start.x - limit && end.x() <= start.x + limit && end.z() >= start.z - limit
                    && end.z() <= start.z + limit
                    && Math.hypot(minTravel(start.x, end.x()), minTravel(start.z, end.z())) <= limit;
        }

        // A planted head has no impact speed. The pot needs several sync ticks to accelerate off it.
        @Nullable
        SwitchSupport advance(BlockGetter level, Predicate<BlockPos> loaded, Vec3 start, State end) {
            // At the handle tip, subtracting the two heights can round an exact quarter-block rise down.
            double rise = end.y() == start.y + MIN_RISE_PER_TICK ? MIN_RISE_PER_TICK : end.y() - start.y;
            if (rise <= 1e-6 || !withinTravel(start, end, .01 + rise * .5)) {
                reset();
                return null;
            }
            if (++risingTicks == 1) {
                support = SwitchSupport.below(level, loaded, start, 0);
            }
            var contact = support;
            if (contact == null || risingTicks > LAUNCH_TICKS || !contact.raisedHandle() || !loaded.test(contact.pos())
                    || level.getBlockState(contact.pos()) != contact.block()) {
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
