package dev.marulabs.gettingoverit.physics;

import static org.junit.jupiter.api.Assertions.*;
import java.util.function.DoubleUnaryOperator;
import org.junit.jupiter.api.Test;

class CameraLagTest {
    private static final double OMEGA = PhysicsParams.DEFAULT.cameraFollow();

    // The camera's height at each sixth of a second, a time every tested frame rate lands on, while the
    // shoulder's height follows path.
    private static double[] heights(int fps, DoubleUnaryOperator path, double omega) {
        var lag = new CameraLag();
        lag.snap(0, path.applyAsDouble(0), 0);
        double[] at = new double[7];
        for (int frame = 1; frame <= fps; frame++) {
            lag.follow(0, path.applyAsDouble((double) frame / fps), 0, omega, 1.0 / fps, Double.POSITIVE_INFINITY);
            if (frame * 6 % fps == 0) at[frame * 6 / fps] = lag.y();
        }
        return at;
    }

    @Test void catchesUpWithOneLongStepWithoutOvershooting() {
        var lag = new CameraLag();
        lag.snap(0, 0, 0);
        double previous = 0;
        for (int frame = 1; frame <= 60; frame++) {
            lag.follow(5, 0, 0, OMEGA, 1 / 60.0, Double.POSITIVE_INFINITY);
            assertTrue(lag.x() >= previous && lag.x() <= 5, "at frame " + frame + ": " + lag.x());
            previous = lag.x();
        }
        assertEquals(5, lag.x(), .05);
    }

    @Test void theFrameRateDoesNotChangeThePath() {
        // A jump: up at 13 blocks a second against gravity, landing back on the floor.
        DoubleUnaryOperator jump = t -> Math.max(0, 13 * t - 12 * t * t);
        double[] at60 = heights(60, jump, OMEGA);
        assertTrue(at60[2] > .5, "camera barely rose: " + at60[2]);
        for (int fps : new int[]{30, 120, 144, 240}) {
            double[] other = heights(fps, jump, OMEGA);
            for (int i = 0; i < at60.length; i++) assertEquals(at60[i], other[i], .005, fps + " FPS at " + i + "/6 s");
        }
    }

    @Test void theTopSettingFixesTheCameraToTheShoulder() {
        var lag = new CameraLag();
        lag.snap(0, 0, 0);
        for (int frame = 1; frame <= 30; frame++) {
            double t = frame / 60.0;
            lag.follow(3 * t, 13 * t - 12 * t * t, -t, CameraLag.FIXED, 1 / 60.0, Double.POSITIVE_INFINITY);
            assertEquals(3 * t, lag.x());
            assertEquals(13 * t - 12 * t * t, lag.y());
            assertEquals(-t, lag.z());
        }
    }

    @Test void neverTrailsFurtherThanAllowed() {
        var lag = new CameraLag();
        lag.snap(0, 0, 0);
        for (int frame = 1; frame <= 120; frame++) {
            lag.follow(0, -30.0 * frame / 60, 0, OMEGA, 1 / 60.0, 2);
            assertTrue(lag.y() + 30.0 * frame / 60 <= 2 + 1e-9, "trailed " + (lag.y() + 30.0 * frame / 60));
        }
    }

    @Test void aJumpOfTheTargetIsEasedOverWithoutOvershooting() {
        var lag = new CameraLag();
        lag.snap(0, 0, 0);
        lag.retarget(1, 0, 0);
        double previous = 0;
        for (int frame = 1; frame <= 60; frame++) {
            lag.follow(1, 0, 0, OMEGA, 1 / 60.0, 2);
            assertTrue(lag.x() >= previous && lag.x() <= 1, "at frame " + frame + ": " + lag.x());
            previous = lag.x();
        }
        assertEquals(1, lag.x(), .01);
    }
}
