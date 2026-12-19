package dev.marulabs.gettingoverit.physics;

import dev.marulabs.gettingoverit.physics.CollisionWorld.Box;
import java.util.List;
import static dev.marulabs.gettingoverit.physics.PotPhysicsState.*;
import static java.lang.Math.*;

public final class HammerPhysics {
    public static final int STEPS = 16;
    public static final double STEP_DT = .05 / STEPS;
    public static final double MAX_POT_SPEED = 120.0;

    // A frame's counts arrive split over however many substeps that frame ran, one or two at 240 FPS, so the
    // counts of one substep jump even while the mouse moves evenly. Spreading them over this long first
    // keeps the gain, which is not linear in the speed, from seeing those jumps.
    private static final double MOUSE_LAG = .01;
    private static final double MOUSE_SMOOTHING = .006;
    // The cursor's direction means nothing at the shoulder, so the swing fades out between these distances.
    private static final double SWING_FADE_START = .1, SWING_FADE_END = .4;
    private static final double OPPOSITE = .1;
    // How sharply reaching out waits for the shaft to face the cursor. A hammer swung under the pot stays
    // short until it has come round; one that reached out early would plant its head and vault the pot away.
    private static final double EXTEND_FOCUS = 8;
    // The mouse speed (sensitivity-scaled counts per second) from which the cursor is held by cursorPinMoving
    // instead of cursorPin; slower than any deliberate stroke, so only a resting mouse counts as still.
    private static final double PIN_MOVING_SPEED = 1000;

    // strikeBlock and scrapeBlock are the Box.block of the faces that gave speed and scrape; potSpeed is how
    // fast the pot and torso met terrain.
    public record Impact(float speed, float scrape, int strikeBlock, int scrapeBlock, float potSpeed) {}

    private HammerPhysics() {}

    public static Impact substep(PotPhysicsState state, List<Box> terrain,
                                 double mouseCountsU, double mouseCountsV, PhysicsParams params) {
        double dt = STEP_DT;
        // One bad report from the mouse would otherwise turn the whole state into NaN for good.
        if (!Double.isFinite(mouseCountsU + mouseCountsV)) mouseCountsU = mouseCountsV = 0;
        double spread = -expm1(-dt / MOUSE_LAG);
        state.mouseU += (mouseCountsU * params.mouseSensitivity() / dt - state.mouseU) * spread;
        state.mouseV += (mouseCountsV * params.mouseSensitivity() / dt - state.mouseV) * spread;
        double moveU = state.mouseU * dt, moveV = state.mouseV * dt;
        state.mouseSpeed += (hypot(moveU, moveV) / dt - state.mouseSpeed) * -expm1(-dt / MOUSE_SMOOTHING);
        // The steep power leaves slow strokes proportional to their counts and lets only a flick fling the
        // cursor far.
        double quick = min(1, state.mouseSpeed / params.cursorGainSpeed());
        double gain = params.cursorSlowGain()
                + (params.cursorFastGain() - params.cursorSlowGain()) * quick * quick * sqrt(quick);
        state.moveCursor(moveU * gain / 1000, moveV * gain / 1000);

        double length = state.length, cos = cos(state.angle), sin = sin(state.angle);
        double distance = hypot(state.targetU, state.targetV);
        double near = smoothstep((distance - SWING_FADE_START) / (SWING_FADE_END - SWING_FADE_START));
        double error = near > 0 ? IEEEremainder(atan2(state.targetV, state.targetU) - state.angle, 2 * PI) : 0;
        // Straight across the shoulder both ways round are equally long and rounding would pick one, so the
        // hammer goes underneath.
        if (abs(error) > PI - OPPOSITE) error = copySign(abs(error), -cos);
        double maxSwing = toRadians(params.swingSpeed());
        // Below swingSoft the pull fades with the error, so the head eases onto the cursor instead of snapping.
        double swing = clamp(params.swingGain() * error * min(1, abs(error) / params.swingSoft()), -maxSwing, maxSwing)
                * near;
        double facing = 1 - near * (1 - cos(error));
        double reach = (distance - length) / params.extendReach();
        // The square is flat near the cursor, so the head settles there without the motor's force chattering,
        // and still saturates when it is far. A cursor behind the shoulder pulls the hammer in instead, so
        // it swings across short and reaches out only once it faces the cursor.
        double extend = (facing >= 0 ? clamp(reach * abs(reach), -1, 1) : -1)
                * (reach > 0 && facing > 0 ? pow(facing, EXTEND_FOCUS) : facing * facing) * params.extendSpeed();

        var solver = new Solver(terrain, params.bodyMass(), params.hammerBalance(), dt);
        solver.place(Solver.BODY, state.u, state.v, state.vu, state.vv);
        solver.place(Solver.HAMMER, state.headU(), state.headV(),
                state.vu + state.extensionSpeed * cos - state.omega * length * sin,
                state.vv + state.extensionSpeed * sin + state.omega * length * cos);
        Impact impact = solver.step(cos, sin, length, swing * length, params.swingForce() * dt,
                extend, params.extendForce() * dt, params);

        double du = solver.px[Solver.BODY] - state.u, dv = solver.py[Solver.BODY] - state.v;
        state.u = solver.px[Solver.BODY];
        state.v = solver.py[Solver.BODY];
        state.vu = solver.vx[Solver.BODY];
        state.vv = solver.vy[Solver.BODY];
        state.setHeadOffset(solver.px[Solver.HAMMER] - state.u, solver.py[Solver.HAMMER] - state.v - SHOULDER);
        // Only a pose that was already outside the travel can still be; anything smaller than that is rounding.
        if (abs(state.length - clamp(state.length, MIN, MAX)) < 1e-9) state.length = clamp(state.length, MIN, MAX);
        double relU = solver.vx[Solver.HAMMER] - state.vu, relV = solver.vy[Solver.HAMMER] - state.vv;
        cos = cos(state.angle);
        sin = sin(state.angle);
        state.extensionSpeed = relU * cos + relV * sin;
        state.omega = (relV * cos - relU * sin) / state.length;

        // A cursor pinned to the world shifts against the body's own motion before it drifts back to the head.
        // Only a cursor near the head drifts: one flung far ahead stays there until the head has swung most of
        // the way to it.
        double moving = min(1, state.mouseSpeed / PIN_MOVING_SPEED);
        double pin = params.cursorPin() + (params.cursorPinMoving() - params.cursorPin()) * moving;
        double cursorU = state.targetU - du * pin, cursorV = state.targetV - dv * pin;
        double gapU = state.headRelU() - cursorU, gapV = state.headRelV() - cursorV;
        double far = (gapU * gapU + gapV * gapV) / (params.cursorReturnReach() * params.cursorReturnReach());
        double back = -expm1(-params.cursorReturn() * exp(-far) * dt);
        state.aim(cursorU + gapU * back, cursorV + gapV * back);
        return impact;
    }

    private static double smoothstep(double x) {
        double t = clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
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
