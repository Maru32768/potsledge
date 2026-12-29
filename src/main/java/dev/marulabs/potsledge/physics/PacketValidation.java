package dev.marulabs.potsledge.physics;

import org.jetbrains.annotations.Nullable;

import java.util.function.DoubleSupplier;

public final class PacketValidation {
    public static final double MAX_STEP_DIST = HammerPhysics.MAX_POT_SPEED * .05 + .2;
    private static final double MAX_STEP_DIST_SQ = MAX_STEP_DIST * MAX_STEP_DIST;
    // A platform moving four blocks from its center in a 20-tick cycle travels at most 1.26 per tick.
    private static final double MAX_CARRIED_STEP = MAX_STEP_DIST + 1.26;
    // The weakest blow of the head, in blocks per second, that counts as a strike and not a scrape.
    public static final float STRIKE_THRESHOLD = 4f;
    // A tick of smooth turning, with room for the rounding of yaws sent as floats.
    private static final double MAX_TICK_TURN = PotPhysicsState.MAX_SMOOTH_TURN_DEG_PER_SEC * 0.05 + 0.01;

    public record Strike(double x, double y, double z, float yaw, int step) {
        public static Strike at(PotPhysicsState state, int step) {
            double reach = state.shoulderU() + state.headRelU();
            return new Strike(state.x() + reach * state.plane.ux(),
                              state.headV(),
                              state.z() + reach * state.plane.uz(),
                              (float) state.plane.yawDeg(),
                              step);
        }

        public boolean matchesPose(float previousYaw, State end) {
            if (step < 1 || step > HammerPhysics.STEPS || !Float.isFinite(yaw) || Math.abs(yaw) > 180) {
                return false;
            }
            if (step < HammerPhysics.STEPS) {
                // A cardinal snap can fall on either side of the blow. Smooth turning covers at most 6° per tick.
                return Math.abs(Math.IEEEremainder(yaw - previousYaw, 360)) <= MAX_TICK_TURN
                        || Math.abs(Math.IEEEremainder(yaw - end.yaw, 360)) <= MAX_TICK_TURN;
            }
            var plane = new PlaneBasis(yaw);
            double side = PotPhysicsState.shoulderSide(end.tilt) + end.length * Math.cos(end.angle);
            double height = PotPhysicsState.SHOULDER + end.length * Math.sin(end.angle);
            return yaw == end.yaw && Math.abs(x - end.x - side * plane.ux()) < .025
                    && Math.abs(z - end.z - side * plane.uz()) < .025 && Math.abs(y - end.y - height) < .025;
        }
    }

    // impact, scrape, block and potSpeed are the loudest of the synced substeps' HammerPhysics.Impact; tilt is
    // PotPhysicsState.tilt.
    public record State(double x, double y, double z, float yaw, float angle, float length, float targetU,
            float targetV, float impact, float scrape, int block, float potSpeed, float tilt, @Nullable Strike strike) {
        public State(double x,
                     double y,
                     double z,
                     float yaw,
                     float angle,
                     float length,
                     float targetU,
                     float targetV,
                     float impact,
                     float scrape,
                     int block,
                     float potSpeed,
                     float tilt) {
            this(x, y, z, yaw, angle, length, targetU, targetV, impact, scrape, block, potSpeed, tilt, null);
        }

        public State(double x,
                     double y,
                     double z,
                     float yaw,
                     float angle,
                     float length,
                     float targetU,
                     float targetV,
                     float impact,
                     float scrape,
                     int block,
                     float potSpeed) {
            this(x, y, z, yaw, angle, length, targetU, targetV, impact, scrape, block, potSpeed, 0);
        }

        public State(double x,
                     double y,
                     double z,
                     float yaw,
                     float angle,
                     float length,
                     float targetU,
                     float targetV,
                     float impact,
                     float scrape) {
            this(x, y, z, yaw, angle, length, targetU, targetV, impact, scrape, 0, 0);
        }

        boolean finite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Float.isFinite(yaw)
                    && Float.isFinite(angle) && Float.isFinite(length) && Float.isFinite(targetU)
                    && Float.isFinite(targetV) && Float.isFinite(impact) && Float.isFinite(scrape)
                    && Float.isFinite(potSpeed) && Float.isFinite(tilt);
        }
    }

    public static boolean valid(State s, boolean driver, double x, double y, double z, float yaw) {
        return valid(s, driver, x, y, z, yaw, () -> 0);
    }

    public static boolean valid(State s,
                                boolean driver,
                                double x,
                                double y,
                                double z,
                                float yaw,
                                DoubleSupplier surfaceTravel) {
        if (!driver || !s.finite()) {
            return false;
        }
        double dx = s.x - x, dy = s.y - y, dz = s.z - z;
        double distanceSq = dx * dx + dy * dy + dz * dz;
        double limit = MAX_STEP_DIST;
        if (distanceSq > MAX_STEP_DIST_SQ && distanceSq <= MAX_CARRIED_STEP * MAX_CARRIED_STEP) {
            limit = Math.min(MAX_CARRIED_STEP, limit + surfaceTravel.getAsDouble());
        }
        double turn = Math.abs(Math.IEEEremainder(s.yaw - yaw, 360));
        PlaneBasis plane = new PlaneBasis(s.yaw);
        boolean inPlane = turn > 1e-4 || Math.abs(dx * plane.nx() + dz * plane.nz()) < .01;
        return Math.abs(s.yaw) <= 180 && turn <= 105 && inPlane && distanceSq <= limit * limit
                && Math.abs(s.angle) <= (float) Math.PI && s.length >= (float) PotPhysicsState.MIN
                && s.length <= (float) PotPhysicsState.MAX
                && Math.hypot(s.targetU, s.targetV - PotPhysicsState.CONTROL_CENTER_V) <= PotPhysicsState.CONTROL + 1e-6
                && s.impact >= 0 && s.impact <= 160 && s.scrape >= 0 && s.scrape <= 160 && s.potSpeed >= 0
                && s.potSpeed <= 160 && s.block >= 0 && Math.abs(s.tilt) <= (float) PotPhysicsState.MAX_TILT;
    }

    // The lean reaches other viewers as the entity's pitch, which vanilla sends in 256ths of a turn, rounded
    // down. A pitch already on that grid arrives as it left, so a pot that has come upright from the far
    // side reads as upright and not as one step short of it.
    public static float pitchOf(float tilt) {
        return Math.round(Math.toDegrees(tilt) * 256 / 360) * (360f / 256);
    }

    public static float tiltOf(float pitch) {
        float limit = (float) PotPhysicsState.MAX_TILT;
        return Math.clamp((float) Math.toRadians(pitch), -limit, limit);
    }
}
