package dev.marulabs.gettingoverit.physics;

import dev.marulabs.gettingoverit.physics.CollisionWorld.Box;
import dev.marulabs.gettingoverit.physics.HammerPhysics.Impact;
import java.util.Arrays;
import java.util.List;
import static dev.marulabs.gettingoverit.physics.PotPhysicsState.*;
import static java.lang.Double.NEGATIVE_INFINITY;
import static java.lang.Double.POSITIVE_INFINITY;
import static java.lang.Math.*;

// The body (pot and torso) and the hammer, joined along the shaft by the two motors and the travel limits.
// The hammer's mass is one point part of the way from the shoulder to the head, so the state that moves is
// two points, the body and the head, with a mass matrix that couples them. One substep solves their
// velocities together with the terrain contacts, then sweeps each point to its new place.
final class Solver {
    static final int BODY = 0, HAMMER = 1;

    // Masses snap exactly onto the faces they hit, so anything closer than this is rounding, not overlap.
    private static final double TOUCH = 1e-7;
    // A mass that starts inside terrain (the plane was turned into a wall) leaves at this much per substep,
    // slowly enough that it is not launched.
    private static final double PUSH_OUT = .02;
    // A heavy body hanging from the head converges by only a few percent per pass, and a solve that stops
    // short of the answer can add energy, so the cap is generous.
    private static final int MAX_PASSES = 1000;
    private static final double SETTLED = 1e-10;

    // {left, bottom, right, top} of every shape, relative to its mass's position.
    private static final double[][][] SHAPES = {
            {{-WIDTH / 2, 0, WIDTH / 2, HEIGHT}, {-TORSO_WIDTH / 2, HEIGHT, TORSO_WIDTH / 2, TORSO_TOP}},
            {{-HEAD, -HEAD, HEAD, HEAD}}};
    // A contact slot is mass * 4 + the direction the terrain pushes in.
    private static final int[] NORMAL_X = {1, -1, 0, 0}, NORMAL_Y = {0, 0, 1, -1};
    private static final int FLOOR = 2;

    final double[] px = new double[2], py = new double[2], vx = new double[2], vy = new double[2];
    private final List<Box> terrain;
    private final double dt;
    // inverse[a][b] is the speed point b gains from a unit impulse on point a.
    private final double[][] inverse;
    private final double bodyMass, balance, pairMass, headShare;
    private final double[] pairImpulse = new double[4];
    private final double[] gap = new double[8], depth = new double[8], friction = new double[8];
    private final double[] normalImpulse = new double[8], tangentImpulse = new double[8], grip = new double[8];
    private final boolean[] held = new boolean[2];

    // balance is how far along the shaft the hammer's unit mass sits: 1 puts all of it in the head.
    Solver(List<Box> terrain, double bodyMass, double balance, double dt) {
        this.terrain = terrain;
        this.dt = dt;
        this.bodyMass = bodyMass;
        this.balance = balance;
        // A push on the head pivots the shaft about the hammer's mass, which is why it moves the body the
        // other way until a motor or a limit locks the two together.
        double across = -(1 - balance) / (bodyMass * balance);
        inverse = new double[][]{{1 / bodyMass, across},
                {across, 1 / (balance * balance) + (1 - balance) * (1 - balance) / (bodyMass * balance * balance)}};
        pairMass = 1 / (inverse[BODY][BODY] - 2 * across + inverse[HAMMER][HAMMER]);
        headShare = (bodyMass + 1 - balance) / (bodyMass + 1);
    }

    void place(int mass, double x, double y, double velocityX, double velocityY) {
        px[mass] = x;
        py[mass] = y;
        vx[mass] = velocityX;
        vy[mass] = velocityY;
    }

