package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.function.Consumer;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static java.lang.Math.*;

// The renderer and the fixed-step solver use the same local box, sheared about its minimum X/Z corner.
public record MovingPart(AABB box, double slopeX, double slopeZ, Vec3 velocity, AABB nextBox, double from,
        double until) {
    private static final Box[] EMPTY = new Box[0];
    private static final double[] WHOLE_STEP = {1};
    private static final double HALF = PotPhysicsState.WIDTH / 2;

    private record Section(PlaneBasis plane, double x, double z, int y, Surface surface, int block) {
        double gap(AABB part) {
            double dx = .5 * (part.minX + part.maxX) - x;
            double dz = .5 * (part.minZ + part.maxZ) - z;
            double radius = .5 * ((part.getXsize() + PotPhysicsState.WIDTH) * abs(plane.nx())
                    + (part.getZsize() + PotPhysicsState.WIDTH) * abs(plane.nz()));
            return abs(dx * plane.nx() + dz * plane.nz()) - radius;
        }
    }

    public MovingPart(AABB box, double slopeX, double slopeZ, Vec3 velocity) {
        this(box, slopeX, slopeZ, velocity, box.move(velocity.scale(STEP_DT)), 0, STEP_DT);
    }

    static Consumer<MovingPart> visible(Consumer<MovingPart> parts) {
        return part -> {
            if (part.from == 0 && part.box.getXsize() > 0 && part.box.getYsize() > 0 && part.box.getZsize() > 0) {
                parts.accept(part);
            }
        };
    }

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
        var section = new Section(plane, originX - pos.getX(), originZ - pos.getZ(), pos.getY(), surface, block);
        var times = crossings(section);
        double start = 0;
        var first = box;
        for (double finish : times) {
            if (finish > start + 1e-10) {
                var last = finish == 1 ? nextBox : interpolate(finish);
                segment(first, last, start, finish, section, consumer);
                first = last;
                start = finish;
            }
        }
    }

    // As one slab slides across the other, the edge supplying an endpoint of the chord
    // changes. A short chord also switches from two separate sides to a single midpoint.
    private double[] crossings(Section section) {
        double ux = section.plane.ux(), uz = section.plane.uz();
        if (abs(ux) < 1e-12 || abs(uz) < 1e-12 || (velocity.x == 0 && velocity.z == 0)) {
            return WHOLE_STEP;
        }
        boolean alongX = velocity.x != 0;
        var axis = alongX ? Axis.X : Axis.Z;
        double component = alongX ? ux : uz, origin = alongX ? section.x : section.z;
        var start = slab(box, axis, component, origin);
        var end = slab(nextBox, axis, component, origin);
        var fixed = alongX ? slab(box, Axis.Z, uz, section.z) : slab(box, Axis.X, ux, section.x);
        double left = crossing(start.enter(), end.enter(), fixed.enter());
        double right = crossing(start.exit(), end.exit(), fixed.exit());
        double narrowLeft = crossing(start.enter(), end.enter(), fixed.exit() - PotPhysicsState.WIDTH);
        double narrowRight = crossing(start.exit(), end.exit(), fixed.enter() + PotPhysicsState.WIDTH);
        if (left == 1 && right == 1 && narrowLeft == 1 && narrowRight == 1) {
            return WHOLE_STEP;
        }
        double[] times = {left, right, narrowLeft, narrowRight, 1};
        Arrays.sort(times);
        return times;
    }

    private static PlaneBasis.Chord slab(AABB part, Axis axis, double component, double origin) {
        double a = (part.min(axis) - origin - HALF) / component;
        double b = (part.max(axis) - origin + HALF) / component;
        return new PlaneBasis.Chord(min(a, b), max(a, b));
    }

    private static double crossing(double first, double last, double edge) {
        double t = (edge - first) / (last - first);
        return t > 1e-10 && t < 1 - 1e-10 ? t : 1;
    }

    private void segment(AABB a, AABB b, double startTime, double endTime, Section section, Consumer<Box> consumer) {
        var start = cuts(a, section);
        var end = cuts(b, section);
        double first = from + startTime * (until - from);
        double last = endTime == 1 ? until : from + endTime * (until - from);
        if (start.length != end.length) {
            // A transverse deck can enter or leave the play plane during the step. Intersect the
            // expanded footprint with the plane before interpolating any positions along it.
            double before = section.gap(a);
            double after = section.gap(b);
            double t = before == after ? .5 : clamp(before / (before - after), 0, 1);
            double crossing = first + t * (last - first);
            // Evaluate just inside the footprint. A tangent chord has zero length and is normally culled.
            double inside = clamp(t + (start.length == 0 ? 1e-7 : -1e-7), 0, 1);
            var rim = cuts(interpolate(startTime + inside * (endTime - startTime)), section);
            if (start.length == 0) {
                first = crossing;
                start = rim.length == 0 ? end : rim;
            } else {
                last = crossing;
                end = rim.length == 0 ? start : rim;
            }
        }
        if (last - first < 1e-10) {
            return;
        }
        for (int i = 0; i < start.length; i++) {
            var cut = start[i];
            if (start.length > 1 && cut.right() - cut.left() <= 1e-10 && end[i].right() - end[i].left() <= 1e-10) {
                continue;
            }
            consumer.accept(cut.sweepingTo(end[i], first, last));
        }
    }

    private AABB interpolate(double t) {
        return new AABB(box.minX + t * (nextBox.minX - box.minX),
                        box.minY + t * (nextBox.minY - box.minY),
                        box.minZ + t * (nextBox.minZ - box.minZ),
                        box.maxX + t * (nextBox.maxX - box.maxX),
                        box.maxY + t * (nextBox.maxY - box.maxY),
                        box.maxZ + t * (nextBox.maxZ - box.maxZ));
    }

    private Box[] cuts(AABB part, Section section) {
        var plane = section.plane;
        var surface = section.surface;
        double x = section.x - part.minX, z = section.z - part.minZ;
        int block = section.block;
        var chord = plane.chord(-x, part.getXsize() - x, -z, part.getZsize() - z, HALF);
        if (chord == null) {
            return EMPTY;
        }
        double bottom = section.y + part.minY, top = section.y + part.maxY;
        double vu = plane.project(velocity.x, velocity.z);
        double grade = plane.project(slopeX, slopeZ);
        double extra = HALF * (abs(slopeX) + abs(slopeZ) - abs(grade));
        double rise = slopeX * part.getXsize() + slopeZ * part.getZsize();
        double low = min(0, rise), high = max(0, rise);
        double origin = x * slopeX + z * slopeZ;
        if (abs(grade) < 1e-12) {
            var cut = chord.box(bottom + clamp(origin - extra, low, high),
                                top + clamp(origin + extra, low, high),
                                HALF,
                                surface.friction(),
                                surface.gripSpeed(),
                                block);
            return new Box[]{cut.withVelocity(vu, velocity.y)};
        }
        // An oblique cut reaches the ends of the upper and lower faces at different points.
        // Interpolating between clamped endpoints would change the grade at every cell boundary.
        double from = (low - origin - extra) / grade, to = (high - origin + extra) / grade;
        double left = max(chord.enter() - HALF, min(from, to));
        double right = min(chord.exit() + HALF, max(from, to));
        if (left > right) {
            left = right = (left + right) * .5;
        }
        double lower = (low - origin + extra) / grade, upper = (high - origin - extra) / grade;
        double a = clamp(min(lower, upper), left, right), b = clamp(max(lower, upper), left, right);
        var result = new Box[3];
        int i = 0;
        for (double end : new double[]{a, b, right}) {
            double y0 = origin + grade * left, y1 = origin + grade * end;
            double minY = bottom + clamp(min(y0, y1) - extra, low, high);
            double maxY = top + clamp(max(y0, y1) + extra, low, high);
            // Use the analytic grade. Subtracting clamped heights can give a flat cap
            // a tiny nonzero slope and count the same impulse twice.
            double mid = (y0 + y1) * .5, delta = grade * (end - left);
            double lowerRise = mid - extra > low ? delta : 0;
            double upperRise = mid + extra < high ? delta : 0;
            result[i++] = new Box(left,
                                  minY,
                                  end,
                                  maxY,
                                  surface.friction(),
                                  surface.gripSpeed(),
                                  block).withRises(lowerRise, upperRise)
                                        .clipSides(chord.enter() + HALF, chord.exit() - HALF)
                                        .withVelocity(vu, velocity.y);
            left = end;
        }
        return result;
    }
}
