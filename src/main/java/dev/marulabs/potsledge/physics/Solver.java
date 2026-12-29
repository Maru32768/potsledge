package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.HammerPhysics.Impact;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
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
    private static final double TOUCH = TerrainClip.TOUCH;
    // A mass that starts inside terrain (the plane was turned into a wall) leaves at this much per substep,
    // slowly enough that it is not launched.
    private static final double PUSH_OUT = .02;
    // A heavy body hanging from the head converges by only a few percent per pass, and a solve that stops
    // short of the answer can add energy, so the cap is generous.
    private static final int MAX_PASSES = 1000;
    private static final int MAX_OUTER_LOOPS = 25;
    private static final int MAX_TOTAL_PASSES = 10_000;
    private static final int MAX_FRICTION_PASSES = 12;
    // Cap inner passes spent bracketing friction so slow-converging hanging poses cannot stall a frame.
    private static final int MAX_BRACKET_PASSES = 1200;
    private static final double SETTLED = 1e-10;
    private static final double GRIP_TOLERANCE = 1e-3;
    // A rigid speed target would demand full motor force even for a nudge against a wall. Let the
    // motors take this many seconds to accelerate the resting body towards their target.
    private static final double WALL_PUSH_TIME = .075;

    // {left, bottom, right, top} of every shape, relative to its mass's position.
    private static final double[][][] SHAPES = {{{-WIDTH / 2, 0, WIDTH / 2, HEIGHT}, {-TORSO_WIDTH / 2, HEIGHT, TORSO_WIDTH / 2, TORSO_TOP}}, {{-HEAD, -HEAD, HEAD, HEAD}}};
    // LEFT and RIGHT name the side of the mass where terrain lies, opposite its push.
    // The first eight slots are axis contacts. The next eight group incline normals by quadrant
    // so subdividing a ramp cannot multiply the forces acting on either mass.
    static final int LEFT = 0, RIGHT = 1, FLOOR = 2, CEILING = 3;
    private static final int[] NORMAL_X = {1, -1, 0, 0}, NORMAL_Y = {0, 0, 1, -1};
    private static final int AXES = 8, QUADRANT = 4;
    private static final double[] FLAT_X = {1, -1, 0, 0, 1, -1, 0, 0}, FLAT_Y = {0, 0, 1, -1, 0, 0, 1, -1};
    private static final Impact NONE = new Impact(0, 0, 0, 0, 0);

    final double[] px = new double[2], py = new double[2], vx = new double[2], vy = new double[2];
    private final double[] startX = new double[2], startY = new double[2];
    private List<Box> terrain;
    private final List<Box> traces;
    private final boolean moving;
    private final double dt;
    // inverse[a][b] is the speed point b gains from a unit impulse on point a.
    private final double[][] inverse;
    private final double bodyMass, balance, pairMass, headShare;
    // How far the shoulder is to the side of the body's point: it leans with the pot.
    private final double shoulderX;
    // After a step: how far the middle of the pot's bottom is past the end of the faces it rests on, and
    // how hard they push up.
    double overhang, load, slopeAngle;
    private boolean springy;
    int totalPasses, outerLoops;
    Impact impact = NONE;
    private final double[] pairImpulse = new double[4];
    private final int slots;
    private final double[] normalX, normalY;
    private final TerrainClip clip = new TerrainClip();
    private double sweptSpeed;
    private int squeezed;
    private int sweptDirection;
    private @Nullable Box sweptSource;
    private final double[] gap, depth, tangentSpeed, normalSpeed;
    final double[] friction;
    private final Box[] contactBox;
    // The head can slide onto another tile after the first axis stops, so keep the box until both axes settle.
    private @Nullable Box swept;
    // How far along the face the mass has to travel, backwards or forwards, to be past the end of it.
    private final double[] clearBack, clearAhead;
    final double[] normalImpulse, tangentImpulse;
    private final double[] grip, gripLow, gripHigh;
    private final double[] capLow, capHigh;
    private final boolean[] held = new boolean[2], narrowing;
    final boolean[] passing;

    // balance is how far along the shaft the hammer's unit mass sits: 1 puts all of it in the head.
    Solver(List<Box> terrain, double bodyMass, double balance, double shoulderX, double dt) {
        traces = terrain;
        boolean translating = false, clipped = false, delayed = false;
        for (Box box : terrain) {
            translating |= box.moving();
            clipped |= box.needsClip();
            delayed |= !box.presentAtStart();
        }
        this.terrain = delayed ? terrain.stream()
                                        .filter(Box::presentAtStart)
                                        .toList()
                : terrain;
        moving = translating;
        slots = clipped ? 2 * AXES : AXES;
        normalX = slots == AXES ? FLAT_X : Arrays.copyOf(FLAT_X, slots);
        normalY = slots == AXES ? FLAT_Y : Arrays.copyOf(FLAT_Y, slots);
        gap = new double[slots];
        depth = new double[slots];
        tangentSpeed = new double[slots];
        normalSpeed = new double[slots];
        friction = new double[slots];
        contactBox = new Box[slots];
        clearBack = new double[slots];
        clearAhead = new double[slots];
        normalImpulse = new double[slots];
        tangentImpulse = new double[slots];
        grip = new double[slots];
        gripLow = new double[slots];
        gripHigh = new double[slots];
        capLow = new double[slots];
        capHigh = new double[slots];
        narrowing = new boolean[slots];
        passing = new boolean[slots];
        this.shoulderX = shoulderX;
        this.dt = dt;
        this.bodyMass = bodyMass;
        this.balance = balance;
        // A push on the head pivots the shaft about the hammer's mass, which is why it moves the body the
        // other way until a motor or a limit locks the two together.
        double across = -(1 - balance) / (bodyMass * balance);
        inverse = new double[][]{{1 / bodyMass, across}, {across, 1 / (balance * balance)
                + (1 - balance) * (1 - balance) / (bodyMass * balance * balance)}};
        pairMass = 1 / (inverse[BODY][BODY] - 2 * across + inverse[HAMMER][HAMMER]);
        headShare = (bodyMass + 1 - balance) / (bodyMass + 1);
    }

    static int slot(int mass, int dir) {
        return (dir < QUADRANT ? 0 : AXES) + mass * 4 + (dir & 3);
    }

    static int massOf(int slot) {
        return (slot >> 2) & 1;
    }

    static int dirOf(int slot) {
        return (slot < AXES ? 0 : QUADRANT) + (slot & 3);
    }

    private static int direction(double nx, double ny) {
        if (nx == 0) {
            return ny > 0 ? FLOOR : CEILING;
        }
        if (ny == 0) {
            return nx > 0 ? LEFT : RIGHT;
        }
        return QUADRANT + (nx < 0 ? 1 : 0) + (ny < 0 ? 2 : 0);
    }

    void place(int mass, double x, double y, double velocityX, double velocityY) {
        px[mass] = x;
        py[mass] = y;
        vx[mass] = velocityX;
        vy[mass] = velocityY;
    }

    // (cos, sin) is the shaft's direction from the shoulder. The motors aim for swingSpeed across the shaft
    // and extendSpeed along it, each with at most the given impulse. What the masses met is left in impact.
    void step(double cos,
              double sin,
              double length,
              double swingSpeed,
              double swingImpulse,
              double extendSpeed,
              double extendImpulse,
              double wallSpeed,
              double wallWeight,
              PhysicsParams params) {
        double approachX = vx[HAMMER], approachY = vy[HAMMER], bodyX = vx[BODY], bodyY = vy[BODY];
        System.arraycopy(px, 0, startX, 0, 2);
        System.arraycopy(py, 0, startY, 0, 2);
        double startOutside = outsideTravel();
        // The same decay on both masses leaves the centre of mass on the path it would take without the hammer.
        double keep = exp(-params.airDrag() * dt);
        for (int mass = BODY; mass <= HAMMER; mass++) {
            vx[mass] *= keep;
            vy[mass] = (vy[mass] - params.gravity() * dt) * keep;
        }
        Arrays.fill(gap, POSITIVE_INFINITY);
        collect(BODY, approachX, approachY, params);
        collect(HAMMER, approachX, approachY, params);
        if (moving) {
            limitClosingFaces();
        }

        // The projection after the sweep owns any length outside the travel; correcting it through the
        // velocity as well would add energy.
        double shortest = min(0, (MIN - length) / dt), longest = max(0, (MAX - length) / dt);
        // A rigid first pass can lift a resting pot off the floor when the head is in a corner.
        // Test the initial contact too, before that lift can rule out a gentler push.
        boolean onFloor = gap[slot(BODY, FLOOR)] <= TOUCH && bodyY - normalSpeed[slot(BODY, FLOOR)] <= SETTLED;
        for (int slot = AXES; slot < slots && massOf(slot) == BODY; slot++) {
            if (normalY[slot] > 0 && gap[slot] <= TOUCH
                    && normalX[slot] * bodyX + normalY[slot] * bodyY - normalSpeed[slot] <= SETTLED) {
                onFloor = true;
            }
        }
        int leftWall = slot(HAMMER, LEFT), rightWall = slot(HAMMER, RIGHT);
        int wall = wallSpeed < 0 ? leftWall : rightWall;
        // Friction whose limit follows the normal impulse of the same solve can feed on itself: a head pulled
        // along a wall by the shaft presses harder the more it rubs, and the passes then diverge. So each
        // contact's limit starts from the frictionless normal impulse and never grows above it; when friction
        // unloads a contact past its Coulomb cone, bracket that limit down until every contact obeys its
        // final normal impulse.
        int frictionPasses = 0, bracketPasses = 0;
        boolean fellBack = false;
        double motorResponse = 1;
        boolean withFriction = false;
        totalPasses = 0;
        outerLoops = 0;
        while (true) {
            // A change of motor response or a released face can restart bracketing within the same substep.
            boolean lastSolve = remainingSolves() == 1;
            outerLoops++;
            int passes = 0;
            for (; passes < MAX_PASSES; passes++) {
                double moved = pair(0, -sin, cos, swingSpeed, -swingImpulse, swingImpulse, motorResponse)
                        + pair(1, cos, sin, extendSpeed, -extendImpulse, extendImpulse, motorResponse)
                        + pair(2, cos, sin, shortest, 0, POSITIVE_INFINITY, 1)
                        + pair(3, cos, sin, longest, NEGATIVE_INFINITY, 0, 1);
                for (int slot = 0; slot < slots; slot++) {
                    if (gap[slot] < POSITIVE_INFINITY) {
                        moved += contact(slot, lastSolve);
                    }
                }
                if (moved < SETTLED) {
                    passes++;
                    break;
                }
            }
            totalPasses += passes;
            if (lastSolve) {
                break;
            }
            if (withFriction) {
                boolean canBracket = !fellBack && frictionPasses < MAX_FRICTION_PASSES
                        && bracketPasses + passes <= MAX_BRACKET_PASSES && remainingSolves() > 2;
                if (narrowFriction(canBracket, fellBack)) {
                    if (canBracket) {
                        bracketPasses += passes;
                        frictionPasses++;
                    } else {
                        fellBack = true;
                    }
                    continue;
                }
            }
            boolean grounded = onFloor || normalImpulse[slot(BODY, FLOOR)] > SETTLED;
            boolean braced = normalImpulse[leftWall] > SETTLED || normalImpulse[rightWall] > SETTLED;
            for (int slot = AXES; slot < slots; slot++) {
                if (massOf(slot) == BODY) {
                    grounded |= normalY[slot] > 0 && normalImpulse[slot] > SETTLED;
                } else if (abs(normalX[slot]) + TOUCH >= abs(normalY[slot])) {
                    // A shallow incline under the head must still allow a downward launching stroke.
                    braced |= normalImpulse[slot] > SETTLED;
                    if (normalX[slot] * wallSpeed < 0 && gap[wall] > TOUCH && normalImpulse[wall] <= SETTLED
                            && (gap[slot] <= TOUCH || normalImpulse[slot] > SETTLED)) {
                        wall = slot;
                    }
                }
            }
            boolean pushing = abs(wallSpeed) > SETTLED && (gap[wall] <= TOUCH || normalImpulse[wall] > SETTLED);
            if (motorResponse == 1 && grounded && (pushing || braced)) {
                // A diagonal push can load the floor only once the wall grips. Recompute both loads
                // with motor force bodyMass * (target - speed) / WALL_PUSH_TIME, up to its usual limit.
                motorResponse = 1 / (1 + pairMass * WALL_PUSH_TIME / (bodyMass * dt));
                if (pushing) {
                    // Extending a tilted shaft would also drag the head along the wall. For a sideways
                    // push the arms carry the hammer's weight, so wall grip cannot change the floor load.
                    double hold = balance * params.gravity() * keep * WALL_PUSH_TIME / bodyMass;
                    double limit = min(pushLimit(sin, cos, hold, params.swingForce()),
                                       pushLimit(cos, sin, hold, params.extendForce()));
                    double speed = -bodyX * keep;
                    double push = clamp(wallSpeed, speed - limit, speed + limit);
                    swingSpeed += wallWeight * (cos * hold - sin * push - swingSpeed);
                    extendSpeed += wallWeight * (sin * hold + cos * push - extendSpeed);
                    // With no motion along the wall, even a tiny grip impulse can change when the head lets go.
                    if (wall < AXES && wallWeight == 1 && tangentSpeed[wall] == 0 && abs(approachY) <= TOUCH) {
                        friction[wall] = 0;
                    }
                }
                Arrays.fill(grip, 0);
                withFriction = false;
                continue;
            }
            if (!withFriction) {
                for (int slot = 0; slot < slots; slot++) {
                    gripLow[slot] = 0;
                    gripHigh[slot] = frictionCap(slot);
                    capLow[slot] = gripHigh[slot];
                    capHigh[slot] = 0;
                    grip[slot] = gripHigh[slot];
                    narrowing[slot] = false;
                }
                frictionPasses = 0;
                bracketPasses = 0;
                fellBack = false;
                withFriction = true;
                continue;
            }
            // A mass that travels past the end of a face within this substep never meets it: the sweep takes
            // it round the corner, so a contact that held it back would stop it at a block it only brushes
            // past. A face is let go only after a settled solve and stays let go, because deciding it pass
            // by pass can flip for ever and leave the motors loaded against a contact that is gone.
            boolean released = false;
            for (int slot = 0; slot < slots; slot++) {
                if (passing[slot] || normalImpulse[slot] <= 0) {
                    continue;
                }
                int mass = massOf(slot);
                var face = contactBox[slot];
                boolean alongWall = normalY[slot] == 0;
                if (face.sweep() != null) {
                    double forward = alongWall ? vy[mass] - face.normalSpeed(0, 1) : vx[mass] - face.normalSpeed(1, 0);
                    double back = alongWall ? vy[mass] + face.normalSpeed(0, -1) : vx[mass] + face.normalSpeed(-1, 0);
                    passing[slot] = (forward > 0 && passesEdge(slot, forward * dt))
                            || (back < 0 && passesEdge(slot, back * dt));
                } else {
                    double along = (alongWall ? vy[mass] - face.velocityV() : vx[mass] - face.velocityU()) * dt;
                    passing[slot] = passesEdge(slot, along);
                }
                released |= passing[slot];
            }
            if (released) {
                Arrays.fill(grip, 0);
                withFriction = false;
                continue;
            }
            break;
        }
        capPotSpeed();

        double hit = 0, scrape = 0, pot = 0;
        Box strikeBox = null, scrapeBox = null;
        int strikeDir = 0, scrapeDir = 0;
        for (int slot = 0; slot < slots; slot++) {
            if (normalImpulse[slot] <= 0) {
                continue;
            }
            held[massOf(slot)] = true;
            double nx = normalX[slot], ny = normalY[slot];
            if (massOf(slot) != HAMMER) {
                pot = max(pot, normalSpeed[slot] - (bodyX * nx + bodyY * ny));
                continue;
            }
            double strike = normalSpeed[slot] - (approachX * nx + approachY * ny),
                    rub = abs(vy[HAMMER] * nx - vx[HAMMER] * ny - tangentSpeed[slot]);
            if (strike > hit) {
                hit = strike;
                strikeBox = contactBox[slot];
                strikeDir = dirOf(slot);
            }
            if (rub > scrape) {
                scrape = rub;
                scrapeBox = contactBox[slot];
                scrapeDir = dirOf(slot);
            }
        }
        for (int mass = BODY; mass <= HAMMER; mass++) {
            // Vertical first: a mass rising past a block's top edge then moves sideways clear of the corner
            // instead of catching on it.
            double wantX = vx[mass] * dt, wantY = vy[mass] * dt;
            if (reachesFace(mass, wantX, wantY, dt)) {
                moveAcrossFaces(mass, wantX, wantY, true);
                if (mass == BODY) {
                    pot = max(pot, sweptSpeed);
                } else if (sweptSpeed > hit) {
                    hit = sweptSpeed;
                    strikeBox = sweptSource;
                    strikeDir = sweptDirection;
                }
                if (!moving) {
                    pushOut(mass, px[mass] - startX[mass], py[mass] - startY[mass]);
                }
                continue;
            }
            double freeY = sweep(mass, wantY, true);
            Box blockY = swept;
            py[mass] += freeY;
            double freeX = sweep(mass, wantX, false);
            Box blockX = swept;
            if (freeY != wantY || freeX != wantX) {
                // Sideways first is the other way round a corner: it lets a mass run off the end of a face
                // it would otherwise land on.
                py[mass] -= freeY;
                double firstX = sweep(mass, wantX, false);
                px[mass] += firstX;
                double thenY = sweep(mass, wantY, true);
                px[mass] -= firstX;
                if (firstX == wantX && thenY == wantY) {
                    freeX = wantX;
                    freeY = wantY;
                }
                py[mass] += freeY;
            }
            px[mass] += freeX;
            // A contact that already closed its gap can overshoot by solver tolerance; let the next substep
            // resolve the remaining impact velocity with friction instead of zeroing it frictionlessly here.
            int slotY = slot(mass, wantY < 0 ? FLOOR : CEILING);
            if (freeY != wantY && !(normalImpulse[slotY] > 0 && abs(freeY - wantY) <= TOUCH)) {
                double speed = abs(vy[mass]);
                if (mass == BODY) {
                    pot = max(pot, speed);
                } else if (speed > hit) {
                    hit = speed;
                    strikeBox = blockY;
                    strikeDir = dirOf(slotY);
                }
                stop(mass, 0, 1);
            }
            int slotX = slot(mass, wantX < 0 ? LEFT : RIGHT);
            if (freeX != wantX && !(normalImpulse[slotX] > 0 && abs(freeX - wantX) <= TOUCH)) {
                double speed = abs(vx[mass]);
                if (mass == BODY) {
                    pot = max(pot, speed);
                } else if (speed > hit) {
                    hit = speed;
                    strikeBox = blockX;
                    strikeDir = dirOf(slotX);
                }
                stop(mass, 1, 0);
            }
            if (!moving) {
                pushOut(mass, freeX, freeY);
            }
        }
        if (moving) {
            // Both sweeps use the same time interval. Shaft fitting and support see the final positions once.
            var end = new ArrayList<Box>(traces.size());
            for (var box : traces) {
                if (box.sweep() == null || box.sweep()
                                              .until() >= dt) {
                    end.add(box.at(dt));
                }
            }
            terrain = end;
            for (int mass = BODY; mass <= HAMMER; mass++) {
                pushOut(mass, px[mass] - startX[mass], py[mass] - startY[mass]);
            }
            strikeBox = strikeBox == null ? null : strikeBox.at(dt);
            scrapeBox = scrapeBox == null ? null : scrapeBox.at(dt);
        }
        double bodyWas = py[BODY], headWas = py[HAMMER];
        double tolerance = travelTolerance();
        keepWithinTravel(tolerance);
        boolean rolledBack = outsideTravel() > startOutside + tolerance;
        if (rolledBack) {
            // Terrain left no way to bring the shaft back to its length, so the substep did not happen:
            // the pose it started from fits both the travel and the terrain.
            System.arraycopy(startX, 0, px, 0, 2);
            System.arraycopy(startY, 0, py, 0, 2);
            Arrays.fill(vx, 0);
            Arrays.fill(vy, 0);
        }
        // Moving a pressed mass back onto its arc can lift weight that no speed paid for, which is the one
        // way a substep could add energy. The speeds give that much back.
        double lifted = params.gravity() * ((bodyMass + 1 - balance) * (py[BODY] - bodyWas)
                + balance * (py[HAMMER] - headWas));
        if (lifted > 0) {
            double kinetic = kineticEnergy(vx[BODY], vy[BODY], vx[HAMMER], vy[HAMMER]);
            double kept = sqrt(max(0, 1 - lifted / kinetic));
            for (int mass = BODY; mass <= HAMMER; mass++) {
                vx[mass] *= kept;
                vy[mass] *= kept;
            }
        }
        // A head stopped by the sweep hands its blow to the body after the first cap.
        capPotSpeed();
        support();
        if (springy && !rolledBack) {
            rebound(bodyX, bodyY, approachX, approachY, params);
        }
        impact = new Impact((float) min(160, hit),
                            (float) min(160, scrape),
                            impactBlock(strikeBox, strikeDir),
                            impactBlock(scrapeBox, scrapeDir),
                            (float) min(160, pot));
    }

    // Opposite contacts can demand incompatible speeds. Iterating that pair would keep
    // adding pressure and grip even when the mass has no room to move with the deck.
    private void limitClosingFaces() {
        for (int slot = 0; slot < slots; slot++) {
            if (normalSpeed[slot] <= 0) {
                continue;
            }
            // Opposite axes are adjacent. Opposite quadrants differ in both sign bits.
            int other = slot ^ (slot < AXES ? 1 : 3);
            if ((normalSpeed[slot] + normalSpeed[other]) * dt <= gap[slot] + gap[other]
                    || abs(normalX[slot] + normalX[other]) > TOUCH || abs(normalY[slot] + normalY[other]) > TOUCH) {
                continue;
            }
            normalSpeed[slot] = max(0, -normalSpeed[other]);
            depth[slot] = 0;
            squeezed |= 1 << slot;
        }
    }

    private void rebound(double bodyX, double bodyY, double approachX, double approachY, PhysicsParams params) {
        if (startY[BODY] >= py[BODY] - TOUCH && bodyY < -params.gravity() * dt * HammerPhysics.STEPS
                && params.slimeBounce() > 0 && vy[BODY] <= SETTLED) {
            // A braking hammer may have taken some of the fall's energy before the pot reaches the surface.
            double fall = params.gravity() * ((bodyMass + 1 - balance) * (startY[BODY] - py[BODY])
                    + balance * (startY[HAMMER] - py[HAMMER]));
            double lost = kineticEnergy(bodyX, bodyY, approachX, approachY) + fall
                    - kineticEnergy(vx[BODY], vy[BODY], vx[HAMMER], vy[HAMMER]);
            double limit = sqrt(vy[BODY] * vy[BODY] + 2 * max(0, lost) / bodyMass);
            // Apply the rebound at the pot alone. The head pivots about the hammer's mass, as for any body impulse.
            double impulse = (min(limit, -bodyY * params.slimeBounce()) - vy[BODY]) / inverse[BODY][BODY];
            vy[BODY] += impulse * inverse[BODY][BODY];
            vy[HAMMER] += impulse * inverse[BODY][HAMMER];
            // A planted head reacts immediately. Carrying its downward speed forward would report another strike.
            if (vy[HAMMER] < 0) {
                boolean inclined = reachesFace(HAMMER, 0, -2 * TOUCH, 0);
                if (!inclined && sweep(HAMMER, -TOUCH, true) > -TOUCH) {
                    stop(HAMMER, 0, 1);
                } else if (inclined
                        && clip.firstHit(terrain, SHAPES[HAMMER], px[HAMMER], py[HAMMER], 0, -2 * TOUCH) != null
                        && vx[HAMMER] * clip.nx + vy[HAMMER] * clip.ny < 0) {
                    stop(HAMMER, clip.nx, clip.ny);
                }
            }
            capPotSpeed();
        }
    }

    private double kineticEnergy(double bodyX, double bodyY, double headX, double headY) {
        double hammerX = (1 - balance) * bodyX + balance * headX;
        double hammerY = (1 - balance) * bodyY + balance * headY;
        return .5 * (bodyMass * (bodyX * bodyX + bodyY * bodyY) + hammerX * hammerX + hammerY * hammerY);
    }

    private void pushOut(int mass, double freeX, double freeY) {
        for (int direction = 0; direction < slots / 2; direction++) {
            int slot = slot(mass, direction);
            double out = min(depth[slot], PUSH_OUT);
            if (out == 0) {
                continue;
            }
            // A turn can renew the same overlap every substep. Adding a push after the sweep has
            // already cleared it can drive even a speed-capped pot past the server's tick limit.
            double away = normalX[slot] * freeX + normalY[slot] * freeY - normalSpeed[slot] * dt;
            double extra = max(0, out - max(0, away));
            if (extra > 0 && direction >= QUADRANT) {
                moveAcrossFaces(mass, normalX[slot] * extra, normalY[slot] * extra, false);
            } else if (extra > 0) {
                boolean vertical = NORMAL_X[direction] == 0;
                slide(mass, vertical, (vertical ? NORMAL_Y[direction] : NORMAL_X[direction]) * extra);
            }
        }
    }

    int remainingSolves() {
        return min(MAX_OUTER_LOOPS - outerLoops, (MAX_TOTAL_PASSES - totalPasses) / MAX_PASSES);
    }

    double frictionCap(int slot) {
        return passing[slot] ? 0 : friction[slot] * normalImpulse[slot];
    }

    private boolean narrowFriction(boolean canBracket, boolean fellBack) {
        boolean retry = false;
        if (canBracket) {
            for (int slot = 0; slot < slots; slot++) {
                double cap = frictionCap(slot);
                double slip = abs(tangentImpulse[slot]);
                if (slip > cap + SETTLED) {
                    narrowing[slot] = true;
                    gripHigh[slot] = min(gripHigh[slot], grip[slot]);
                    capHigh[slot] = cap;
                    if (gripLow[slot] > cap) {
                        gripLow[slot] = cap;
                        capLow[slot] = cap;
                    }
                    grip[slot] = nextBracket(gripLow[slot], capLow[slot], gripHigh[slot], capHigh[slot]);
                    retry = true;
                } else if (narrowing[slot]) {
                    double tol = max(SETTLED, GRIP_TOLERANCE * gripHigh[slot]);
                    if (slip < grip[slot] - SETTLED || cap - grip[slot] <= tol) {
                        gripLow[slot] = gripHigh[slot] = grip[slot];
                        narrowing[slot] = false;
                    } else {
                        gripLow[slot] = max(gripLow[slot], grip[slot]);
                        capLow[slot] = cap;
                        if (gripHigh[slot] - gripLow[slot] > tol) {
                            grip[slot] = nextBracket(gripLow[slot], capLow[slot], gripHigh[slot], capHigh[slot]);
                            retry = true;
                        } else {
                            gripHigh[slot] = gripLow[slot];
                            narrowing[slot] = false;
                        }
                    }
                }
            }
            return retry;
        }
        // Once bracketing hits its pass or iteration budget, drop any remaining overshoot straight onto a
        // valid lower bound, then zero if coupled contacts still unload each other.
        for (int slot = 0; slot < slots; slot++) {
            double cap = frictionCap(slot);
            if (abs(tangentImpulse[slot]) > cap + SETTLED) {
                double next = !fellBack ? (gripLow[slot] > 0 ? min(gripLow[slot], cap) : cap) : 0;
                if (next >= grip[slot] - SETTLED) {
                    next = 0;
                }
                grip[slot] = gripLow[slot] = gripHigh[slot] = next;
                narrowing[slot] = false;
                retry = true;
            }
        }
        return retry;
    }

    private static double nextBracket(double lo, double capLo, double hi, double capHi) {
        double span = hi - lo;
        if (capHi > 0 && capLo > lo && hi > capHi) {
            double secant = (lo * (hi - capHi) + hi * (capLo - lo)) / ((capLo - lo) + (hi - capHi));
            return clamp(secant, lo + .05 * span, hi - .05 * span);
        }
        return .5 * (lo + hi);
    }

    // Clipping the two motors independently would turn excess horizontal force into vertical motion.
    private double pushLimit(double x, double y, double hold, double force) {
        double available = force * WALL_PUSH_TIME / bodyMass - abs(y * hold);
        return max(0, available) / max(abs(x), TOUCH);
    }

    private void capPotSpeed() {
        double speed = hypot(vx[BODY], vy[BODY]);
        if (speed > HammerPhysics.MAX_POT_SPEED) {
            vx[BODY] *= HammerPhysics.MAX_POT_SPEED / speed;
            vy[BODY] *= HammerPhysics.MAX_POT_SPEED / speed;
        }
    }

    private static double surface(Box box, int direction) {
        if (NORMAL_X[direction] != 0) {
            return direction == LEFT ? box.sideRight() : box.sideLeft();
        }
        return direction == FLOOR ? box.top() : box.bottom();
    }

    private boolean nearerBox(int mass, Box candidate, Box current, boolean vertical) {
        return candidate.nearerThan(current, !vertical, vertical ? px[mass] : py[mass]);
    }

    private int impactBlock(@Nullable Box source, int direction) {
        if (source == null) {
            return 0;
        }
        if (direction >= QUADRANT) {
            return inclineMaterial(source, direction);
        }
        // The server checks the block against the final head pose. The box that supplied the grip
        // can be a whole tile behind the head by then.
        boolean wall = NORMAL_X[direction] != 0;
        double centre = wall ? py[HAMMER] : px[HAMMER];
        double face = surface(source, direction);
        double headFace = wall ? px[HAMMER] - NORMAL_X[direction] * HEAD : py[HAMMER] - NORMAL_Y[direction] * HEAD;
        if (source.sideGap(wall, centre) <= HEAD || abs(headFace - face) > TOUCH) {
            return source.block();
        }
        double closest = POSITIVE_INFINITY;
        int block = source.block();
        boolean sameMaterial = false;
        for (var box : terrain) {
            double gap = box.sideGap(wall, centre);
            if (gap > HEAD || abs(surface(box, direction) - face) > TOUCH) {
                continue;
            }
            sameMaterial |= box.block() == source.block();
            if (gap < closest || (gap == closest && box.block() < block)) {
                closest = gap;
                block = box.block();
            }
        }
        // A split within the struck material is still the same contact. A matching tile on
        // the far side of a different material cannot extend that contact.
        if (sameMaterial && block != source.block()) {
            double low = wall ? source.bottom() : source.left();
            double high = wall ? source.top() : source.right();
            double edge = centre < low ? low : high;
            if (!beyondFace(direction, face, edge, centre - edge, HEAD, source)) {
                return source.block();
            }
        }
        return block;
    }

    private static boolean sameIncline(Box a, Box b, boolean upper) {
        double x = b.left();
        return upper ? abs(a.upperGrade() - b.upperGrade()) <= TOUCH && abs(a.topAt(x) - b.topAt(x)) <= TOUCH
                : abs(a.lowerGrade() - b.lowerGrade()) <= TOUCH && abs(a.bottomAt(x) - b.bottomAt(x)) <= TOUCH;
    }

    // A turn can place a corner just beneath an internal join. The nearest plane of each
    // tile alone can then be an artificial end cap, even though the continuous face is
    // closer than either exposed end. Only overlap recovery needs the connected span.
    private Box joinedIncline(Box source) {
        double left = source.left(), right = source.right();
        double sideLeft = source.sideLeft(), sideRight = source.sideRight();
        for (int pass = 0; pass < terrain.size(); pass++) {
            double beforeLeft = left, beforeRight = right;
            for (var next : terrain) {
                if (next.velocityU() != source.velocityU() || next.velocityV() != source.velocityV()
                        || next.left() > right + TOUCH || next.right() < left - TOUCH
                        || (next.left() >= left && next.right() <= right) || next.sideLeft() > sideRight + TOUCH
                        || next.sideRight() < sideLeft - TOUCH || !sameIncline(source, next, true)
                        || !sameIncline(source, next, false)) {
                    continue;
                }
                left = min(left, next.left());
                right = max(right, next.right());
                sideLeft = min(sideLeft, next.sideLeft());
                sideRight = max(sideRight, next.sideRight());
            }
            if (left == beforeLeft && right == beforeRight) {
                break;
            }
        }
        if (left == source.left() && right == source.right()) {
            return source;
        }
        return new Box(left,
                       min(source.bottomAt(left), source.bottomAt(right)),
                       right,
                       max(source.topAt(left), source.topAt(right)),
                       source.friction(),
                       source.gripSpeed(),
                       source.block(),
                       source.springy()).withRises((right - left) * source.lowerGrade(),
                                                   (right - left) * source.upperGrade())
                                        .clipSides(sideLeft, sideRight)
                                        .withBelt(source.belt())
                                        .withVelocity(source.velocityU(), source.velocityV());
    }

    private int inclineMaterial(Box source, int direction) {
        boolean upper = direction < QUADRANT + 2;
        double x = px[HAMMER] + ((direction & 1) == 0 ? -HEAD : HEAD);
        double y = py[HAMMER] + (upper ? -HEAD : HEAD);
        if ((x >= source.left() - TOUCH && x <= source.right() + TOUCH)
                || abs((upper ? source.topAt(x) : source.bottomAt(x)) - y) > TOUCH) {
            return source.block();
        }
        Box best = null;
        for (Box box : terrain) {
            if (x >= box.left() - TOUCH && x <= box.right() + TOUCH && sameIncline(source, box, upper)
                    && (best == null || nearerBox(HAMMER, box, best, true))) {
                best = box;
            }
        }
        return best == null ? source.block() : best.block();
    }

    private boolean pastIncline(int slot, double along, double covered) {
        Box source = contactBox[slot];
        boolean forward = along > 0;
        double x = forward ? source.right() - clearAhead[slot] : source.left() + clearBack[slot];
        double edge = x + copySign(covered, along);
        double end = x + along;
        for (int step = 0; step < terrain.size(); step++) {
            double old = edge;
            for (Box box : terrain) {
                if (edge >= box.left() - TOUCH && edge <= box.right() + TOUCH
                        && sameIncline(source, box, normalY[slot] > 0)) {
                    edge = forward ? max(edge, box.right()) : min(edge, box.left());
                    if (forward ? end <= edge + TOUCH : end >= edge - TOUCH) {
                        return false;
                    }
                }
            }
            if (old == edge) {
                break;
            }
        }
        return true;
    }

    private boolean passesEdge(int slot, double along) {
        double covered = along > 0 ? clearAhead[slot] : clearBack[slot];
        if (slot >= AXES) {
            return abs(along) > covered + TOUCH && pastIncline(slot, along, covered);
        }
        double distance = abs(along);
        if (distance <= covered) {
            return false;
        }
        // Only the head can travel its full width in one substep. It can leave the last box it touched
        // at the start and still be sliding along the same face on adjoining tiles.
        if (massOf(slot) != HAMMER || covered < 2 * HEAD - TOUCH) {
            return true;
        }
        int dir = dirOf(slot);
        boolean wall = NORMAL_X[dir] != 0;
        int normal = wall ? NORMAL_X[dir] : NORMAL_Y[dir];
        double face = (wall ? px[HAMMER] : py[HAMMER]) - normal * (HEAD + gap[slot]);
        double centre = wall ? py[HAMMER] : px[HAMMER];
        return beyondFace(dir, face, centre, along, covered, null);
    }

    private boolean beyondFace(int dir,
                               double face,
                               double centre,
                               double along,
                               double covered,
                               @Nullable Box material) {
        boolean wall = NORMAL_X[dir] != 0;
        double distance = abs(along);
        record Span(double start, double end) {
        }
        var spans = new ArrayList<Span>();
        for (var box : terrain) {
            if ((material != null && box.block() != material.block()) || abs(surface(box, dir) - face) > TOUCH) {
                continue;
            }
            double low = wall ? box.bottom() : box.left();
            double high = wall ? box.top() : box.right();
            double start = HEAD + (along > 0 ? low - centre : centre - high);
            double end = HEAD + (along > 0 ? high - centre : centre - low);
            if (end > covered && start < distance) {
                spans.add(new Span(start, end));
            }
        }
        spans.sort(Comparator.comparingDouble(Span::start));
        for (var span : spans) {
            if (span.start() > covered + TOUCH) {
                break;
            }
            covered = max(covered, span.end());
        }
        return distance > covered;
    }

    // Each end of the shaft rounds independently at the precision of its world coordinates.
    double travelTolerance() {
        double x = max(abs(px[BODY]), abs(px[HAMMER]));
        double y = max(abs(py[BODY]), abs(py[HAMMER]));
        return max(1e-12, 2 * ulp(max(x, y)));
    }

    private double outsideTravel() {
        double length = hypot(px[HAMMER] - px[BODY] - shoulderX, py[HAMMER] - py[BODY] - SHOULDER);
        return abs(length - clamp(length, MIN, MAX));
    }

    private void support() {
        springy = false;
        load = normalImpulse[slot(BODY, FLOOR)] / dt;
        overhang = 0;
        slopeAngle = 0;
        double torque = 0;
        for (int slot = AXES; slot < slots && massOf(slot) == BODY; slot++) {
            if (normalY[slot] > 0 && normalImpulse[slot] > 0) {
                // Static friction supplies the rest of the vertical reaction on a slope.
                double force = (normalImpulse[slot] * normalY[slot] + tangentImpulse[slot] * normalX[slot]) / dt;
                // Uphill sliding can make friction pull down harder than the normal pushes up.
                // Such a face does not carry any weight and cannot reverse the supporting grade.
                if (force <= 0) {
                    continue;
                }
                load += force;
                torque += force * atan2(-normalX[slot], normalY[slot]);
            }
        }
        if (load > SETTLED) {
            slopeAngle = torque / load;
        }
        double left = px[BODY] + SHAPES[BODY][0][0], right = px[BODY] + SHAPES[BODY][0][2];
        double low = POSITIVE_INFINITY, high = NEGATIVE_INFINITY;
        for (Box box : terrain) {
            // The solve snaps the bottom exactly onto the face it rests on.
            if (abs(box.top() - py[BODY]) > 1e-6 || max(left - box.sideRight(), box.sideLeft() - right) >= -TOUCH) {
                continue;
            }
            if (box.upperRise() != 0) {
                if (slopeAngle != 0 || load <= SETTLED) {
                    continue;
                }
                double tip = box.upperRise() > 0 ? box.right() : box.left();
                if (tip >= left - TOUCH && tip <= right + TOUCH) {
                    low = min(low, tip);
                    high = max(high, tip);
                }
                continue;
            }
            springy |= box.springy();
            low = min(low, max(left, box.left()));
            high = max(high, min(right, box.right()));
        }
        // Faces on both sides of the middle carry it between them, so only the outermost ends count.
        if (low <= high) {
            overhang = px[BODY] - clamp(px[BODY], low, high);
        }
    }

    // Finds, for each direction, the nearest face that this mass's shapes already overlap side-on. A block
    // that is diagonally away is left to the sweep, because which of its faces gets hit depends on the
    // velocities this solve has yet to produce.
    private void collect(int mass, double approachX, double approachY, PhysicsParams params) {
        // A closer face inside TOUCH can put an earlier neighbour outside it. In that case only,
        // collect again against the final gaps so grip and face length cannot depend on box order.
        if (collectFaces(mass, approachX, approachY, params)) {
            collectFaces(mass, approachX, approachY, params);
        }
    }

    private boolean collectFaces(int mass, double approachX, double approachY, PhysicsParams params) {
        boolean narrowed = false;
        int seen = 0;
        for (double[] shape : SHAPES[mass]) {
            double left = px[mass] + shape[0], bottom = py[mass] + shape[1];
            double right = px[mass] + shape[2], top = py[mass] + shape[3];
            for (Box box : terrain) {
                double fromLeft = left - box.sideRight(), fromRight = box.sideLeft() - right;
                double fromBelow = bottom - box.top(), fromAbove = box.bottom() - top;
                double gapX = max(fromLeft, fromRight), gapY = max(fromBelow, fromAbove);
                int direction;
                double nx, ny, distance;
                if (box.needsClip()) {
                    distance = clip.separation(box, left, bottom, right, top);
                    if (distance < -TOUCH && box.inclined() && (clip.nx == 0 || clip.ny == 0)) {
                        box = joinedIncline(box);
                        distance = clip.separation(box, left, bottom, right, top);
                    }
                    nx = clip.nx;
                    ny = clip.ny;
                    direction = direction(nx, ny);
                    if (direction >= QUADRANT) {
                        double projected = (nx < 0 ? right : left) - nx * distance;
                        if (distance > TOUCH && (projected < box.left() - TOUCH || projected > box.right() + TOUCH)) {
                            continue;
                        }
                    } else if (distance > TOUCH || (ny == 0 ? gapY : gapX) >= -TOUCH) {
                        // An end cap can be internal to a run. The sweep decides whether it is exposed.
                        continue;
                    }
                } else {
                    if (gapX >= -TOUCH && gapY >= -TOUCH) {
                        continue;
                    }
                    boolean aboveOrBelow = gapX < -TOUCH && (gapY >= -TOUCH || gapY >= gapX);
                    direction = aboveOrBelow ? (fromBelow >= fromAbove ? FLOOR : CEILING)
                            : (fromLeft >= fromRight ? LEFT : RIGHT);
                    nx = NORMAL_X[direction];
                    ny = NORMAL_Y[direction];
                    distance = aboveOrBelow ? gapY : gapX;
                }
                boolean vertical = ny != 0;
                int slot = slot(mass, direction);
                if (distance < -TOUCH) {
                    depth[slot] = max(depth[slot], -distance);
                }
                distance = max(distance, 0);
                if (distance > gap[slot] + TOUCH) {
                    continue;
                }
                // Only the pot's bottom rubs; its sides and the torso slide freely.
                double rub = shape == SHAPES[BODY][0] && ny > 0 ? box.friction() * params.potGrip() : 0;
                if (mass == HAMMER) {
                    // A head that arrives skimming a face slides along it almost freely and only bites once it
                    // has slowed, so a hammer swung under the pot grazes the floor instead of stopping dead on it.
                    // Each block's own grip speed decides this before the blocks of one face are compared.
                    double sliding = abs(approachY * nx - approachX * ny - box.tangentSpeed(nx, ny));
                    double skim = clamp(sliding / box.gripSpeed() - 1, 0, 1);
                    rub = box.friction() * (params.headGrip() + skim * (params.headSlip() - params.headGrip()));
                }
                double back = vertical ? right - box.sideLeft() : top - box.bottom();
                double ahead = vertical ? box.sideRight() - left : box.top() - bottom;
                if (direction >= QUADRANT) {
                    double corner = nx < 0 ? right : left;
                    back = corner - box.left();
                    ahead = box.right() - corner;
                }
                // Use the same rounded limit in both orders. Subtracting TOUCH from the farther gap can lose a tie.
                boolean fresh = distance + TOUCH < gap[slot] || (seen & (1 << slot)) == 0;
                seen |= 1 << slot;
                narrowed |= !fresh && distance < gap[slot];
                double speed = moving ? min(box.normalSpeed(nx, ny), HammerPhysics.MAX_POT_SPEED) : 0;
                if (fresh || speed > normalSpeed[slot] || (speed == normalSpeed[slot] && (rub > friction[slot]
                        || (rub == friction[slot] && preferContact(mass, box, slot, nx, ny))))) {
                    selectFace(slot, box, nx, ny, back, ahead);
                    friction[slot] = rub;
                    normalSpeed[slot] = speed;
                }
                if (direction < QUADRANT) {
                    // Blocks at the same distance are one face, as long as the longest of them.
                    clearBack[slot] = fresh ? back : max(clearBack[slot], back);
                    clearAhead[slot] = fresh ? ahead : max(clearAhead[slot], ahead);
                }
                gap[slot] = min(gap[slot], distance);
            }
        }
        return narrowed;
    }

    private boolean preferContact(int mass, Box box, int slot, double nx, double ny) {
        // Slicing the same plane at different widths can change the reconstructed normal by a few ulps.
        // Quantize once per face so three nearly parallel faces still have a transitive ordering.
        if (nx != normalX[slot]) {
            long steepness = round(abs(nx) / TOUCH), previous = round(abs(normalX[slot]) / TOUCH);
            if (steepness != previous) {
                return steepness > previous;
            }
        }
        boolean active = box.tangentSpeed(nx, ny) != 0;
        // At the crest the next belt overlaps the pot before its center leaves the stationary end cap.
        return active != (tangentSpeed[slot] != 0) ? active : nearerBox(mass, box, contactBox[slot], ny != 0);
    }

    private void selectFace(int slot, Box box, double nx, double ny, double back, double ahead) {
        contactBox[slot] = box;
        tangentSpeed[slot] = box.tangentSpeed(nx, ny);
        if (slot >= AXES) {
            normalX[slot] = nx;
            normalY[slot] = ny;
            // pastIncline reconstructs the corner from the selected tile's own end.
            // It follows the other pieces from there, even when one ends at this corner.
            clearBack[slot] = back;
            clearAhead[slot] = ahead;
        }
    }

    // Drives the head's speed relative to the body along (nx, ny) to the target, keeping the summed impulse
    // within [low, high].
    private double pair(int row, double nx, double ny, double target, double low, double high, double response) {
        double speed = (vx[HAMMER] - vx[BODY]) * nx + (vy[HAMMER] - vy[BODY]) * ny;
        double sum = clamp((pairImpulse[row] + (target - speed) * pairMass) * response, low, high);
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
    private double contact(int slot, boolean lastSolve) {
        int mass = massOf(slot);
        double nx = normalX[slot], ny = normalY[slot];
        double own = inverse[mass][mass];
        double closing = vx[mass] * nx + vy[mass] * ny - normalSpeed[slot];
        double sum = passing[slot] ? 0 : max(0, normalImpulse[slot] + (-gap[slot] / dt - closing) / own);
        double normal = sum - normalImpulse[slot];
        normalImpulse[slot] = sum;
        for (int point = BODY; point <= HAMMER; point++) {
            vx[point] += normal * inverse[mass][point] * nx;
            vy[point] += normal * inverse[mass][point] * ny;
        }
        double sliding = vy[mass] * nx - vx[mass] * ny - tangentSpeed[slot];
        // With no retries left, the grip may only decrease. Following increases in the normal load
        // here would let coupled wall and floor friction feed on each other.
        if (lastSolve) {
            grip[slot] = min(grip[slot], frictionCap(slot));
        }
        double limit = passing[slot] ? 0 : grip[slot];
        sum = clamp(tangentImpulse[slot] - sliding / own, -limit, limit);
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
    private void stop(int mass, double nx, double ny) {
        stop(mass, nx, ny, 0);
    }

    private void stop(int mass, double nx, double ny, double surfaceNormalSpeed) {
        double impulse = (surfaceNormalSpeed - (vx[mass] * nx + vy[mass] * ny)) / inverse[mass][mass];
        for (int point = BODY; point <= HAMMER; point++) {
            vx[point] += impulse * inverse[mass][point] * nx;
            vy[point] += impulse * inverse[mass][point] * ny;
        }
        held[mass] = true;
    }

    private boolean reachesFace(int mass, double dx, double dy, double seconds) {
        if (slots == AXES) {
            return false;
        }
        // Test the whole rectangle spanning both axis orders. A ramp elsewhere in the
        // terrain cache must not affect rounding or the way a flat corner is cleared.
        for (Box box : seconds > 0 ? traces : terrain) {
            if (!box.needsClip()) {
                continue;
            }
            if (box.sweep() != null && seconds > 0) {
                for (double[] shape : SHAPES[mass]) {
                    double left = px[mass] + shape[0], bottom = py[mass] + shape[1];
                    double right = px[mass] + shape[2], top = py[mass] + shape[3];
                    var end = box.sweep()
                                 .end();
                    if (left + min(0, dx) <= max(box.sideRight(), end.sideRight()) + TOUCH
                            && right + max(0, dx) >= min(box.sideLeft(), end.sideLeft()) - TOUCH
                            && bottom + min(0, dy) <= max(box.top(), end.top()) + TOUCH
                            && top + max(0, dy) >= min(box.bottom(), end.bottom()) - TOUCH) {
                        return true;
                    }
                }
                continue;
            }
            double du = dx - seconds * box.velocityU(), dv = dy - seconds * box.velocityV();
            for (double[] shape : SHAPES[mass]) {
                double left = px[mass] + shape[0] + min(0, du);
                double bottom = py[mass] + shape[1] + min(0, dv);
                double right = px[mass] + shape[2] + max(0, du);
                double top = py[mass] + shape[3] + max(0, dv);
                if (left <= box.sideRight() + TOUCH && right >= box.sideLeft() - TOUCH && bottom <= box.top() + TOUCH
                        && top >= box.bottom() - TOUCH && clip.separation(box, left, bottom, right, top) <= TOUCH) {
                    return true;
                }
            }
        }
        return false;
    }

    // A two-axis detour would walk through a diagonal plate. Clip the straight segment and spend
    // the remaining motion along the struck face. A corner can consume more than one projection.
    private void moveAcrossFaces(int mass, double dx, double dy, boolean resolve) {
        sweptSpeed = 0;
        sweptSource = null;
        double remaining = moving && resolve ? dt : 0;
        double elapsed = 0, lastX = 0, lastY = 0;
        var obstacles = resolve ? traces : terrain;
        for (int pass = 0; pass < 6 && (dx != 0 || dy != 0 || remaining > 0); pass++) {
            if (mass == BODY && (!resolve || moving)) {
                double scale = reachableFraction(dx, dy);
                dx *= scale;
                dy *= scale;
            }
            var block = clip.firstHit(obstacles, SHAPES[mass], px[mass], py[mass], dx, dy, elapsed, remaining);
            px[mass] += dx * clip.time;
            py[mass] += dy * clip.time;
            if (block == null) {
                break;
            }
            double nx = clip.nx, ny = clip.ny;
            dx *= 1 - clip.time;
            dy *= 1 - clip.time;
            elapsed += remaining * clip.time;
            remaining *= 1 - clip.time;
            double surfaceNormalSpeed = block.normalSpeed(nx, ny);
            int direction = direction(nx, ny);
            int slot = slot(mass, direction);
            if (resolve && surfaceNormalSpeed > 0) {
                // Retrying a pushing face against its opposite would spend every pass at
                // time zero, losing the rest of the motion along the stationary surface.
                boolean pinned = ((squeezed & (1 << slot)) != 0 && block == contactBox[slot])
                        || (clip.time <= TOUCH && abs(nx + lastX) <= TOUCH && abs(ny + lastY) <= TOUCH);
                // A grazing intersection can outrun either mass. The deck may overtake us,
                // but it cannot grant extra travel or hide the next fixed obstacle.
                double outward = remaining * surfaceNormalSpeed - dx * nx - dy * ny;
                if (pinned || surfaceNormalSpeed > HammerPhysics.MAX_POT_SPEED
                        || (mass == BODY && reachableFraction(dx + nx * outward, dy + ny * outward) < 1)) {
                    obstacles = obstacles.stream()
                                         .filter(candidate -> candidate != block)
                                         .toList();
                    if (pinned) {
                        continue;
                    }
                    surfaceNormalSpeed = min(surfaceNormalSpeed, HammerPhysics.MAX_POT_SPEED);
                }
            }
            lastX = nx;
            lastY = ny;
            double inward = dx * nx + dy * ny - remaining * surfaceNormalSpeed;
            dx -= nx * inward;
            dy -= ny * inward;
            if (resolve && !(normalImpulse[slot] > 0 && abs(inward) <= TOUCH)) {
                double speed = surfaceNormalSpeed - (vx[mass] * nx + vy[mass] * ny);
                if (speed > sweptSpeed) {
                    sweptSpeed = speed;
                    sweptSource = block;
                    sweptDirection = direction;
                }
                if (speed > 0) {
                    stop(mass, nx, ny, surfaceNormalSpeed);
                }
            }
        }
    }

    private double reachableFraction(double dx, double dy) {
        double x = px[BODY] - startX[BODY], y = py[BODY] - startY[BODY];
        double limit = HammerPhysics.MAX_POT_SPEED * dt;
        if (hypot(x + dx, y + dy) <= limit) {
            return 1;
        }
        double a = dx * dx + dy * dy;
        double b = x * dx + y * dy;
        double c = x * x + y * y - limit * limit;
        return a == 0 ? 0 : clamp((sqrt(max(0, b * b - a * c)) - b) / a, 0, 1);
    }

    // How far the mass can move along one axis before a shape meets a block it is beside.
    private double sweep(int mass, double move, boolean vertical) {
        swept = null;
        double free = move;
        for (double[] shape : SHAPES[mass]) {
            double left = px[mass] + shape[0], bottom = py[mass] + shape[1];
            double right = px[mass] + shape[2], top = py[mass] + shape[3];
            for (Box box : terrain) {
                if (box.needsClip()) {
                    continue;
                }
                double low = vertical ? bottom : left, high = vertical ? top : right;
                double boxLow = vertical ? box.bottom() : box.left(), boxHigh = vertical ? box.top() : box.right();
                double beside = vertical ? max(left - box.sideRight(), box.sideLeft() - right)
                        : max(bottom - box.top(), box.bottom() - top);
                if (beside >= -TOUCH) {
                    continue;
                }
                double limit = move > 0 && high <= boxLow + TOUCH ? max(0, boxLow - high)
                        : move < 0 && low >= boxHigh - TOUCH ? min(0, boxHigh - low) : move;
                if (abs(limit) < abs(free) || (mass == HAMMER && swept != null && limit == free
                        && nearerBox(HAMMER, box, swept, vertical))) {
                    free = limit;
                    swept = box;
                }
            }
        }
        return free;
    }

    // Straight-line motion carries a swinging head off its arc, and a sweep can stop one mass short. Moving
    // the masses back to a length inside the travel fixes that without touching the velocities.
    private void keepWithinTravel(double tolerance) {
        // A mass that is pressed against terrain stays put, so a hanging body does not drag its head along
        // the ledge. Otherwise the split keeps the centre of mass where it is.
        double preferred = held[HAMMER] == held[BODY] ? headShare : held[HAMMER] ? 0 : 1;
        for (int attempt = 0; attempt < 7; attempt++) {
            double x = px[HAMMER] - px[BODY] - shoulderX, y = py[HAMMER] - py[BODY] - SHOULDER, length = hypot(x, y);
            double target = clamp(length, MIN, MAX);
            if (abs(length - target) < tolerance) {
                return;
            }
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
                if (attempt % 2 == 1) {
                    slide(HAMMER, vertical, fitted);
                } else {
                    slide(BODY, vertical, -fitted);
                }
            }
        }
    }

    private void slide(int mass, boolean vertical, double move) {
        if (reachesFace(mass, vertical ? 0 : move, vertical ? move : 0, 0)) {
            moveAcrossFaces(mass, vertical ? 0 : move, vertical ? move : 0, false);
            return;
        }
        if (mass == BODY) {
            // Overlap recovery and restoring shaft length can move the pot after the velocity cap.
            // Keep the total displacement inside the circle the pot can reach in one substep.
            double dx = px[BODY] - startX[BODY], dy = py[BODY] - startY[BODY];
            double along = vertical ? dy : dx, across = vertical ? dx : dy;
            double limit = HammerPhysics.MAX_POT_SPEED * dt;
            double reach = sqrt(max(0, limit * limit - across * across));
            move = clamp(move, min(0, -reach - along), max(0, reach - along));
        }
        if (vertical) {
            py[mass] += sweep(mass, move, true);
        } else {
            px[mass] += sweep(mass, move, false);
        }
    }
}
