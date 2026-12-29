package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEPS;
import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;
import static dev.marulabs.potsledge.physics.PotPhysicsState.*;
import static org.junit.jupiter.api.Assertions.*;

class PotDriveTest {
    private static final PhysicsParams P = AcceptanceTest.MEASURED;
    private static final int[] FRAME_RATES = {30, 60, 144, 240, 500, 1000};
    private static final List<Box> FLOOR = List.of(new Box(-100, -1, 100, 0, P.stoneFriction(), P.gripSpeed(), 1));
    private static final CollisionWorld NO_SUBSTEP = s -> fail("Requested terrain before the next substep");
    private static final PotDrive.Events QUIET = new PotDrive.Events() {
    };

    private static PotPhysicsState headOnFloor() {
        var state = new PotPhysicsState(0, 0, 0, 0);
        state.setHeadOffset(.15, HEAD - SHOULDER);
        state.aim(state.headRelU(), state.headRelV());
        return state;
    }

    // How high a push down of 800 counts in 0.15 s throws the pot, the counts arriving a frame at a time.
    private static double pushPeak(int fps) {
        var state = headOnFloor();
        var drive = new PotDrive(state);
        double[] peak = {0};
        var events = new PotDrive.Events() {
            @Override
            public void onSubstep(PotPhysicsState stepped, HammerPhysics.Impact impact, int stepOfTick) {
                peak[0] = Math.max(peak[0], stepped.v);
            }
        };
        for (int f = 0; f < fps; f++) {
            double from = Math.min(.15, (double) f / fps), to = Math.min(.15, (f + 1.0) / fps);
            drive.addMouse(0, -5333 * (to - from));
            drive.advance(1.0 / fps, true, 0, s -> FLOOR, P, events);
        }
        return peak[0];
    }

    @Test
    void aPushThrowsThePotAsHighAtEveryFrameRate() {
        var state = headOnFloor();
        double fixed = 0;
        for (int i = 0; i < 320; i++) {
            HammerPhysics.substep(state, FLOOR, 0, i < 48 ? -5333 * STEP_DT : 0, P);
            fixed = Math.max(fixed, state.v);
        }
        assertTrue(fixed > 2, "the push only reached " + fixed);
        for (int fps : FRAME_RATES) {
            assertEquals(fixed, pushPeak(fps), Math.max(.1, fixed * .08), "diverged at " + fps + " FPS");
        }
    }

    // At 1000 FPS two frames in three are shorter than a substep and run none.
    @Test
    void countsWaitForAFrameThatRunsASubstep() {
        var state = headOnFloor();
        var twin = state.copy();
        var drive = new PotDrive(state);
        for (int frame = 0; frame < 3; frame++) {
            drive.addMouse(10, -5);
            drive.advance(.001, true, 0, NO_SUBSTEP, P, QUIET);
            assertEquals(0, state.mouseU, "a frame shorter than a substep ran one");
        }
        drive.addMouse(10, -5);
        drive.advance(.001, true, 0, s -> FLOOR, P, QUIET);
        HammerPhysics.substep(twin, FLOOR, 40, -20, P);
        assertEquals(twin.mouseU, state.mouseU);
        assertEquals(twin.mouseV, state.mouseV);
        assertEquals(twin.targetV, state.targetV);
    }

    @Test
    void evenAnInactiveFrameShorterThanASubstepDropsPendingCounts() {
        var state = new PotPhysicsState(0, 10, 0, 0);
        var expected = state.copy();
        var drive = new PotDrive(state);
        drive.addMouse(100, 50);
        drive.advance(.25 * STEP_DT, true, 0, NO_SUBSTEP, P, QUIET);
        drive.addMouse(400, -200);
        drive.advance(.25 * STEP_DT, false, 0, NO_SUBSTEP, P, QUIET);
        drive.addMouse(-2, 3);
        drive.advance(.5 * STEP_DT, true, 0, s -> List.of(), P, QUIET);
        HammerPhysics.substep(expected, List.of(), -2, 3, P);
        assertEquals(expected.mouseU, state.mouseU);
        assertEquals(expected.mouseV, state.mouseV);
        assertEquals(expected.targetU, state.targetU);
        assertEquals(expected.targetV, state.targetV);
    }

