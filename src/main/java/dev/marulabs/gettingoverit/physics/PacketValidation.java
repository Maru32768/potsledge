package dev.marulabs.gettingoverit.physics;

public final class PacketValidation {
    public static final double MAX_STEP_DIST = HammerPhysics.MAX_POT_SPEED * .05 + .2;
    private static final double MAX_STEP_DIST_SQ = MAX_STEP_DIST * MAX_STEP_DIST;

    public record State(double x, double y, double z, float yaw, float angle, float length,
                        float targetU, float targetV, float impact, float scrape) {}

    public static boolean valid(State s, boolean driver, double x, double y, double z, float yaw) {
        if (!driver || !Double.isFinite(s.x) || !Double.isFinite(s.y) || !Double.isFinite(s.z)
                || !Float.isFinite(s.yaw) || !Float.isFinite(s.angle) || !Float.isFinite(s.length)
                || !Float.isFinite(s.targetU) || !Float.isFinite(s.targetV)
                || !Float.isFinite(s.impact) || !Float.isFinite(s.scrape)) return false;
        double dx = s.x - x, dy = s.y - y, dz = s.z - z;
        double turn = Math.abs(Math.IEEEremainder(s.yaw - yaw, 360));
        PlaneBasis plane = new PlaneBasis(s.yaw);
        boolean inPlane = turn > 1e-4 || Math.abs(dx * plane.nx() + dz * plane.nz()) < .01;
        return Math.abs(s.yaw) <= 180 && turn <= 105
                && inPlane
                && dx * dx + dy * dy + dz * dz <= MAX_STEP_DIST_SQ
                && Math.abs(s.angle) <= (float) Math.PI
                && s.length >= (float) PotPhysicsState.MIN && s.length <= (float) PotPhysicsState.MAX
                && Math.hypot(s.targetU, s.targetV - PotPhysicsState.CONTROL_CENTER_V) <= PotPhysicsState.CONTROL + 1e-6
                && s.impact >= 0 && s.impact <= 160 && s.scrape >= 0 && s.scrape <= 160;
    }
}
