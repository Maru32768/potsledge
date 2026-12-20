package dev.marulabs.gettingoverit.client;

import static dev.marulabs.gettingoverit.physics.PotPhysicsState.SHOULDER;
import static java.lang.Math.*;

public record RiderLook(float yaw, float pitch) {
    public static RiderLook atHammer(double angle, double length, double tilt, double eyeHeight) {
        double u = SHOULDER * sin(tilt) + length * cos(angle);
        double v = SHOULDER + length * sin(angle);
        // The model rolls with the pot after yaw and pitch, so aim in the rider's upright frame.
        double side = u * cos(tilt) - v * sin(tilt);
        double up = u * sin(tilt) + v * cos(tilt) - eyeHeight;
        // Aiming slightly towards the camera keeps the face visible and limits the neck's turn
        // to about 55 degrees, even at full reach.
        double forward = hypot(.65, .7 * hypot(side, up));
        return new RiderLook((float) atan2(-side, forward), (float) atan2(-up, hypot(side, forward)));
    }
}
