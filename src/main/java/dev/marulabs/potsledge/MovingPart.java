package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import static java.lang.Math.*;

// The renderer and the fixed-step solver use the same local box, sheared about its minimum X/Z corner.
public record MovingPart(AABB box, double slopeX, double slopeZ, Vec3 velocity) {
    public AABB bounds() {
        double rise = slopeX * box.getXsize() + slopeZ * box.getZsize();
        return box.expandTowards(0, rise, 0);
    }

    @Nullable
    Box slice(BlockPos pos, PlaneBasis plane, double originX, double originZ, Surface surface, int block) {
        double x = originX - pos.getX() - box.minX, z = originZ - pos.getZ() - box.minZ;
        double half = PotPhysicsState.WIDTH / 2;
        var chord = plane.chord(-x, box.getXsize() - x, -z, box.getZsize() - z, half);
        if (chord == null) {
            return null;
        }
        var cut = chord.box(pos.getY()
                + box.minY, pos.getY() + box.maxY, half, surface.friction(), surface.gripSpeed(), block);
        if (slopeX != 0 || slopeZ != 0) {
            // The footprint reaches farther across an oblique cleat than either corner of the 2D pot.
            double grade = plane.project(slopeX, slopeZ);
            double extra = half * (abs(slopeX) + abs(slopeZ) - abs(grade));
            double rise = slopeX * box.getXsize() + slopeZ * box.getZsize();
            double low = min(0, rise), high = max(0, rise);
            double origin = x * slopeX + z * slopeZ;
            double left = origin + grade * cut.left(), right = origin + grade * cut.right();
            double lowerA = clamp(left - extra, low, high), lowerB = clamp(right - extra, low, high);
            double upperA = clamp(left + extra, low, high), upperB = clamp(right + extra, low, high);
            cut = new Box(cut.left(),
                          cut.bottom() + min(lowerA, lowerB),
                          cut.right(),
                          cut.top() + max(upperA, upperB),
                          cut.friction(),
                          cut.gripSpeed(),
                          block).withRises(lowerB - lowerA, upperB - upperA);
        }
        return cut.withVelocity(plane.project(velocity.x, velocity.z), velocity.y);
    }
}
