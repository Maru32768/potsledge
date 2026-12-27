package dev.marulabs.potsledge.physics;

import org.junit.jupiter.api.Test;

import java.util.function.DoubleFunction;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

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
            if (frame * 6 % fps == 0) {
                at[frame * 6 / fps] = lag.y();
            }
        }
        return at;
    }

    @Test
    void catchesUpWithOneLongStepWithoutOvershooting() {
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

    @Test
    void theFrameRateDoesNotChangeThePath() {
        // A jump: up at 13 blocks a second against gravity, landing back on the floor.
        DoubleUnaryOperator jump = t -> Math.max(0, 13 * t - 12 * t * t);
        double[] at60 = heights(60, jump, OMEGA);
        assertTrue(at60[2] > .5, "camera barely rose: " + at60[2]);
        for (int fps : new int[]{30, 120, 144, 240}) {
            double[] other = heights(fps, jump, OMEGA);
            for (int i = 0; i < at60.length; i++) {
                assertEquals(at60[i], other[i], .005, fps + " FPS at " + i + "/6 s");
            }
        }
    }

    @Test
    void theTopSettingFixesTheCameraToTheShoulder() {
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

    @Test
    void aSnapClearsMotionAndAZeroLengthFrameDoesNotMoveTheTarget() {
        var lag = new CameraLag();
        lag.follow(4, 2, -8, OMEGA, .1, 1);
        lag.snap(5, -7, 3);
        lag.follow(64, -50, 41, CameraLag.FIXED, 0, 1);
        assertEquals(5, lag.x());
        assertEquals(-7, lag.y());
        assertEquals(3, lag.z());
        lag.follow(5, -7, 3, OMEGA, .05, 1);
        assertEquals(5, lag.x());
        assertEquals(-7, lag.y());
        assertEquals(3, lag.z());
    }

    @Test
    void leavingFixedFollowRetainsTheSameVelocityAcrossFrameRates() {
        var once = afterFixedFollow(1);
        var split = afterFixedFollow(5);
        assertEquals(once.x(), split.x(), 1e-12);
        assertEquals(once.y(), split.y(), 1e-12);
        assertEquals(once.z(), split.z(), 1e-12);
    }

    private static CameraLag afterFixedFollow(int frames) {
        var lag = new CameraLag();
        for (int frame = 1; frame <= frames; frame++) {
            double t = (double) frame / frames;
            lag.follow(2 * t, -t, 3 * t, CameraLag.FIXED, .1 / frames, 10);
        }
        lag.follow(3, -1.5, 4.5, OMEGA, .05, 10);
        assertTrue(lag.x() > 2 && lag.x() < 3);
        return lag;
    }

    @Test
    void theNearestZoomLimitsTheDistanceAlongTheWholeDiagonal() {
        var lag = new CameraLag();
        lag.follow(.576, -.768, 0, OMEGA, .005, .9);
        assertEquals(.576 - .9 * .6, lag.x(), 1e-12);
        assertEquals(-.768 + .9 * .8, lag.y(), 1e-12);
        assertEquals(0, lag.z());
    }

    @Test
    void zeroAllowedLagTracksTheShoulderAtRestAndInMotion() {
        var lag = new CameraLag();
        for (double height : new double[]{0, 2, -1}) {
            lag.follow(0, height, 0, OMEGA, .05, 0);
            assertEquals(height, lag.y());
        }
    }

    @Test
    void neverTrailsFurtherThanAllowed() {
        var lag = new CameraLag();
        lag.snap(0, 0, 0);
        for (int frame = 1; frame <= 120; frame++) {
            lag.follow(0, -30.0 * frame / 60, 0, OMEGA, 1 / 60.0, 2);
            assertTrue(lag.y() + 30.0 * frame / 60 <= 2 + 1e-9, "trailed " + (lag.y() + 30.0 * frame / 60));
        }
    }

    @Test
    void aJumpOfTheTargetIsEasedOverWithoutOvershooting() {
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

    // The camera's {x, y} at each whole second up to seconds while the shoulder follows path, a time every
    // tested frame rate lands on.
    private static double[][] path(int fps, DoubleFunction<double[]> path, double omega, double maxLag, int seconds) {
        var lag = new CameraLag();
        double[] start = path.apply(0);
        lag.snap(start[0], start[1], 0);
        double[][] at = new double[seconds + 1][];
        for (int frame = 1; frame <= fps * seconds; frame++) {
            double[] to = path.apply((double) frame / fps);
            lag.follow(to[0], to[1], 0, omega, 1.0 / fps, maxLag);
            if (frame % fps == 0) {
                at[frame / fps] = new double[]{lag.x(), lag.y()};
            }
        }
        return at;
    }

    @Test
    void theFrameRateDoesNotChangeAPathThatRunsIntoTheBound() {
        // Falling sideways, then straight down once the sideways motion stops after a second.
        DoubleFunction<double[]> fall = t -> new double[]{10 * Math.min(t, 1), -20 * t};
        double maxLag = .45 * 6.5;
        double[][] at60 = path(60, fall, OMEGA, maxLag, 2);
        for (int fps : new int[]{30, 120, 144, 240}) {
            double[][] other = path(fps, fall, OMEGA, maxLag, 2);
            for (int second = 1; second <= 2; second++) {
                assertEquals(at60[second][0], other[second][0], .005, fps + " FPS, x at " + second + " s");
                assertEquals(at60[second][1], other[second][1], .005, fps + " FPS, y at " + second + " s");
            }
        }
    }

    @Test
    void landingAfterAFallAtTheBoundDoesNotSinkBelowTheShoulder() {
        // {omega, how far it may trail, falling speed}: a slow camera at the default zoom, and the default
        // camera zoomed all the way in.
        for (double[] fall : new double[][]{{1, .45 * 6.5, 15}, {OMEGA, .45 * 2, 30}}) {
            var lag = new CameraLag();
            lag.snap(0, 0, 0);
            for (int frame = 1; frame <= 60 * 4; frame++) {
                double t = frame / 60.0, shoulder = -fall[2] * Math.min(t, 1);
                lag.follow(0, shoulder, 0, fall[0], 1 / 60.0, fall[1]);
                assertTrue(lag.y() >= shoulder - 1e-9,
                           "omega " + fall[0] + ": " + (shoulder - lag.y()) + " below at " + t + " s");
            }
        }
    }
}
