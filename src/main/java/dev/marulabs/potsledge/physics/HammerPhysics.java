package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;

import java.util.List;

import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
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
    // The body's radius of gyration about the middle of the pot's base, in blocks: with the default rocking
    // radius it makes a pot standing on its own weight take about a quarter of a second to settle.
    private static final double GYRATION = .29;

    // strikeBlock and scrapeBlock are the Box.block of the faces that gave speed and scrape; potSpeed is how
    // fast the pot and torso met terrain.
    public record Impact(float speed, float scrape, int strikeBlock, int scrapeBlock, float potSpeed) {
    }

    private HammerPhysics() {
    }

    public static Impact substep(PotPhysicsState state,
                                 List<Box> terrain,
                                 double mouseCountsU,
                                 double mouseCountsV,
                                 PhysicsParams params) {
        return substepWithSolver(state, terrain, mouseCountsU, mouseCountsV, params).impact;
    }

    // The whole substep, handing back the solver it ran so that a test can read the contacts it settled on.
    static Solver substepWithSolver(PotPhysicsState state,
                                    List<Box> terrain,
                                    double mouseCountsU,
                                    double mouseCountsV,
                                    PhysicsParams params) {
        double dt = STEP_DT;
        double rateU = mouseCountsU * params.mouseSensitivity() / dt;
        double rateV = mouseCountsV * params.mouseSensitivity() / dt;
        // Even finite counts can overflow the squared motion used to split a wall push and poison later frames.
        if (!Double.isFinite(rateU * rateU + rateV * rateV)) {
            rateU = rateV = 0;
        }
        double spread = -expm1(-dt / MOUSE_LAG);
        state.mouseU += (rateU - state.mouseU) * spread;
        state.mouseV += (rateV - state.mouseV) * spread;
        double moveU = state.mouseU * dt, moveV = state.mouseV * dt;
        state.mouseSpeed += (hypot(moveU, moveV) / dt - state.mouseSpeed) * -expm1(-dt / MOUSE_SMOOTHING);
        // The steep power leaves slow strokes proportional to their counts and lets only a flick fling the
        // cursor far.
        double quick = min(1, state.mouseSpeed / params.cursorGainSpeed());
        double gain = params.cursorSlowGain()
                + (params.cursorFastGain() - params.cursorSlowGain()) * quick * quick * sqrt(quick);
        state.moveCursor(moveU * gain / 1000, moveV * gain / 1000);

        // How much of the body's motion the cursor stays behind by, pinned to the world.
        double moving = min(1, state.mouseSpeed / PIN_MOVING_SPEED);
        double pin = params.cursorPin() + (params.cursorPinMoving() - params.cursorPin()) * moving;
        double headRelU = state.headRelU();
        lean(state, state.slopeAngle, terrain, params, dt);
        // The cursor is measured from the shoulder, which moves as the pot leans. It is left behind as far as
        // the head is, here and not after the solve, so the motors see no gap that the lean alone opened.
        if (state.headRelU() != headRelU) {
            state.aim(state.targetU + (state.headRelU() - headRelU) * pin, state.targetV);
        }

        Solver solver = solveSubstep(state, terrain, moveU, moveV, params);

        double du = solver.px[Solver.BODY] - state.u, dv = solver.py[Solver.BODY] - state.v;
        state.u = solver.px[Solver.BODY];
        state.v = solver.py[Solver.BODY];
        state.vu = solver.vx[Solver.BODY];
        state.vv = solver.vy[Solver.BODY];
        state.overhang = solver.overhang;
        state.load = solver.load;
        state.slopeAngle = solver.slopeAngle;
        state.setHeadOffset(solver.px[Solver.HAMMER] - state.u - state.shoulderU(),
                            solver.py[Solver.HAMMER] - state.v - SHOULDER);
        // Only a pose that was already outside the travel can still be; anything smaller than that is rounding.
        if (abs(state.length - clamp(state.length, MIN, MAX)) < max(1e-9, solver.travelTolerance())) {
            state.length = clamp(state.length, MIN, MAX);
        }
        double relU = solver.vx[Solver.HAMMER] - state.vu, relV = solver.vy[Solver.HAMMER] - state.vv;
        double cos = cos(state.angle), sin = sin(state.angle);
        state.extensionSpeed = relU * cos + relV * sin;
        state.omega = (relV * cos - relU * sin) / state.length;

        // A cursor pinned to the world shifts against the body's own motion before it drifts back to the head.
        // Only a cursor near the head drifts: one flung far ahead stays there until the head has swung most of
        // the way to it.
        double cursorU = state.targetU - du * pin, cursorV = state.targetV - dv * pin;
        double gapU = state.headRelU() - cursorU, gapV = state.headRelV() - cursorV;
        double far = (gapU * gapU + gapV * gapV) / (params.cursorReturnReach() * params.cursorReturnReach());
        double back = -expm1(-params.cursorReturn() * exp(-far) * dt);
        state.aim(cursorU + gapU * back, cursorV + gapV * back);
        return solver;
    }

    // What the motors want of the hammer for the cursor and the pose the state is in, and the solve of the
    // two masses against the terrain for it. (moveU, moveV) is how far the mouse moved in this substep. The
    // state is only read.
    static Solver solveSubstep(PotPhysicsState state,
                               List<Box> terrain,
                               double moveU,
                               double moveV,
                               PhysicsParams params) {
        double dt = STEP_DT;
        double length = state.length, cos = cos(state.angle), sin = sin(state.angle);
        double distance = hypot(state.targetU, state.targetV);
        double near = smoothstep((distance - SWING_FADE_START) / (SWING_FADE_END - SWING_FADE_START));
        double error = near > 0 ? IEEEremainder(atan2(state.targetV, state.targetU) - state.angle, 2 * PI) : 0;
        // Straight across the shoulder both ways round are equally long and rounding would pick one, so the
        // hammer goes underneath.
        if (abs(error) > PI - OPPOSITE) {
            error = copySign(abs(error), -cos);
        }
        double maxSwing = toRadians(params.swingSpeed());
        // Below swingSoft the pull fades with the error, so the head eases onto the cursor instead of snapping.
        double swing = clamp(params.swingGain() * error * min(1, abs(error) / params.swingSoft()),
                             -maxSwing,
                             maxSwing) * near;
        double facing = 1 - near * (1 - cos(error));
        double reach = distance - length;
        // The square is flat near the cursor, so the head settles there without the motor's force chattering,
        // and still saturates when it is far. A cursor behind the shoulder pulls the hammer in instead, so
        // it swings across short and reaches out only once it faces the cursor.
        double extend = (facing >= 0 ? extensionDemand(reach, params) : -1) * (reach > 0 && facing > 0
                ? pow(facing, EXTEND_FOCUS) : facing * facing) * params.extendSpeed();

        double gapX = state.targetU - length * cos, gapY = state.targetV - length * sin;
        double wallSpeed = extensionDemand(gapX, params) * params.extendSpeed();
        double wallWeight = horizontalShare(gapX, gapY);
        // At the rim of the cursor circle even a straight push bends towards the centre.
        if (moveU * gapX > 0) {
            wallWeight = max(wallWeight, horizontalShare(moveU, moveV));
        }

        var solver = new Solver(terrain, params.bodyMass(), params.hammerBalance(), state.shoulderU(), dt);
        solver.place(Solver.BODY, state.u, state.v, state.vu, state.vv);
        solver.place(Solver.HAMMER,
                     state.headU(),
                     state.headV(),
                     state.vu + state.extensionSpeed * cos - state.omega * length * sin,
                     state.vv + state.extensionSpeed * sin + state.omega * length * cos);
        solver.step(cos,
                    sin,
                    length,
                    swing * length,
                    params.swingForce() * dt,
                    extend,
                    params.extendForce() * dt,
                    wallSpeed,
                    wallWeight,
                    params);
        return solver;
    }

    // The pot rocks on its base as a critically damped spring, stepped exactly. The load on the base drives
    // it over the end of the face it hangs past (or onto a face sloping up towards +u by slope radians) and
    // also stiffens it, as the weight on a round bottom does; the rider's balance rights it on top of that,
    // and alone when nothing carries the pot.
    static void lean(PotPhysicsState state, double slope, List<Box> terrain, PhysicsParams params, double dt) {
        // No more than the weight it stands with: the blow of a landing would otherwise throw the pot over
        // further than it comes to rest, and it would rock back.
        double standing = (params.bodyMass() + 1) * params.gravity();
        double weight = clamp(state.load, 0, standing) / (params.bodyMass() * GYRATION * GYRATION);
        double stiffness = weight * params.tiltRock() + params.tiltRighting() * params.tiltRighting();
        double rest = stiffness > 0 ? weight * (state.overhang - params.tiltRock() * slope) / stiffness : 0;
        double omega = sqrt(stiffness), decay = exp(-omega * dt);
        double offset = state.tilt - rest, grow = state.tiltSpeed + omega * offset;
        double tilt = clamp(rest + (offset + grow * dt) * decay, -MAX_TILT, MAX_TILT);
        double speed = (state.tiltSpeed - omega * grow * dt) * decay;
        // Held at the limit, the pot has stopped: speed kept there would hold it over after the push ends.
        if (abs(tilt) == MAX_TILT && speed * tilt > 0) {
            speed = 0;
        }
        if (tilt == state.tilt) {
            state.tiltSpeed = speed;
            return;
        }
        // The head is a mass of its own: it keeps its place and its speed while the shoulder moves away under
        // the shaft. Where that would take the shaft outside its travel the head follows sideways instead,
        // which lifts no weight, so leaning never adds energy.
        double headU = state.headU(), headV = state.headV();
        double relU = state.extensionSpeed * cos(state.angle) - state.omega * state.length * sin(state.angle);
        double relV = state.extensionSpeed * sin(state.angle) + state.omega * state.length * cos(state.angle);
        double shoulder = state.u + shoulderSide(tilt), up = state.headRelV();
        double side = headU - shoulder, reach = hypot(side, up);
        // Only a head that has to move can run into a block; one that stays may be touching a wall.
        if (reach < MIN || reach > MAX) {
            reach = clamp(reach, MIN, MAX);
            side = copySign(sqrt(max(0, reach * reach - up * up)), side);
            for (Box box : terrain) {
                if (headV + HEAD <= box.bottom() + 1e-7 || headV - HEAD >= box.top() - 1e-7) {
                    continue;
                }
                if (box.needsClip()) {
                    if (new TerrainClip().hit(box,
                                              headU - HEAD,
                                              headV - HEAD,
                                              headU + HEAD,
                                              headV + HEAD,
                                              shoulder + side - headU,
                                              0)) {
                        state.tiltSpeed = 0;
                        return;
                    }
                    continue;
                }
                boolean right = shoulder + side > headU;
                double room = right ? box.left() - (headU + HEAD) : headU - HEAD - box.right();
                if (room >= -1e-7 && room < abs(shoulder + side - headU)) {
                    // A block beside the head is in its way, so the shaft cannot follow the shoulder: the
                    // pot stays as it is.
                    state.tiltSpeed = 0;
                    return;
                }
            }
        }
        state.tilt = tilt;
        state.tiltSpeed = speed;
        state.setHeadOffset(side, up);
        state.extensionSpeed = relU * cos(state.angle) + relV * sin(state.angle);
        state.omega = (relV * cos(state.angle) - relU * sin(state.angle)) / state.length;
    }

    private static double extensionDemand(double gap, PhysicsParams params) {
        double reach = gap / params.extendReach();
        return clamp(reach * abs(reach), -1, 1);
    }

    private static double horizontalShare(double x, double y) {
        double x2 = x * x;
        return x2 == 0 ? 0 : x2 / (x2 + y * y);
    }

    private static double smoothstep(double x) {
        double t = clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
    }

    public static void fitToPlane(PotPhysicsState state, CollisionWorld world) {
        var terrain = world.slice(state);
        if (state.load > 0) {
            state.slopeAngle = gradeAfterTurn(state, terrain);
        }
        double x = state.u + state.shoulderU(), y = state.v + SHOULDER;
        double oldRelU = state.headRelU(), oldRelV = state.headRelV();
        if (!headBlocked(terrain, x + oldRelU, y + oldRelV)) {
            return;
        }
        for (int i = 0; i < 16; i++) {
            double angle = state.angle + ((i + 1) / 2) * (i % 2 == 0 ? 1 : -1) * PI / 8;
            double dx = cos(angle), dy = sin(angle);
            for (double r = clamp(state.length, MIN, MAX); r >= MIN; r = max(MIN, r - .05)) {
                double nu = dx * r, nv = dy * r;
                if (!headBlocked(terrain, x + nu, y + nv)) {
                    state.setHeadOffset(nu, nv);
                    state.extensionSpeed = 0;
                    state.omega = 0;
                    state.moveCursor(nu - oldRelU, nv - oldRelV);
                    return;
                }
                if (r == MIN) {
                    break;
                }
            }
        }
    }

    private static double gradeAfterTurn(PotPhysicsState state, List<Box> terrain) {
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        double left = state.u - WIDTH / 2, right = state.u + WIDTH / 2;
        for (Box box : terrain) {
            if (box.upperRise() == 0 || box.sideLeft() > right + TerrainClip.TOUCH
                    || box.sideRight() < left - TerrainClip.TOUCH) {
                continue;
            }
            double corner = box.upperRise() > 0 ? right : left;
            if (corner >= box.left() - TerrainClip.TOUCH && corner <= box.right() + TerrainClip.TOUCH
                    && abs(state.v - box.topAt(corner)) <= TerrainClip.TOUCH) {
                double angle = atan(box.upperGrade());
                low = min(low, angle);
                high = max(high, angle);
            }
        }
        return low <= high ? (low + high) * .5 : 0;
    }

    private static boolean headBlocked(List<Box> terrain, double x, double y) {
        for (Box box : terrain) {
            if (x + HEAD > box.left() && x - HEAD < box.right() && y + HEAD > box.bottom() && y - HEAD < box.top()
                    && (!box.needsClip() || new TerrainClip().separation(box,
                                                                         x - HEAD,
                                                                         y - HEAD,
                                                                         x + HEAD,
                                                                         y + HEAD) < -TerrainClip.TOUCH)) {
                return true;
            }
        }
        return false;
    }
}
