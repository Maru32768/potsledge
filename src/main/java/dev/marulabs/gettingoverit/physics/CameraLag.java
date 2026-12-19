package dev.marulabs.gettingoverit.physics;

import static java.lang.Math.exp;
import static java.lang.Math.sqrt;

// Eases a point onto a moving target as a critically damped spring of natural frequency omega, so it never
// overshoots. Each update takes the target to have moved in a straight line since the last one and solves
// that exactly, which keeps the path the same however the time is cut into frames.
public final class CameraLag {
    // From this omega up the point is the target itself.
    public static final double FIXED = 30;

    private final double[] position = new double[3], velocity = new double[3], target = new double[3];

    public double x() { return position[0]; }
    public double y() { return position[1]; }
    public double z() { return position[2]; }

    public void snap(double x, double y, double z) {
        double[] at = {x, y, z};
        for (int i = 0; i < 3; i++) {
            position[i] = target[i] = at[i];
            velocity[i] = 0;
        }
    }

    // The target jumped: the point eases over to where it went instead of taking the jump for motion.
    public void retarget(double x, double y, double z) {
        target[0] = x;
        target[1] = y;
        target[2] = z;
    }

    // maxLag bounds how far the point may trail, so a long fall cannot carry the target off the screen.
    public void follow(double x, double y, double z, double omega, double dt, double maxLag) {
        if (!(dt > 0)) return;
        double[] next = {x, y, z}, drift = new double[3];
        double decay = exp(-omega * dt), lag = 0;
        for (int i = 0; i < 3; i++) {
            drift[i] = (next[i] - target[i]) / dt;
            if (omega >= FIXED) {
                position[i] = next[i];
                velocity[i] = drift[i];
            } else {
                // Relative to the target the spring settles 2 * drift / omega behind it; what is left decays.
                double behind = 2 * drift[i] / omega;
                double offset = position[i] - target[i] + behind, speed = velocity[i] - drift[i];
                double grow = speed + omega * offset;
                position[i] = next[i] - behind + (offset + grow * dt) * decay;
                velocity[i] = drift[i] + (speed - omega * grow * dt) * decay;
            }
            target[i] = next[i];
            lag += (position[i] - target[i]) * (position[i] - target[i]);
        }
        lag = sqrt(lag);
        if (lag <= maxLag) return;
        for (int i = 0; i < 3; i++) {
            position[i] = target[i] + (position[i] - target[i]) * maxLag / lag;
            velocity[i] = drift[i];
        }
    }
}
