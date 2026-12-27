package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.HammerPhysics.Impact;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import org.jetbrains.annotations.Nullable;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEPS;
import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;

// The driver's side of a pot: it turns frames of any length into fixed substeps, shares each frame's mouse
// counts between them, and gathers every STEPS substeps into the state that goes to the server.
public final class PotDrive {
    public interface Events {
        // The plane has turned and the head has yet to be fitted to it: terrain cut for the old plane is stale.
        default void onTurn(PotPhysicsState state) {
        }

        // stepOfTick counts from 1 within the tick being gathered, as Strike.step does.
        default void onSubstep(PotPhysicsState state, Impact impact, int stepOfTick) {
        }

        default void onSyncTick(State synced) {
        }
    }

    // Follows, in order, all that moves the pot: enough to move another one exactly the same way.
    public interface Recorder {
        // Returns the state to go on from: this one, or another that a State could only round.
        PotPhysicsState onReset(PotPhysicsState state);

        void onTurn(PotPhysicsState state);

        // The substep took one of the equal shares its frame's mouse counts were split into.
        void onSubstep(PotPhysicsState state, double frameU, double frameV, int shares);
    }

    private PotPhysicsState state;
    private @Nullable Recorder recorder;
    private double accumulator;
    private double pendingMouseU, pendingMouseV;
    private int substepsSinceSync;
    private int turnDirection, pendingSnap;
    private boolean snapped;
    private float syncImpact, syncScrape, syncPot;
    private @Nullable Strike syncStrike;
    private int syncStrikeBlock, syncScrapeBlock;
    private State prevPose, currPose;

    public PotDrive(PotPhysicsState state) {
        this.state = state;
        prevPose = currPose = capture(state);
    }

    public PotPhysicsState state() {
        return state;
    }

    public void record(Recorder recorder) {
        this.recorder = recorder;
    }

    // Starts again from a pose the server holds, and returns the pose to draw.
    public State reset(State data, CollisionWorld world) {
        state = new PotPhysicsState(data.x(), data.y(), data.z(), data.yaw());
        state.length = Math.clamp(data.length(), PotPhysicsState.MIN, PotPhysicsState.MAX);
        state.angle = data.angle();
        state.tilt = Math.clamp(data.tilt(), -PotPhysicsState.MAX_TILT, PotPhysicsState.MAX_TILT);
        state.aim(data.targetU(), data.targetV());
        HammerPhysics.fitToPlane(state, world);
        accumulator = 0;
        clearInput();
        substepsSinceSync = 0;
        clearSync();
        if (recorder != null) {
            state = recorder.onReset(state);
        }
        prevPose = currPose = capture(state);
        return currPose;
    }

    // Raw mouse counts, +dv up the screen. They wait for the next frame that runs a substep.
    public void addMouse(double du, double dv) {
        pendingMouseU += du;
        pendingMouseV += dv;
    }

    public void clearMouse() {
        pendingMouseU = pendingMouseV = 0;
    }

    public void clearInput() {
        clearMouse();
        pendingSnap = 0;
    }

    // What a turn key does: the plane goes to a yaw about the pot, and a head that the new plane has a block
    // for moves out of it.
    public static void turnTo(PotPhysicsState state, double yawDeg, CollisionWorld world) {
        state.setPlaneYaw(yawDeg);
        HammerPhysics.fitToPlane(state, world);
    }

    // The caller must discard its cached slice before an immediate snap. A deferred snap notifies
    // the frame that actually needs the new slice.
    public void snapCardinal(int direction, CollisionWorld world) {
        if (direction == 0) {
            return;
        }
        // The server sees only the plane at either end of a tick. Reversing within it can leave lateral
        // motion with no visible turn, and two snaps can exceed the per-tick yaw limit.
        pendingSnap = Integer.signum(direction);
        if (!snapped && turnDirection != -pendingSnap) {
            applySnap(world, null);
        }
    }

    private void applySnap(CollisionWorld world, @Nullable Events events) {
        turnDirection = pendingSnap;
        pendingSnap = 0;
        snapped = true;
        state.snapCardinal(turnDirection);
        if (events != null) {
            events.onTurn(state);
        }
        HammerPhysics.fitToPlane(state, world);
        prevPose = currPose = capture(state);
        if (recorder != null) {
            recorder.onTurn(state);
        }
    }