    // (cos, sin) is the shaft's direction from the shoulder. The motors aim for swingSpeed across the shaft
    // and extendSpeed along it, each with at most the given impulse.
    Impact step(double cos, double sin, double length, double swingSpeed, double swingImpulse,
                double extendSpeed, double extendImpulse, PhysicsParams params) {
        double approachX = vx[HAMMER], approachY = vy[HAMMER];
        // The same decay on both masses leaves the centre of mass on the path it would take without the hammer.
        double keep = exp(-params.airDrag() * dt);
        for (int mass = BODY; mass <= HAMMER; mass++) {
            vx[mass] *= keep;
            vy[mass] = (vy[mass] - params.gravity() * dt) * keep;
        }
        Arrays.fill(gap, POSITIVE_INFINITY);
        collect(BODY, 0);
        collect(HAMMER, params.headGrip());
        // A head that arrives skimming a face slides along it almost freely and only bites once it has
        // slowed, so a hammer swung under the pot grazes the floor instead of stopping dead on it.
        for (int slot = HAMMER * 4; slot < 8; slot++) {
            double sliding = abs(approachY * NORMAL_X[slot & 3] - approachX * NORMAL_Y[slot & 3]);
            double skim = clamp(sliding / params.gripSpeed() - 1, 0, 1);
            friction[slot] *= 1 - skim * (1 - params.headSlip() / max(params.headGrip(), 1e-9));
        }

        // The projection after the sweep owns any length outside the travel; correcting it through the
        // velocity as well would add energy.
        double shortest = min(0, (MIN - length) / dt), longest = max(0, (MAX - length) / dt);
        // Friction whose limit follows the normal impulse of the same solve can feed on itself: a head pulled
        // along a wall by the shaft presses harder the more it rubs, and the passes then diverge. So the
        // limits come from a first solve without friction and stay fixed during the second.
        for (int round = 0; round < 2; round++) {
            for (int pass = 0; pass < MAX_PASSES; pass++) {
                double moved = pair(0, -sin, cos, swingSpeed, -swingImpulse, swingImpulse)
                        + pair(1, cos, sin, extendSpeed, -extendImpulse, extendImpulse)
                        + pair(2, cos, sin, shortest, 0, POSITIVE_INFINITY)
                        + pair(3, cos, sin, longest, NEGATIVE_INFINITY, 0);
                for (int slot = 0; slot < 8; slot++) if (gap[slot] < POSITIVE_INFINITY) moved += contact(slot);
                if (moved < SETTLED) break;
            }
            for (int slot = 0; slot < 8; slot++) grip[slot] = friction[slot] * normalImpulse[slot];
        }
        double potSpeed = hypot(vx[BODY], vy[BODY]);
        if (potSpeed > HammerPhysics.MAX_POT_SPEED) {
            vx[BODY] *= HammerPhysics.MAX_POT_SPEED / potSpeed;
            vy[BODY] *= HammerPhysics.MAX_POT_SPEED / potSpeed;
        }

        double hit = 0, scrape = 0;
        for (int slot = 0; slot < 8; slot++) {
            if (normalImpulse[slot] <= 0) continue;
            held[slot >> 2] = true;
            if (slot >> 2 != HAMMER) continue;
            int nx = NORMAL_X[slot & 3], ny = NORMAL_Y[slot & 3];
            hit = max(hit, -(approachX * nx + approachY * ny));
            scrape = max(scrape, abs(vy[HAMMER] * nx - vx[HAMMER] * ny));
        }
        for (int mass = BODY; mass <= HAMMER; mass++) {
            // Vertical first: a mass rising past a block's top edge then moves sideways clear of the corner
            // instead of catching on it.
            double want = vy[mass] * dt, free = sweep(mass, want, true);
            py[mass] += free;
            if (free != want) {
                if (mass == HAMMER) hit = max(hit, abs(vy[mass]));
                stop(mass, 0, 1);
            }
            want = vx[mass] * dt;
            free = sweep(mass, want, false);
            px[mass] += free;
            if (free != want) {
                if (mass == HAMMER) hit = max(hit, abs(vx[mass]));
                stop(mass, 1, 0);
            }
            for (int direction = 0; direction < 4; direction++) {
                double out = min(depth[mass * 4 + direction], PUSH_OUT);
                px[mass] += NORMAL_X[direction] * out;
                py[mass] += NORMAL_Y[direction] * out;
            }
        }
        double bodyWas = py[BODY], headWas = py[HAMMER];
        keepWithinTravel();
        // Moving a pressed mass back onto its arc can lift weight that no speed paid for, which is the one
        // way a substep could add energy. The speeds give that much back.
        double lifted = params.gravity()
                * ((bodyMass + 1 - balance) * (py[BODY] - bodyWas) + balance * (py[HAMMER] - headWas));
        if (lifted > 0) {
            double hammerX = (1 - balance) * vx[BODY] + balance * vx[HAMMER];
            double hammerY = (1 - balance) * vy[BODY] + balance * vy[HAMMER];
            double kinetic = .5 * (bodyMass * (vx[BODY] * vx[BODY] + vy[BODY] * vy[BODY])
                    + hammerX * hammerX + hammerY * hammerY);
            double kept = sqrt(max(0, 1 - lifted / kinetic));
            for (int mass = BODY; mass <= HAMMER; mass++) {
                vx[mass] *= kept;
                vy[mass] *= kept;
            }
        }
        return new Impact((float) min(160, hit), (float) min(160, scrape));
    }

