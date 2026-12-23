package dev.marulabs.potsledge.physics;

import org.jetbrains.annotations.Nullable;

public record PlaneBasis(double yawDeg) {
    public double ux() {
        return Math.cos(Math.toRadians(yawDeg));
    }

    public double uz() {
        return Math.sin(Math.toRadians(yawDeg));
    }

    public double nx() {
        return -uz();
    }

    public double nz() {
        return ux();
    }

    public double project(double x, double z) {
        return x * ux() + z * uz();
    }

    // The stretch of u over which a shape halfWidth wide to each side of the plane overlaps a box.
    public record Chord(double enter, double exit) {
        // The box as the physics meets it: drawn in by halfWidth at both ends, and one line where the plane
        // only clips a corner.
        public CollisionWorld.Box box(double minY,
                                      double maxY,
                                      double halfWidth,
                                      double friction,
                                      double gripSpeed,
                                      int block) {
            if (exit - enter <= 2 * halfWidth) {
                double mid = (enter + exit) * .5;
                return new CollisionWorld.Box(mid, minY, mid, maxY, friction, gripSpeed, block);
            }
            return new CollisionWorld.Box(enter + halfWidth, minY, exit - halfWidth, maxY, friction, gripSpeed, block);
        }
    }

    @Nullable
    public CollisionWorld.Box sliceAabb(double minDx,
                                        double maxDx,
                                        double minDz,
                                        double maxDz,
                                        double minY,
                                        double maxY,
                                        double halfWidth,
                                        double friction,
                                        double gripSpeed,
                                        int block) {
        var chord = chord(minDx, maxDx, minDz, maxDz, halfWidth);
        return chord == null ? null : chord.box(minY, maxY, halfWidth, friction, gripSpeed, block);
    }

    @Nullable
    public Chord chord(double minDx, double maxDx, double minDz, double maxDz, double halfWidth) {
        double ux = ux(), uz = uz();
        double enter = Double.NEGATIVE_INFINITY, exit = Double.POSITIVE_INFINITY;
        if (Math.abs(ux) < 1e-12) {
            if (0 < minDx - halfWidth || 0 > maxDx + halfWidth) {
                return null;
            }
        } else {
            double a = (minDx - halfWidth) / ux, b = (maxDx + halfWidth) / ux;
            enter = Math.max(enter, Math.min(a, b));
            exit = Math.min(exit, Math.max(a, b));
        }
        if (Math.abs(uz) < 1e-12) {
            if (0 < minDz - halfWidth || 0 > maxDz + halfWidth) {
                return null;
            }
        } else {
            double a = (minDz - halfWidth) / uz, b = (maxDz + halfWidth) / uz;
            enter = Math.max(enter, Math.min(a, b));
            exit = Math.min(exit, Math.max(a, b));
        }
        if (enter >= exit - 1e-9) {
            return null;
        }
        return new Chord(enter, exit);
    }
}
