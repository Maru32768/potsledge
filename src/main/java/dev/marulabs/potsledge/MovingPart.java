package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

import static java.lang.Math.*;

// The renderer and the fixed-step solver use the same local box, sheared about its minimum X/Z corner.
public record MovingPart(AABB box, double slopeX, double slopeZ, Vec3 velocity) {
    public AABB bounds() {
        double rise = slopeX * box.getXsize() + slopeZ * box.getZsize();
        return box.expandTowards(0, rise, 0);
    }

    void slice(BlockPos pos,
               PlaneBasis plane,
               double originX,
               double originZ,
               Surface surface,
               int block,
               Consumer<Box> consumer) {
        double x = originX - pos.getX() - box.minX, z = originZ - pos.getZ() - box.minZ;
        double half = PotPhysicsState.WIDTH / 2;
        var chord = plane.chord(-x, box.getXsize() - x, -z, box.getZsize() - z, half);
        if (chord == null) {
            return;
        }
        double bottom = pos.getY() + box.minY, top = pos.getY() + box.maxY;
        double vu = plane.project(velocity.x, velocity.z);
        double grade = plane.project(slopeX, slopeZ);
        double extra = half * (abs(slopeX) + abs(slopeZ) - abs(grade));
        double rise = slopeX * box.getXsize() + slopeZ * box.getZsize();
        double low = min(0, rise), high = max(0, rise);
        double origin = x * slopeX + z * slopeZ;
        if (abs(grade) < 1e-12) {
            var cut = chord.box(bottom + clamp(origin - extra, low, high),
                                top + clamp(origin + extra, low, high),
                                half,
                                surface.friction(),
                                surface.gripSpeed(),
                                block);
            consumer.accept(cut.withVelocity(vu, velocity.y));
            return;
        }
        // An oblique cut reaches the ends of the upper and lower faces at different points.
        // Interpolating between clamped endpoints would change the grade at every cell boundary.
        double from = (low - origin - extra) / grade, to = (high - origin + extra) / grade;
        double left = max(chord.enter() - half, min(from, to));
        double right = min(chord.exit() + half, max(from, to));
        if (left >= right) {
            return;
        }
        double lower = (low - origin + extra) / grade, upper = (high - origin - extra) / grade;
        double a = clamp(min(lower, upper), left, right), b = clamp(max(lower, upper), left, right);
        for (double end : new double[]{a, b, right}) {
            if (end - left > 1e-10) {
                double y0 = origin + grade * left, y1 = origin + grade * end;
                double minY = bottom + clamp(min(y0, y1) - extra, low, high);
                double maxY = top + clamp(max(y0, y1) + extra, low, high);
                // Use the analytic grade. Subtracting clamped heights can give a flat cap
                // a tiny nonzero slope and count the same impulse twice.
                double mid = (y0 + y1) * .5, delta = grade * (end - left);
                double lowerRise = mid - extra > low ? delta : 0;
                double upperRise = mid + extra < high ? delta : 0;
                consumer.accept(new Box(left,
                                        minY,
                                        end,
                                        maxY,
                                        surface.friction(),
                                        surface.gripSpeed(),
                                        block).withRises(lowerRise, upperRise)
                                              .clipSides(chord.enter() + half, chord.exit() - half)
                                              .withVelocity(vu, velocity.y));
            }
            left = end;
        }
    }
}
