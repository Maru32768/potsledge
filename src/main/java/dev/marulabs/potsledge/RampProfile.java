package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

import static java.lang.Math.*;

public record RampProfile(Direction facing, boolean ceiling, double base, double rise) {
    public double height(double along) {
        return clamp(base + rise * along, 0, 1);
    }

    public double start() {
        return clamp(-base / rise, 0, 1);
    }

    public double end() {
        return clamp((1 - base) / rise, 0, 1);
    }

    VoxelShape stairs() {
        VoxelShape shape = Shapes.empty();
        // Taking the lower floor edge (higher ceiling edge) keeps every vanilla step inside
        // the incline, including the narrow part of a two-block-high ramp.
        for (int i = 0; i < 16; i++) {
            double a = i / 16.0, b = (i + 1) / 16.0;
            double low = ceiling ? height(b) : 0;
            double high = ceiling ? 1 : height(a);
            if (low >= high) {
                continue;
            }
            boolean forward = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            double from = forward ? a : 1 - b, to = forward ? b : 1 - a;
            var step = facing.getAxis() == Direction.Axis.X ? Shapes.box(from, low, 0, to, high, 1)
                    : Shapes.box(0, low, from, 1, high, to);
            shape = Shapes.joinUnoptimized(shape, step, BooleanOp.OR);
        }
        return shape.optimize();
    }

    void slice(BlockPos pos,
               PlaneBasis plane,
               double originX,
               double originZ,
               Surface surface,
               int block,
               BiConsumer<AABB, Box> consumer) {
        var whole = new AABB(pos);
        double half = PotPhysicsState.WIDTH / 2;
        var chord = plane.chord(pos.getX()
                - originX, pos.getX() + 1 - originX, pos.getZ() - originZ, pos.getZ() + 1 - originZ, half);
        if (chord == null) {
            return;
        }
        // A chord shorter than the pot still has distinct entry and exit positions.
        // Collapsing it to a point creates a ledge across a continuous slope.
        double left = chord.enter() + half, right = chord.exit() - half, mid = (left + right) * .5;
        var bounds = chord.box(pos.getY(), pos.getY() + 1, half, surface.friction(), surface.gripSpeed(), block);
        int sx = facing.getStepX(), sz = facing.getStepZ();
        double cosine = plane.project(sx, sz);
        // The solver already accounts for half a pot along the slice. Its square world footprint
        // extends farther uphill (downhill for a ceiling) by the difference below.
        double extra = (1 - abs(cosine)) * half;
        double q = .5 + sx * (originX - pos.getX() - .5 + mid * plane.ux())
                + sz * (originZ - pos.getZ() - .5 + mid * plane.uz()) + (ceiling ? -extra : extra);
        double h = base + rise * q, grade = cosine * rise;
        double low = height(0), high = height(1);
        if (abs(grade) >= 1e-12) {
            bounds = bounds.clipSides(left, right);
            // When a footprint exits through the side of the cell, its uphill corner keeps
            // gaining height until the trailing corner has left. Stop at the actual end height.
            double cap = mid + ((ceiling ? low : high) - h) / grade;
            if ((grade > 0) != ceiling) {
                right += clamp(cap - right, 0, 2 * half);
            } else {
                left -= clamp(left - cap, 0, 2 * half);
            }
        }
        if (left >= right || abs(grade) < 1e-12) {
            double value = clamp(h + (ceiling ? -1 : 1) * abs(grade) * half, low, high);
            emit(whole, bounds, min(left, mid), max(right, mid), value, value, consumer);
            return;
        }
        double first = grade > 0 ? low : high, last = grade > 0 ? high : low;
        double a = clamp(mid + (first - h) / grade, left, right);
        double b = clamp(mid + (last - h) / grade, left, right);
        if (a - left > 1e-10) {
            emit(whole, bounds, left, a, first, first, consumer);
        }
        if (b - a > 1e-10) {
            emit(whole,
                 bounds,
                 a,
                 b,
                 clamp(h + (a - mid) * grade, low, high),
                 clamp(h + (b - mid) * grade, low, high),
                 consumer);
        }
        if (right - b > 1e-10) {
            emit(whole, bounds, b, right, last, last, consumer);
        }
    }

    private void emit(AABB whole,
                      Box bounds,
                      double left,
                      double right,
                      double a,
                      double b,
                      BiConsumer<AABB, Box> consumer) {
        double floor = ceiling ? min(a, b) : 0;
        double roof = ceiling ? 1 : max(a, b);
        if (floor >= roof) {
            return;
        }
        var section = new Box(left,
                              bounds.bottom() + floor,
                              right,
                              bounds.bottom() + roof,
                              bounds.friction(),
                              bounds.gripSpeed(),
                              bounds.block());
        section = section.withRises(ceiling ? b - a : 0, ceiling ? 0 : b - a);
        consumer.accept(whole,
                        bounds.sides() == null ? section : section.clipSides(bounds.sideLeft(), bounds.sideRight()));
    }
}