    @Test
    void wholeTicksProduceTheSameSyncsAtEveryFrameSubdivision() {
        var reference = syncedFrames(STEPS);
        assertEquals(100, reference.size());
        for (int frames : new int[]{1, 2, 3, 4, 6, 8, 12, 32}) {
            var actual = syncedFrames(frames);
            assertEquals(100, actual.size(), frames + " frames per tick");
            assertEquals(reference, actual, frames + " frames per tick");
        }
    }

    private static List<State> syncedFrames(int framesPerTick) {
        var state = new PotPhysicsState(0, 200, 0, 0);
        state.vu = 4;
        var drive = new PotDrive(state);
        var synced = new ArrayList<State>();
        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State pose) {
                synced.add(pose);
            }
        };
        for (int frame = 0; frame < 100 * framesPerTick; frame++) {
            drive.advance(.05 / framesPerTick, true, MAX_SMOOTH_TURN_DEG_PER_SEC, s -> List.of(), P, events);
        }
        return synced;
    }

    @Test
    void aFrameSharesAllPendingCountsEvenlyAcrossBothAxesAndEverySubstep() {
        var s = new PotPhysicsState(0, 10, 0, 0);
        var expected = s.copy();
        var drive = new PotDrive(s);
        drive.addMouse(5, -9);
        drive.advance(.25 * STEP_DT, true, 0, NO_SUBSTEP, P, QUIET);
        drive.addMouse(7, -19);
        int[] steps = {0};
        drive.advance(3.75 * STEP_DT, true, 0, ignored -> List.of(), P, new PotDrive.Events() {
            @Override
            public void onSubstep(PotPhysicsState now, HammerPhysics.Impact hit, int stepOfTick) {
                HammerPhysics.substep(expected, List.of(), 3, -7, P);
                assertEquals(++steps[0], stepOfTick);
                assertEquals(expected.mouseU, now.mouseU);
                assertEquals(expected.mouseV, now.mouseV);
                assertEquals(expected.targetU, now.targetU);
                assertEquals(expected.targetV, now.targetV);
            }
        });
        assertEquals(4, steps[0]);
        drive.advance(STEP_DT, true, 0, ignored -> List.of(), P, QUIET);
        HammerPhysics.substep(expected, List.of(), 0, 0, P);
        assertEquals(expected.mouseU, s.mouseU);
        assertEquals(expected.mouseV, s.mouseV);
    }

    @Test
    void anInactiveDriverMovesNothingButTheClock() {
        var state = headOnFloor();
        var twin = state.copy();
        var drive = new PotDrive(state);
        drive.addMouse(500, 500);
        drive.advance(.05, false, MAX_SMOOTH_TURN_DEG_PER_SEC, s -> FLOOR, P, QUIET);
        for (int i = 0; i < STEPS; i++) {
            HammerPhysics.substep(twin, FLOOR, 0, 0, P);
        }
        assertEquals(0, state.plane.yawDeg());
        assertEquals(twin.targetU, state.targetU);
        assertEquals(twin.v, state.v);
        // The counts were dropped, not kept for when the driver is active again.
        drive.advance(.05, true, 0, s -> FLOOR, P, QUIET);
        assertEquals(0, state.mouseU);
    }

    // A turn takes speed across the new plane away, so a turn made a frame at a time would leave a pot at
    // 30 FPS three percent slower than one at 240 FPS. Made a substep at a time, the frame rate decides only
    // when a substep runs and never what it does.
    @Test
    void aHeldTurnIsTheSameSubstepsAtEveryFrameRate() {
        var fixed = new PotPhysicsState(0, 50, 0, 0);
        fixed.vu = 6;
        for (int i = 0; i < 160; i++) {
            fixed.rotateDegrees(MAX_SMOOTH_TURN_DEG_PER_SEC * STEP_DT);
            HammerPhysics.substep(fixed, List.of(), 0, 0, P);
        }
        assertEquals(60, fixed.plane.yawDeg(), 1e-9);
        assertTrue(fixed.vu < 5.99, "the turn took no speed: " + fixed.vu);
        for (int fps : FRAME_RATES) {
            var state = new PotPhysicsState(0, 50, 0, 0);
            state.vu = 6;
            var drive = new PotDrive(state);
            int[] turns = {0}, steps = {0};
            PotPhysicsState[] after160 = {null};
            var events = new PotDrive.Events() {
                @Override
                public void onTurn(PotPhysicsState turned) {
                    turns[0]++;
                }

                @Override
                public void onSubstep(PotPhysicsState stepped, HammerPhysics.Impact impact, int stepOfTick) {
                    assertEquals(++steps[0], turns[0], fps + " FPS");
                    if (steps[0] == 160) {
                        after160[0] = stepped.copy();
                    }
                }
            };
            for (int f = 0; f < fps / 2; f++) {
                drive.advance(1.0 / fps, true, MAX_SMOOTH_TURN_DEG_PER_SEC, s -> List.of(), P, events);
            }
            // The frames add up to half a second only as closely as their lengths round.
            assertEquals(160, steps[0], fps + " FPS");
            drive.advance(2 * STEP_DT, true, MAX_SMOOTH_TURN_DEG_PER_SEC, s -> List.of(), P, events);
            assertEquals(fixed.plane, after160[0].plane, fps + " FPS");
            assertEquals(fixed.vu, after160[0].vu, fps + " FPS");
            assertEquals(fixed.vv, after160[0].vv, fps + " FPS");
            assertEquals(fixed.x(), after160[0].x(), fps + " FPS");
            assertEquals(fixed.z(), after160[0].z(), fps + " FPS");
            assertEquals(fixed.angle, after160[0].angle, fps + " FPS");
        }
    }

    private static PotDrive approachLedge(float speed) {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1.36, 0);
        s.aim(1.36, 0);
        s.vu = speed;
        s.vv = -1;
        return new PotDrive(s);
    }

    private static final double LEDGE_TOP = SHOULDER - HEAD;
    private static final CollisionWorld LEDGE_AND_WALL = s -> List.of(new Box(.8, 0, 3, LEDGE_TOP, 0, 4, 7),
                                                                      new Box(1.52, LEDGE_TOP, 3, 4, 0, 4, 11));
    private static final PhysicsParams COAST = PhysicsParams.DEFAULT.with("airDrag", 0)
                                                                    .with("swingForce", 0)
                                                                    .with("extendForce", 0);

    private static State coastOneTick(PotDrive drive, CollisionWorld world) {
        return coastOneTick(drive, world, 0);
    }

    private static State coastOneTick(PotDrive drive, CollisionWorld world, double turn) {
        var ticks = new ArrayList<State>();
        drive.advance(.05, true, turn, world, COAST, new PotDrive.Events() {
            @Override
            public void onSyncTick(State synced) {
                ticks.add(synced);
            }
        });
        assertEquals(1, ticks.size());
        return ticks.getFirst();
    }

    @Test
    void theStrikeThresholdChoosesBetweenTheWallAndTheEarlierFloorScrape() {
        for (float speed : new float[]{4, Math.nextDown(4f)}) {
            var drive = approachLedge(speed);
            var tick = coastOneTick(drive, LEDGE_AND_WALL);
            assertEquals(speed, tick.impact());
            assertEquals(speed, tick.scrape());
            if (speed == 4) {
                assertEquals(11, tick.block());
                assertNotNull(tick.strike());
                assertEquals(2,
                             tick.strike()
                                 .step());
                assertEquals(1.52 - HEAD,
                             tick.strike()
                                 .x(),
                             1e-9);
                assertEquals(SHOULDER,
                             tick.strike()
                                 .y(),
                             1e-9);
            } else {
                assertEquals(7, tick.block());
                assertNull(tick.strike());
            }
        }
    }

    @Test
    void onlyStrongerStrikesReplaceThePredictedBlockAcrossFrames() {
        for (float speed : new float[]{4, 5, 6}) {
            var drive = approachLedge(speed);
            drive.state().vv = -5;
            var predicted = new ArrayList<Integer>();
            var synced = new ArrayList<Integer>();
            var events = new PotDrive.Events() {
                @Override
                public void onStrikeCandidate(PotPhysicsState state,
                                              HammerPhysics.Impact impact,
                                              PacketValidation.Strike strike) {
                    predicted.add(impact.strikeBlock());
                    assertEquals(PacketValidation.Strike.at(state, strike.step()), strike);
                }

                @Override
                public void onSyncTick(State state) {
                    synced.add(state.block());
                }
            };
            drive.advance(STEP_DT, true, 0, LEDGE_AND_WALL, COAST, events);
            assertEquals(List.of(7), predicted);
            drive.advance((STEPS - 1) * STEP_DT, true, 0, LEDGE_AND_WALL, COAST, events);
            assertEquals(speed > 5 ? List.of(7, 11) : List.of(7), predicted);
            assertEquals(List.of(predicted.getLast()), synced);
        }
    }

    @Test
    void equallyStrongContactsKeepTheFirstStrikeAndScrapeInATick() {
        var drive = approachLedge(4);
        drive.state().vv = -4;
        var hit = coastOneTick(drive, LEDGE_AND_WALL);
        assertEquals(4, hit.impact());
        assertEquals(7, hit.block());
        assertNotNull(hit.strike());
        assertEquals(1,
                     hit.strike()
                        .step());

        var ledge = List.of(new Box(.8, 0, 1.55, LEDGE_TOP, 0, 4, 7), new Box(1.55, 0, 3, LEDGE_TOP, 0, 4, 11));
        var slide = approachLedge(8);
        var scrape = coastOneTick(slide, s -> ledge);
        assertTrue(slide.state()
                        .headU()
                - HEAD > 1.55);
        assertEquals(8, scrape.scrape());
        assertEquals(7, scrape.block());
        assertNull(scrape.strike());
    }

    @Test
    void resettingMidTickDiscardsAPendingStrikeAndScrape() {
        var drive = approachLedge(5);
        drive.advance(3 * STEP_DT, true, 0, LEDGE_AND_WALL, COAST, QUIET);
        CollisionWorld empty = s -> List.of();
        drive.reset(new State(2, 10, -1, 0, 0, 1, .25f, -.5f, 0, 0), empty);
        assertEquals(.25, drive.state().targetU);
        assertEquals(-.5, drive.state().targetV);
        var tick = coastOneTick(drive, empty);
        assertNull(tick.strike());
        assertEquals(0, tick.impact());
        assertEquals(0, tick.scrape());
        assertEquals(0, tick.block());
    }

    @Test
    void correctionsAndBothKindsOfTurnsRefitTheHeadBeforeShowingThePose() {
        var wall = new Box(1.25, .5, 2, 1.6, 1, 4, 7);
        CollisionWorld world = s -> s.plane.yawDeg() > 0 ? List.of(wall) : List.of();
        var s = new PotPhysicsState(5, 0, 3, 0);
        s.setHeadOffset(1.5, 0);
        s.aim(1.5, 0);
        var snap = new PotDrive(s.copy());
        snap.snapCardinal(1, world);
        var turn = new PotDrive(s.copy());
        turn.advance(STEP_DT, true, MAX_SMOOTH_TURN_DEG_PER_SEC, world, P, QUIET);
        var reset = new PotDrive(s);
        reset.reset(new State(5, 0, 3, 90, 0, 1.5f, 1.5f, 0, 0, 0), world);
        for (var drive : List.of(snap, turn, reset)) {
            var pose = drive.pose();
            assertTrue(pose.yaw() > 0);
            assertTrue(pose.length() * Math.cos(pose.angle()) + HEAD <= wall.left() + 1e-6, pose.toString());
            assertTrue(drive.state()
                            .headRelU()
                    + HEAD <= wall.left() + 1e-6);
        }
    }

    @Test
    void drawingAcrossTheAngleWrapUsesTheShortArcAndInterpolatesTheWholePose() {
        var s = new PotPhysicsState(9, 20, 4, 37);
        s.angle = Math.PI - .01;
        s.length = 1.75;
        s.omega = 8;
        s.extensionSpeed = -2;
        s.vu = 5;
        s.vv = -3;
        s.tilt = .3;
        s.tiltSpeed = -.5;
        s.aim(s.headRelU(), s.headRelV());
        var drive = new PotDrive(s);
        var before = s.copy();
        drive.advance(1.25 * STEP_DT, true, 0, state -> List.of(), COAST, QUIET);
        assertTrue(s.angle < -3);
        var pose = drive.pose();
        assertEquals(.75 * before.x() + .25 * s.x(), pose.x(), 1e-9);
        assertEquals(.75 * before.v + .25 * s.v, pose.y(), 1e-9);
        assertEquals(.75 * before.z() + .25 * s.z(), pose.z(), 1e-9);
        assertEquals(.75 * before.angle + .25 * (s.angle + 2 * Math.PI), pose.angle(), 1e-6);
        assertEquals(.75 * before.length + .25 * s.length, pose.length(), 1e-6);
        assertEquals(.75 * before.tilt + .25 * s.tilt, pose.tilt(), 1e-6);
    }

    @Test
    void thePoseToDrawLiesBetweenTheLastTwoSubsteps() {
        var state = new PotPhysicsState(0, 50, 0, 0);
        var drive = new PotDrive(state);
        drive.advance(1.5 * STEP_DT, true, 0, s -> List.of(), P, QUIET);
        double after = state.v;
        State pose = drive.pose();
        assertEquals((50 + after) / 2, pose.y(), 1e-9);
        assertEquals(0, pose.impact());
        drive.snapCardinal(1, s -> List.of());
        assertEquals(90,
                     drive.pose()
                          .yaw());
        assertEquals(after,
                     drive.pose()
                          .y());
    }

    @Test
    void resetStartsAgainFromTheServersPose() {
        var drive = new PotDrive(headOnFloor());
        drive.addMouse(300, 0);
        drive.advance(.03, true, 0, s -> FLOOR, P, QUIET);
        drive.addMouse(300, 0);
        var held = new State(4, 2, -1, 90, .5f, 5f, 9, 9, 3, 3, 7, 3, 2f);
        State pose = drive.reset(held, s -> List.of());
        var state = drive.state();
        assertEquals(new State(4,
                               2,
                               -1,
                               90,
                               .5f,
                               (float) MAX,
                               (float) state.targetU,
                               (float) state.targetV,
                               0,
                               0,
                               0,
                               0,
                               (float) MAX_TILT),
                     pose);
        assertEquals(pose, drive.pose());
        assertTrue(Math.hypot(state.targetU, state.targetV - CONTROL_CENTER_V) <= CONTROL + 1e-9);
        int[] ticks = {0};
        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State synced) {
                ticks[0]++;
            }
        };
        // The substeps the first tick had gathered, the fraction of one the clock was into and the counts that
        // waited are gone.
        drive.advance(15.5 * STEP_DT, true, 0, s -> List.of(), P, events);
        assertEquals(0, ticks[0]);
        assertEquals(0, state.mouseU);
        drive.advance(.6 * STEP_DT, true, 0, s -> List.of(), P, events);
        assertEquals(1, ticks[0]);
    }

    private static final PhysicsParams FAST = PhysicsParams.DEFAULT.with("airDrag", 0)
                                                                   .with("gravity", 5)
                                                                   .with("bodyMass", 2)
                                                                   .with("hammerBalance", 1)
                                                                   .with("swingSpeed", 3600)
                                                                   .with("extendSpeed", 200);
    private static final PhysicsParams FAST_COAST = FAST.with("swingForce", 0)
                                                        .with("extendForce", 0);

    @Test
    void swingingBackToFullExtensionRespectsTheSpeedLimitOnEverySubstep() {
        for (int side : new int[]{-1, 1}) {
            for (var params : List.of(FAST, FAST_COAST)) {
                var state = new PotPhysicsState(0, 0, 0, 0);
                state.vu = side * HammerPhysics.MAX_POT_SPEED;
                state.angle = Math.toRadians(90 + side * 45);
                state.length = MAX;
                state.omega = -side * 62;
                state.extensionSpeed = -200;
                state.aim(state.headRelU(), state.headRelV());
                var drive = new PotDrive(state);
                var ticks = new ArrayList<State>();
                var events = new PotDrive.Events() {
                    @Override
                    public void onSyncTick(State pose) {
                        ticks.add(pose);
                    }
                };
                for (int i = 0; i < STEPS; i++) {
                    double u = state.u, v = state.v;
                    drive.advance(STEP_DT, true, 0, s -> List.of(), params, events);
                    double distance = Math.hypot(state.u - u, state.v - v);
                    assertTrue(distance <= HammerPhysics.MAX_POT_SPEED * STEP_DT + 1e-12,
                               "step " + i + " moved " + distance);
                    assertTrue(state.length >= MIN && state.length <= MAX);
                }
                assertTrue(side * state.u > 5.7);
                assertEquals(1, ticks.size());
                var pose = ticks.getFirst();
                assertTrue(PacketValidation.valid(pose, true, 0, 0, 0, 0), pose::toString);
            }
        }
    }

    @Test
    void aHeadSlidingUnderAThinLedgeCannotPullThePotPastItsSpeedLimit() {
        for (int side : new int[]{-1, 1}) {
            var state = new PotPhysicsState(0, 0, 0, 0);
            state.vu = side * HammerPhysics.MAX_POT_SPEED;
            state.angle = Math.toRadians(side > 0 ? -15 : 195);
            state.length = MAX;
            state.omega = side * 30;
            state.extensionSpeed = 200;
            state.aim(state.headRelU(), state.headRelV());
            double x = state.headU(), bottom = state.headV() + HEAD + .05;
            var ledge = new Box(x - .5, bottom, x + .5, bottom + 1.0 / 16, 0, 4, 1);
            HammerPhysics.substep(state, List.of(ledge), 0, 0, FAST_COAST);
            assertEquals(bottom, state.headV() + HEAD, 1e-12);
            assertTrue(side * (state.headU() - x) > .3);
            assertTrue(side * state.u > .35);
            assertTrue(Math.hypot(state.u, state.v) <= HammerPhysics.MAX_POT_SPEED * STEP_DT + 1e-12);
            assertEquals(MAX, state.length, 1e-12);
        }
    }

    @Test
    void overlapRecoveryUsesOnlyTheDistanceLeftAfterTheVerticalSweep() {
        for (int side : new int[]{-1, 1}) {
            for (double offset : new double[]{0, 32}) {
                double u = -offset, v = 2 * offset;
                double edge = TORSO_WIDTH / 2 - .018;
                var wall = new Box(u + (side > 0 ? -1 : edge), v + 1.4, u + (side > 0 ? -edge : 1), v + 2, 0, 4, 1);
                var state = new PotPhysicsState(0, v, 0, 0);
                state.u = u;
                state.setHeadOffset(side * 1.5, 0);
                state.aim(side * 1.5, 0);
                state.vv = HammerPhysics.MAX_POT_SPEED;
                HammerPhysics.substep(state, List.of(wall), 0, 0, FAST_COAST);
                double push = side * (state.u - u);
                assertTrue(push > 0 && push < .018, "push " + push);
                assertEquals((HammerPhysics.MAX_POT_SPEED - FAST_COAST.gravity() * STEP_DT) * STEP_DT,
                             state.v - v,
                             1e-12);
                assertEquals(HammerPhysics.MAX_POT_SPEED * STEP_DT, Math.hypot(push, state.v - v), 1e-12);
            }
        }
    }

    @Test
    void turningAwayFromAnOverlappingWallDoesNotOutrunFreeFlight() {
        for (int side : new int[]{-1, 1}) {
            double edge = TORSO_WIDTH / 2 - .018;
            var wall = new Box(side > 0 ? -1 : edge, 1.4, side > 0 ? -edge : 1, 2, 1, 4, 1);
            var free = turningAtFullSpeed(side, s -> List.of());
            var escaping = turningAtFullSpeed(side, s -> List.of(wall));
            assertTrue(PacketValidation.valid(escaping, true, 0, 0, 0, 0), escaping::toString);
            assertEquals(free, escaping);
        }
    }

    private static State turningAtFullSpeed(int side, CollisionWorld world) {
        var state = new PotPhysicsState(0, 0, 0, 0);
        state.setHeadOffset(side * 1.5, 0);
        state.aim(state.headRelU(), 0);
        state.vu = side * HammerPhysics.MAX_POT_SPEED;
        return coastOneTick(new PotDrive(state), world, MAX_SMOOTH_TURN_DEG_PER_SEC);
    }

    @Test
    void theSweepCountsTowardsThePushOutOfAnInitialOverlap() {
        for (double overlap : new double[]{.018, .045}) {
            var wall = new Box(-1, 1.4, -TORSO_WIDTH / 2 + overlap, 2, 1, 4, 1);
            var ledge = new Box(1, .9, 1.5 - HEAD + overlap, 1.2, 1, 4, 2);
            for (double speed : new double[]{0, 1, 20}) {
                var state = new PotPhysicsState(0, 0, 0, 0);
                state.setHeadOffset(1.5, 0);
                state.aim(1.5, 0);
                state.vu = speed;
                HammerPhysics.substep(state, List.of(wall, ledge), 0, 0, COAST);
                double travel = Math.max(speed * STEP_DT, Math.min(.02, overlap));
                assertEquals(travel, state.u, 1e-12);
                assertEquals(1.5 + travel, state.headU(), 1e-12);
                assertEquals(speed, state.vu, 1e-12);
            }
        }
    }

    @Test
    void leavingAnOverlappingFloorOrCeilingCountsBothThePotAndHeadSweeps() {
        for (int side : new int[]{-1, 1}) {
            double overlap = .018;
            double bodyFace = side > 0 ? overlap : TORSO_TOP - overlap;
            double headFace = SHOULDER - side * (HEAD - overlap);
            var body = new Box(-.2, side > 0 ? -1 : bodyFace, .2, side > 0 ? bodyFace : 2, 0, 4, 1);
            var head = new Box(1.3, side > 0 ? 0 : headFace, 1.7, side > 0 ? headFace : 2, 0, 4, 2);
            for (double speed : new double[]{0, 1, 20}) {
                var state = new PotPhysicsState(0, 0, 0, 0);
                state.setHeadOffset(1.5, 0);
                state.aim(1.5, 0);
                state.vv = side * speed + COAST.gravity() * STEP_DT;
                HammerPhysics.substep(state, List.of(body, head), 0, 0, COAST);
                double travel = side * Math.max(speed * STEP_DT, overlap);
                assertEquals(travel, state.v, 1e-12);
                assertEquals(SHOULDER + travel, state.headV(), 1e-12);
                assertEquals(side * speed, state.vv, 1e-12);
            }
        }
    }

    @Test
    void reversingWhileMovingWaitsForTheNextSyncInterval() {
        var state = new PotPhysicsState(0, 80, 0, 0);
        state.vu = 10;
        var drive = new PotDrive(state);
        var syncs = new ArrayList<State>();
        var events = new PotDrive.Events() {
            @Override
            public void onSyncTick(State pose) {
                syncs.add(pose);
            }
        };
        drive.advance(.025, true, MAX_SMOOTH_TURN_DEG_PER_SEC, s -> List.of(), P, events);
        drive.advance(.025, true, -MAX_SMOOTH_TURN_DEG_PER_SEC, s -> List.of(), P, events);
        var first = syncs.getFirst();
        assertTrue(PacketValidation.valid(first, true, 0, 80, 0, 0), first.toString());
        assertEquals(3, first.yaw());
        drive.advance(.05, true, -MAX_SMOOTH_TURN_DEG_PER_SEC, s -> List.of(), P, events);
        assertEquals(-3,
                     syncs.getLast()
                          .yaw());
    }

    @Test
    void aSnapAgainstASmoothTurnWaitsUntilTheNextTick() {
        CollisionWorld empty = s -> List.of();
        for (int sign : new int[]{-1, 1}) {
            var state = new PotPhysicsState(0, 80, 0, 0);
            state.vu = 20;
            var drive = new PotDrive(state);
            drive.advance(.025, true, sign * MAX_SMOOTH_TURN_DEG_PER_SEC, empty, P, QUIET);
            drive.snapCardinal(-sign, NO_SUBSTEP);
            drive.advance(.025, true, 0, empty, P, QUIET);
            assertEquals(3 * sign,
                         drive.pose()
                              .yaw());
            drive.advance(STEP_DT, true, 0, empty, P, QUIET);
            assertEquals(0,
                         drive.pose()
                              .yaw());
        }
    }

    private static PotDrive withQueuedSnap(CollisionWorld world) {
        var drive = new PotDrive(new PotPhysicsState(0, 80, 0, 0));
        drive.snapCardinal(1, world);
        drive.snapCardinal(1, world);
        assertEquals(90,
                     drive.pose()
                          .yaw());
        return drive;
    }

    @Test
    void theLatestExtraSnapTurnsBeforeCuttingTerrainForTheNextTick() {
        CollisionWorld empty = s -> List.of();
        var drive = withQueuedSnap(empty);
        drive.snapCardinal(-1, empty);
        drive.advance(.05, true, 0, empty, P, QUIET);
        assertEquals(90,
                     drive.pose()
                          .yaw());
        var turns = new ArrayList<Double>();
        drive.advance(STEP_DT, true, 0, state -> {
            assertEquals(List.of(0.0), turns);
            return List.of();
        }, P, new PotDrive.Events() {
            @Override
            public void onTurn(PotPhysicsState turned) {
                turns.add(turned.plane.yawDeg());
            }
        });
        assertEquals(0,
                     drive.pose()
                          .yaw());
    }

    @Test
    void resetsAndInactiveFramesCancelQueuedSnaps() {
        CollisionWorld empty = s -> List.of();
        var reset = withQueuedSnap(empty);
        reset.reset(reset.pose(), empty);
        var inactive = withQueuedSnap(empty);
        inactive.advance(0, false, 0, NO_SUBSTEP, P, QUIET);
        var paused = withQueuedSnap(empty);
        paused.clearInput();
        for (var drive : List.of(reset, inactive, paused)) {
            drive.advance(.1, true, 0, empty, P, QUIET);
            assertEquals(90,
                         drive.pose()
                              .yaw());
        }
    }

    @Property(tries = 60)
    void everySyncedTickPassesTheServersChecks(@ForAll long seed) {
        var random = new Random(seed);
        var boxes = new ArrayList<Box>();
        boxes.add(new Box(-50, -1, 50, 0, P.stoneFriction(), P.gripSpeed(), 1));
        for (int i = 0; i < 6; i++) {
            double left = random.nextDouble(-6, 6), bottom = random.nextDouble(0, 4);
            boxes.add(new Box(left,
                              bottom,
                              left + random.nextDouble(.2, 2),
                              bottom + random.nextDouble(.2, 2),
                              random.nextBoolean() ? P.stoneFriction() : .03,
                              P.gripSpeed(),
                              i + 2));
        }
        var state = new PotPhysicsState(random.nextDouble(-9, 9), 0, random.nextDouble(-9, 9), random.nextInt(360));
        state.setHeadOffset(.15, HEAD - SHOULDER);
        state.aim(state.headRelU(), state.headRelV());
        var drive = new PotDrive(state);
        State[] last = {drive.pose()};
        int[] step = {0}, ticks = {0};
        var events = new PotDrive.Events() {
            @Override
            public void onSubstep(PotPhysicsState now, HammerPhysics.Impact impact, int stepOfTick) {
                assertEquals(step[0] % STEPS + 1, stepOfTick);
                step[0]++;
            }

            @Override
            public void onSyncTick(State synced) {
                String at = "seed=" + seed + " tick=" + ticks[0] + " " + last[0] + " -> " + synced;
                assertEquals(0, step[0] % STEPS, at);
                assertTrue(PacketValidation.valid(synced, true, last[0].x(), last[0].y(), last[0].z(), last[0].yaw()),
                           at);
                assertEquals(synced.impact() >= PacketValidation.STRIKE_THRESHOLD, synced.strike() != null, at);
                if (synced.strike() != null) {
                    assertTrue(synced.strike()
                                     .matchesPose(last[0].yaw(), synced),
                               at);
                }
                last[0] = synced;
                ticks[0]++;
            }
        };
        double rateU = 0, rateV = 0;
        int turn = 0;
        double elapsed = 0;
        while (elapsed < 3) {
            double dt = random.nextInt(4) == 0 ? random.nextDouble(.0005, .1)
                    : 1.0 / FRAME_RATES[random.nextInt(FRAME_RATES.length)];
            if (random.nextInt(8) == 0) {
                rateU = random.nextDouble(-6000, 6000);
                rateV = random.nextDouble(-6000, 6000);
            }
            if (random.nextInt(8) == 0) {
                turn = random.nextInt(3) - 1;
            }
            if (random.nextInt(16) == 0) {
                drive.snapCardinal(random.nextBoolean() ? 1 : -1, s -> boxes);
            }
            drive.addMouse(rateU * dt, rateV * dt);
            drive.advance(dt, true, turn * MAX_SMOOTH_TURN_DEG_PER_SEC, s -> boxes, P, events);
            elapsed += dt;
        }
        assertTrue(ticks[0] >= 60, "seed=" + seed);
        assertEquals(step[0] / STEPS, ticks[0]);
        assertEquals(elapsed, step[0] * STEP_DT, STEP_DT);
    }
}
