package dev.marulabs.potsledge.physics;

import static java.lang.Math.exp;
import static java.lang.Math.sqrt;

// Eases a point onto a moving target as a critically damped spring of natural frequency omega, so it never
// overshoots. Each update takes the target to have moved in a straight line since the last one and solves
// that exactly, which keeps the path the same however the time is cut into frames.
public final class CameraLag {
    // From this omega up the point is the target itself.
    public static final double FIXED = 30;

    private final double[] position = new double[3], velocity = new double[3], target = new double[3];
    private final double[] shown = new double[3];

    public double x() {
        return shown[0];
    }

    public double y() {
        return shown[1];
    }

    public double z() {
        return shown[2];
    }

    public void snap(double x, double y, double z) {
        double[] at = {x, y, z};
        for (int i = 0; i < 3; i++) {
            position[i] = target[i] = shown[i] = at[i];
            velocity[i] = 0;
        }
    }

    // The target jumped: the point eases over to where it went instead of taking the jump for motion.
    public void retarget(double x, double y, double z) {
        target[0] = x;
        target[1] = y;
        target[2] = z;
    }

    // maxLag bounds how far the point shown may trail, so a long fall cannot carry the target off the screen.
    // The spring itself runs free: cutting it short would leave it a speed that depends on how often it was
    // cut and can carry it past the target once that stops.
    public void follow(double x, double y, double z, double omega, double dt, double maxLag) {
        if (!(dt > 0)) {
            return;
        }
        double[] next = {x, y, z};
        double decay = exp(-omega * dt), lag = 0;
        for (int i = 0; i < 3; i++) {
            double drift = (next[i] - target[i]) / dt;
            if (omega >= FIXED) {
                position[i] = next[i];
                velocity[i] = drift;
            } else {
                // Relative to the target the spring settles 2 * drift / omega behind it; what is left decays.
                double behind = 2 * drift / omega;
                double offset = position[i] - target[i] + behind, speed = velocity[i] - drift;
                double grow = speed + omega * offset;
                position[i] = next[i] - behind + (offset + grow * dt) * decay;
                velocity[i] = drift + (speed - omega * grow * dt) * decay;
            }
            target[i] = next[i];
            lag += (position[i] - target[i]) * (position[i] - target[i]);
        }
        double scale = lag > maxLag * maxLag ? maxLag / sqrt(lag) : 1;
        for (int i = 0; i < 3; i++) {
            shown[i] = target[i] + (position[i] - target[i]) * scale;
        }
    }
}
