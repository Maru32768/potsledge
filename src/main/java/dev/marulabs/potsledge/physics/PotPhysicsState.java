package dev.marulabs.potsledge.physics;

public final class PotPhysicsState {
    public static final double WIDTH = .75, HEIGHT = .85, HEAD = .14;
    public static final double SHOULDER = 1.06, TORSO_WIDTH = .51, TORSO_TOP = 1.61;
    public static final double MIN = .89, MAX = 2.37;
    public static final double CONTROL = 2.8, CONTROL_CENTER_V = -.28;
    public static final double MAX_TILT = .9;
    // The fastest the plane turns while a turn key is held. The server allows a strike's plane this much a tick.
    public static final double MAX_SMOOTH_TURN_DEG_PER_SEC = 120.0;

    public double u, v, vu, vv, originX, originZ;
    public PlaneBasis plane;
    public double angle, omega, length = 1, extensionSpeed;
    public double targetU = 1, targetV;
    // How far the pot, the torso and the shoulder lean as one body about the middle of the pot's base, in
    // radians towards +u. The shapes that collide stay upright, and the shoulder moves sideways only: the
    // height it would lose is a few hundredths of a block, and a lean that could lift the hammer's weight
    // back up would be a source of energy.
    public double tilt, tiltSpeed;
    // What the pot's base stood on in the last substep: how far its middle was past the end of the faces
    // under it (towards +u), and how hard they pushed up.
    public double overhang, load, slopeAngle;
    // The mouse's smoothed speed in sensitivity-scaled counts per second.
    public double mouseSpeed;
    // The mouse's velocity in the same units, spread over a few substeps.
    public double mouseU, mouseV;

    public PotPhysicsState(double x, double y, double z, double yaw) {
        originX = x;
        v = y;
        originZ = z;
        plane = new PlaneBasis(normalizeYaw(yaw));
    }

    public PotPhysicsState copy() {
        var next = new PotPhysicsState(originX, v, originZ, plane.yawDeg());
        next.u = u;
        next.vu = vu;
        next.vv = vv;
        next.plane = plane;
        next.angle = angle;
        next.omega = omega;
        next.length = length;
        next.extensionSpeed = extensionSpeed;
        next.targetU = targetU;
        next.targetV = targetV;
        next.tilt = tilt;
        next.tiltSpeed = tiltSpeed;
        next.overhang = overhang;
        next.load = load;
        next.slopeAngle = slopeAngle;
        next.mouseSpeed = mouseSpeed;
        next.mouseU = mouseU;
        next.mouseV = mouseV;
        return next;
    }

    public static double normalizeYaw(double yaw) {
        double wrapped = Math.IEEEremainder(yaw, 360);
        return wrapped == -180 ? 180 : wrapped;
    }

    public double x() {
        return originX + u * plane.ux();
    }

    public double z() {
        return originZ + u * plane.uz();
    }

    public double headRelU() {
        return length * Math.cos(angle);
    }

    public double headRelV() {
        return length * Math.sin(angle);
    }

    // How far to the side a pot leaning by tilt carries the shoulder.
    public static double shoulderSide(double tilt) {
        return SHOULDER * Math.sin(tilt);
    }

    public double shoulderU() {
        return shoulderSide(tilt);
    }

    public double headU() {
        return u + shoulderU() + headRelU();
    }

    public double headV() {
        return v + SHOULDER + headRelV();
    }

    public float clampedLength() {
        return (float) Math.clamp(length, MIN, MAX);
    }

    public void setHeadOffset(double relU, double relV) {
        double r = Math.hypot(relU, relV);
        if (r < 1e-6) {
            length = MIN;
            angle = 0;
        } else {
            length = r;
            angle = Math.atan2(relV, relU);
            if (angle == -Math.PI) {
                angle = Math.PI;
            }
        }
    }

    public void setPlaneYaw(double newYawDeg) {
        PlaneBasis next = new PlaneBasis(normalizeYaw(newYawDeg));
        double vx = vu * plane.ux(), vz = vu * plane.uz();
        originX = x();
        originZ = z();
        u = 0;
        // The lean is a direction in the world like the speed, so only its part along the new plane stays.
        double along = Math.cos(Math.toRadians(next.yawDeg() - plane.yawDeg()));
        tilt *= along;
        tiltSpeed *= along;
        // The old slice has no information about the grade across it. fitToPlane reads
        // the new cut before the spring can use the support again.
        slopeAngle = 0;
        plane = next;
        vu = next.project(vx, vz);
    }

    public void rotateDegrees(double deltaDeg) {
        setPlaneYaw(plane.yawDeg() + deltaDeg);
    }

    public void snapCardinal(int direction) {
        if (direction == 0) {
            return;
        }
        double norm = ((plane.yawDeg() % 360) + 360) % 360;
        double q = norm / 90.0;
        long nearest = Math.round(q);
        long step = direction > 0 ? 1 : -1;
        long targetQuarter = Math.abs(norm - nearest * 90.0) < .5 ? nearest + step
                : (step > 0 ? (long) Math.ceil(q) : (long) Math.floor(q));
        setPlaneYaw(targetQuarter * 90.0);
    }

    public void aim(double x, double y) {
        double dy = y - CONTROL_CENTER_V;
        double scale = CONTROL / Math.max(CONTROL, Math.hypot(x, dy));
        targetU = x * scale;
        targetV = CONTROL_CENTER_V + dy * scale;
    }

    public void moveCursor(double du, double dv) {
        aim(targetU + du, targetV + dv);
    }
}