    // Finds, for each direction, the nearest face that this mass's shapes already overlap side-on. A block
    // that is diagonally away is left to the sweep, because which of its faces gets hit depends on the
    // velocities this solve has yet to produce.
    private void collect(int mass, double headGrip) {
        for (double[] shape : SHAPES[mass]) {
            double left = px[mass] + shape[0], bottom = py[mass] + shape[1];
            double right = px[mass] + shape[2], top = py[mass] + shape[3];
            for (Box box : terrain) {
                double fromLeft = left - box.right(), fromRight = box.left() - right;
                double fromBelow = bottom - box.top(), fromAbove = box.bottom() - top;
                double gapX = max(fromLeft, fromRight), gapY = max(fromBelow, fromAbove);
                if (gapX >= -TOUCH && gapY >= -TOUCH) continue;
                boolean vertical = gapX < -TOUCH && (gapY >= -TOUCH || gapY >= gapX);
                int direction = vertical ? (fromBelow >= fromAbove ? FLOOR : 3) : (fromLeft >= fromRight ? 0 : 1);
                int slot = mass * 4 + direction;
                double distance = vertical ? gapY : gapX;
                // Only the pot's bottom rubs; its sides and the torso slide freely.
                double rub = mass == HAMMER ? box.friction() * headGrip
                        : shape == SHAPES[BODY][0] && direction == FLOOR ? box.friction() : 0;
                if (distance < -TOUCH) depth[slot] = max(depth[slot], -distance);
                distance = max(distance, 0);
                if (distance < gap[slot] - TOUCH) friction[slot] = rub;
                else if (distance <= gap[slot] + TOUCH) friction[slot] = max(friction[slot], rub);
                gap[slot] = min(gap[slot], distance);
            }
        }
    }

    // Drives the head's speed relative to the body along (nx, ny) to the target, keeping the summed impulse
    // within [low, high].
    private double pair(int row, double nx, double ny, double target, double low, double high) {
        double speed = (vx[HAMMER] - vx[BODY]) * nx + (vy[HAMMER] - vy[BODY]) * ny;
        double sum = clamp(pairImpulse[row] + (target - speed) * pairMass, low, high);
        double impulse = sum - pairImpulse[row];
        pairImpulse[row] = sum;
        for (int point = BODY; point <= HAMMER; point++) {
            double gained = impulse * (inverse[HAMMER][point] - inverse[BODY][point]);
            vx[point] += gained * nx;
            vy[point] += gained * ny;
        }
        return abs(impulse);
    }

