package dev.marulabs.potsledge.client;

import org.junit.jupiter.api.Test;

import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.*;

class RiderLookTest {
    private static final double EYES = 1.46;

    @Test
    void looksFromTheEyesTowardsTheHeadEvenWhenThePotLeans() {
        for (double tilt : new double[]{-MAX_TILT, 0, MAX_TILT}) {
            for (double length : new double[]{MIN, MAX}) {
                for (int deg = -180; deg <= 180; deg += 5) {
                    double angle = toRadians(deg);
                    var look = RiderLook.atHammer(angle, length, tilt, EYES);
                    double side = -sin(look.yaw()) * cos(look.pitch()), up = -sin(look.pitch());
                    double u = side * cos(tilt) + up * sin(tilt);
                    double v = up * cos(tilt) - side * sin(tilt);
                    double du = (SHOULDER - EYES) * sin(tilt) + length * cos(angle);
                    double dv = SHOULDER - EYES * cos(tilt) + length * sin(angle);
                    assertEquals(0, u * dv - v * du, 1e-6);
                    assertTrue(u * du + v * dv > 0);
                    assertTrue(cos(look.yaw()) * cos(look.pitch()) > cos(toRadians(56)));
                }
            }
        }
    }

    @Test
    void turnsSmoothlyThroughStraightUpAndDown() {
        for (double angle : new double[]{PI / 2, -PI / 2}) {
            var before = RiderLook.atHammer(angle - .001, MAX, 0, EYES);
            var after = RiderLook.atHammer(angle + .001, MAX, 0, EYES);
            assertTrue(before.yaw() * after.yaw() < 0);
            assertEquals(before.yaw(), after.yaw(), .01);
        }
    }
}
