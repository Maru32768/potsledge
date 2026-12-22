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

    public double cameraYaw() {
        return yawDeg + 180;
    }

    public double project(double x, double z) {
        return x * ux() + z * uz();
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
        if (exit - enter <= 2 * halfWidth) {
            double mid = (enter + exit) * .5;
            return new CollisionWorld.Box(mid, minY, mid, maxY, friction, gripSpeed, block);
        }
        return new CollisionWorld.Box(enter + halfWidth, minY, exit - halfWidth, maxY, friction, gripSpeed, block);
    }
}