    // Lets the mass close the gap by the end of the substep but not pass it, then applies friction up to
    // the slot's grip.
    private double contact(int slot) {
        int mass = slot >> 2, nx = NORMAL_X[slot & 3], ny = NORMAL_Y[slot & 3];
        double own = inverse[mass][mass];
        double closing = vx[mass] * nx + vy[mass] * ny;
        double sum = max(0, normalImpulse[slot] + (-gap[slot] / dt - closing) / own);
        double normal = sum - normalImpulse[slot];
        normalImpulse[slot] = sum;
        for (int point = BODY; point <= HAMMER; point++) {
            vx[point] += normal * inverse[mass][point] * nx;
            vy[point] += normal * inverse[mass][point] * ny;
        }
        double sliding = vy[mass] * nx - vx[mass] * ny;
        sum = clamp(tangentImpulse[slot] - sliding / own, -grip[slot], grip[slot]);
        double tangent = sum - tangentImpulse[slot];
        tangentImpulse[slot] = sum;
        for (int point = BODY; point <= HAMMER; point++) {
            vx[point] -= tangent * inverse[mass][point] * ny;
            vy[point] += tangent * inverse[mass][point] * nx;
        }
        return abs(normal) + abs(tangent);
    }

    // The sweep met a face no contact slot covered. Taking the speed out as an impulse, rather than zeroing
    // it, keeps the other point's share of the blow and so cannot add energy.
    private void stop(int mass, int nx, int ny) {
        double impulse = -(vx[mass] * nx + vy[mass] * ny) / inverse[mass][mass];
        for (int point = BODY; point <= HAMMER; point++) {
            vx[point] += impulse * inverse[mass][point] * nx;
            vy[point] += impulse * inverse[mass][point] * ny;
        }
        held[mass] = true;
    }

    // How far the mass can move along one axis before a shape meets a block it is beside.
    private double sweep(int mass, double move, boolean vertical) {
        for (double[] shape : SHAPES[mass]) {
            double left = px[mass] + shape[0], bottom = py[mass] + shape[1];
            double right = px[mass] + shape[2], top = py[mass] + shape[3];
            for (Box box : terrain) {
                double low = vertical ? bottom : left, high = vertical ? top : right;
                double boxLow = vertical ? box.bottom() : box.left(), boxHigh = vertical ? box.top() : box.right();
                double beside = vertical ? max(left - box.right(), box.left() - right)
                        : max(bottom - box.top(), box.bottom() - top);
                if (beside >= -TOUCH) continue;
                if (move > 0 && high <= boxLow + TOUCH) move = min(move, max(0, boxLow - high));
                else if (move < 0 && low >= boxHigh - TOUCH) move = max(move, min(0, boxHigh - low));
            }
        }
        return move;
    }

    // Straight-line motion carries a swinging head off its arc, and a sweep can stop one mass short. Moving
    // the masses back to a length inside the travel fixes that without touching the velocities.
    private void keepWithinTravel() {
        // A mass that is pressed against terrain stays put, so a hanging body does not drag its head along
        // the ledge. Otherwise the split keeps the centre of mass where it is.
        double preferred = held[HAMMER] == held[BODY] ? headShare : held[HAMMER] ? 0 : 1;
        for (int attempt = 0; attempt < 7; attempt++) {
            double x = px[HAMMER] - px[BODY], y = py[HAMMER] - py[BODY] - SHOULDER, length = hypot(x, y);
            double target = clamp(length, MIN, MAX);
            if (abs(length - target) < 1e-12) return;
            if (attempt < 3) {
                // Along the shaft: by the preferred split, then whatever terrain blocked by the head alone,
                // then by the body alone.
                double share = attempt == 0 ? preferred : attempt == 1 ? 1 : 0, scale = (length - target) / length;
                for (int axis = 1; axis >= 0; axis--) {
                    double excess = (axis == 1 ? y : x) * scale;
                    slide(HAMMER, axis == 1, -excess * share);
                    slide(BODY, axis == 1, excess * (1 - share));
                }
            } else {
                // Both masses are pressed against terrain across the shaft (the hammer straddles a block), so
                // only sliding one of them along the face can restore the length.
                boolean vertical = attempt < 5;
                double along = vertical ? y : x, across = vertical ? x : y;
                double fitted = copySign(sqrt(max(0, target * target - across * across)), along) - along;
                if (attempt % 2 == 1) slide(HAMMER, vertical, fitted);
                else slide(BODY, vertical, -fitted);
            }
        }
    }

    private void slide(int mass, boolean vertical, double move) {
        if (vertical) py[mass] += sweep(mass, move, true);
        else px[mass] += sweep(mass, move, false);
    }
}
