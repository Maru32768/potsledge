package dev.marulabs.gettingoverit.physics;

import dev.marulabs.gettingoverit.physics.CollisionWorld.Box;
import java.util.List;
import static dev.marulabs.gettingoverit.physics.PotPhysicsState.*;
import static java.lang.Math.*;

public final class HammerPhysics {
    public static final int STEPS = 16;
    public static final double STEP_DT = .05 / STEPS;
    public static final double MAX_POT_SPEED = 120.0;

    public record Impact(float speed, float scrape) {}

    private HammerPhysics() {}

    public static Impact substep(PotPhysicsState state, List<Box> terrain,
                                 double mouseCountsU, double mouseCountsV, PhysicsParams params) {
        throw new UnsupportedOperationException("not implemented");
    }

    public static void fitToPlane(PotPhysicsState state, CollisionWorld world) {
        var terrain = world.slice(state);
        double y = state.v + SHOULDER;
        double oldRelU = state.headRelU(), oldRelV = state.headRelV();
        if (!headBlocked(terrain, state.u + oldRelU, y + oldRelV)) return;
        for (int i = 0; i < 16; i++) {
            double angle = state.angle + ((i + 1) / 2) * (i % 2 == 0 ? 1 : -1) * PI / 8;
            double dx = cos(angle), dy = sin(angle);
            for (double r = clamp(state.length, MIN, MAX); r >= MIN; r = max(MIN, r - .05)) {
                double nu = dx * r, nv = dy * r;
                if (!headBlocked(terrain, state.u + nu, y + nv)) {
                    state.setHeadOffset(nu, nv);
                    state.extensionSpeed = 0;
                    state.omega = 0;
                    state.moveCursor(nu - oldRelU, nv - oldRelV);
                    return;
                }
                if (r == MIN) break;
            }
        }
    }

    private static boolean headBlocked(List<Box> terrain, double x, double y) {
        for (Box box : terrain) {
            if (x + HEAD > box.left() && x - HEAD < box.right()
                    && y + HEAD > box.bottom() && y - HEAD < box.top()) return true;
        }
        return false;
    }
}