    // Runs the substeps that dt seconds more make due. While not active the driver's input does not reach the
    // pot: the mouse counts are dropped and the plane does not turn.
    public void advance(double dt,
                        boolean active,
                        double smoothTurnDegPerSec,
                        CollisionWorld world,
                        PhysicsParams params,
                        Events events) {
        // Repeated subtraction loses a whole substep at some exact tick boundaries.
        accumulator += dt;
        int steps = (int) (accumulator / STEP_DT + 1e-12);
        accumulator = Math.max(0, accumulator - steps * STEP_DT);
        double frameU = 0, frameV = 0;
        if (!active) {
            clearInput();
        } else if (steps > 0) {
            frameU = pendingMouseU;
            frameV = pendingMouseV;
            clearMouse();
        }
        double turn = active ? smoothTurnDegPerSec : 0;
        for (int i = 0; i < steps; i++) {
            if (pendingSnap != 0 && turnDirection == 0) {
                applySnap(world, events);
            }
            if (turn != 0 && turn * turnDirection >= 0) {
                turnDirection = turn < 0 ? -1 : 1;
                // A turn takes away the part of the speed and of the lean that points across the new plane,
                // so it is made a substep at a time: slices as long as the frame would take a different
                // amount at each frame rate.
                state.rotateDegrees(turn * STEP_DT);
                events.onTurn(state);
                HammerPhysics.fitToPlane(state, world);
                currPose = capture(state);
                if (recorder != null) {
                    recorder.onTurn(state);
                }
            }
            prevPose = currPose;
            var hit = HammerPhysics.substep(state, world.slice(state), frameU / steps, frameV / steps, params);
            if (recorder != null) {
                recorder.onSubstep(state, frameU, frameV, steps);
            }
            int stepOfTick = substepsSinceSync + 1;
            events.onSubstep(state, hit, stepOfTick);
            if (hit.speed() > syncImpact) {
                syncImpact = hit.speed();
                syncStrikeBlock = hit.strikeBlock();
                if (syncImpact >= PacketValidation.STRIKE_THRESHOLD) {
                    syncStrike = Strike.at(state, stepOfTick);
                }
            }
            if (hit.scrape() > syncScrape) {
                syncScrape = hit.scrape();
                syncScrapeBlock = hit.scrapeBlock();
            }
            syncPot = Math.max(syncPot, hit.potSpeed());
            currPose = capture(state);
            if (++substepsSinceSync >= STEPS) {
                // The server sounds a strike in preference to a scrape, so the block goes with that choice.
                int block = syncImpact >= PacketValidation.STRIKE_THRESHOLD ? syncStrikeBlock : syncScrapeBlock;
                events.onSyncTick(capture(state, syncImpact, syncScrape, block, syncPot, syncStrike));
                substepsSinceSync = 0;
                clearSync();
            }
        }
    }

    // The pose to draw: between the last two substeps, by how far the frame is into the next one.
    public State pose() {
        float alpha = Math.clamp((float) (accumulator / STEP_DT), 0f, 1f);
        State a = prevPose, b = currPose;
        float yaw = a.yaw() + alpha * (float) Math.IEEEremainder(b.yaw() - a.yaw(), 360);
        float angle = a.angle() + alpha * (float) Math.IEEEremainder(b.angle() - a.angle(), Math.PI * 2);
        return new State(a.x() + alpha * (b.x() - a.x()),
                         a.y() + alpha * (b.y() - a.y()),
                         a.z() + alpha * (b.z() - a.z()),
                         (float) PotPhysicsState.normalizeYaw(yaw),
                         angle,
                         a.length() + alpha * (b.length() - a.length()),
                         (float) state.targetU,
                         (float) state.targetV,
                         0,
                         0,
                         0,
                         0,
                         a.tilt() + alpha * (b.tilt() - a.tilt()));
    }

    private void clearSync() {
        turnDirection = 0;
        snapped = false;
        syncImpact = syncScrape = syncPot = 0;
        syncStrike = null;
        syncStrikeBlock = syncScrapeBlock = 0;
    }

    private static State capture(PotPhysicsState state) {
        return capture(state, 0, 0, 0, 0, null);
    }

    private static State capture(PotPhysicsState state,
                                 float impact,
                                 float scrape,
                                 int block,
                                 float potSpeed,
                                 @Nullable Strike strike) {
        return new State(state.x(),
                         state.v,
                         state.z(),
                         (float) state.plane.yawDeg(),
                         Math.clamp((float) state.angle, -(float) Math.PI, (float) Math.PI),
                         state.clampedLength(),
                         (float) state.targetU,
                         (float) state.targetV,
                         Math.clamp(impact, 0f, 160f),
                         Math.clamp(scrape, 0f, 160f),
                         block,
                         Math.clamp(potSpeed, 0f, 160f),
                         (float) state.tilt,
                         strike);
    }
}
