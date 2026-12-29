package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PacketValidationTest {
    private boolean valid(State s) {
        return PacketValidation.valid(s, true, 0, 0, 0, 0);
    }

    @Test
    void acceptsBoundariesOnlyForDriver() {
        State s = new State(0,
                            0,
                            PacketValidation.MAX_STEP_DIST,
                            90,
                            0,
                            (float) PotPhysicsState.MAX,
                            0,
                            (float) (PotPhysicsState.CONTROL_CENTER_V + PotPhysicsState.CONTROL),
                            1,
                            2);
        assertTrue(valid(s));
        assertFalse(PacketValidation.valid(s, false, 0, 0, 0, 0));
        assertTrue(valid(new State(0, 0, 0, 0, 0, (float) PotPhysicsState.MIN, 0, 0, 0, 0)));
    }

    @Test
    void aNearbyMovingPartCanOnlyExtendTheDistanceBudgetByItsOwnTravel() {
        double x = PacketValidation.MAX_STEP_DIST + .19;
        var state = new State(x, 0, 0, 0, 0, 1, 0, 0, 0, 0);
        assertFalse(valid(state));
        assertTrue(PacketValidation.valid(state, true, 0, 0, 0, 0, () -> .2));
        assertFalse(PacketValidation.valid(state, true, 0, 0, 0, 0, () -> .18));
        assertFalse(PacketValidation.valid(state, false, 0, 0, 0, 0, () -> .2));
        assertFalse(PacketValidation.valid(state, true, 0, 0, .1, 0, () -> .2));
        assertFalse(PacketValidation.valid(state, true, 0, 0, 0, 150, () -> .2));
        var invalid = new State(x, 0, 0, 0, 0, 3, 0, 0, 0, 0);
        assertFalse(PacketValidation.valid(invalid, true, 0, 0, 0, 0, () -> .2));
        var n = new AtomicInteger();
        for (double distance : new double[]{0, PacketValidation.MAX_STEP_DIST
                + 1.27, Double.NaN, Double.POSITIVE_INFINITY}) {
            var far = new State(distance, 0, 0, 0, 0, 1, 0, 0, 0, 0);
            assertEquals(distance == 0, PacketValidation.valid(far, true, 0, 0, 0, 0, n::incrementAndGet));
        }
        assertEquals(0, n.get());
    }

    @Test
    void rejectsInvalidMotionAndEffects() {
        assertFalse(valid(new State(Double.NaN, 0, 0, 0, 0, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, Float.NaN, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, Float.POSITIVE_INFINITY, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, Math.nextUp((float) PotPhysicsState.MAX), 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, Math.nextDown((float) PotPhysicsState.MIN), 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, (float) PotPhysicsState.CONTROL, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 3.5f, 3.5f, 0, 0)));
        assertFalse(valid(new State(PacketValidation.MAX_STEP_DIST + .01, 0, 0, 0, 0, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, .1, 0, 0, 1, 0, 0, 0, 0)));
        assertTrue(valid(new State(0, 0, 0, 45, 0, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 120, 0, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 185, 0, 1, 0, 0, 0, 0)));
        assertTrue(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 123, 160)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, -1, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, Math.nextUp(160f))));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, Float.NaN)));
    }

    @Test
    void acceptsALeanOnlyAsFarAsThePotCanLean() {
        float limit = (float) PotPhysicsState.MAX_TILT;
        for (float tilt : new float[]{limit, -limit, 0}) {
            assertTrue(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, tilt)));
        }
        for (float tilt : new float[]{Math.nextUp(limit), -Math.nextUp(limit), Float.NaN, Float.NEGATIVE_INFINITY}) {
            assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, tilt)));
        }
    }

    // What vanilla does to a pitch on its way to another client: 256ths of a turn, rounded down.
    private static float sent(float pitch) {
        return (byte) Math.floor(pitch * 256f / 360f) * 360 / 256f;
    }

    @Test
    void theLeanSurvivesThePitchItTravelsIn() {
        float limit = (float) PotPhysicsState.MAX_TILT, step = (float) Math.toRadians(360.0 / 256);
        for (float tilt = -limit; tilt <= limit; tilt += .001f) {
            float pitch = PacketValidation.pitchOf(tilt), seen = PacketValidation.tiltOf(sent(pitch));
            assertEquals(pitch, sent(pitch), "pitch for " + tilt);
            assertTrue(Math.abs(seen) <= limit, "seen " + seen);
            assertEquals(tilt, seen, step / 2 + 1e-6);
        }
        for (float upright : new float[]{-.012f, -1e-6f, 0, .012f}) {
            assertEquals(0, PacketValidation.tiltOf(sent(PacketValidation.pitchOf(upright))));
        }
        assertEquals(-limit, PacketValidation.tiltOf(sent(PacketValidation.pitchOf(-limit))));
        assertEquals(limit, PacketValidation.tiltOf(sent(PacketValidation.pitchOf(limit))));
    }

    @Test
    void syncQueueDrainsJitterBurstAndDropsStaleGenerations() {
        var queue = new PotSyncQueue();
        var applied = new ArrayList<Double>();
        var corrections = new AtomicInteger();
        for (int i = 1; i <= 4; i++) {
            queue.accept(0, new State(i, 0, 0, 0, 0, 1, 0, 0, 0, 0), g -> corrections.incrementAndGet());
        }
        queue.drainTick(s -> applied.add(s.x()), g -> corrections.incrementAndGet());
        assertEquals(4, applied.size());
        assertEquals(0, corrections.get());

        queue.accept(0, new State(99, 0, 0, 0, 0, 1, 0, 0, 0, 0), g -> corrections.incrementAndGet());
        queue.accept(0, new State(5, 0, 0, 0, 0, 1, 0, 0, 0, 0), g -> corrections.incrementAndGet());
        queue.drainTick(s -> s.x() < 10 && applied.add(s.x()), g -> corrections.incrementAndGet());
        assertEquals(1, corrections.get());
        assertEquals(1, queue.generation());

        queue.accept(0, new State(6, 0, 0, 0, 0, 1, 0, 0, 0, 0), g -> corrections.incrementAndGet());
        queue.drainTick(s -> applied.add(s.x()), g -> corrections.incrementAndGet());
        assertEquals(4, applied.size());
        assertEquals(1, corrections.get());

        queue.accept(1, new State(6, 0, 0, 0, 0, 1, 0, 0, 0, 0), g -> corrections.incrementAndGet());
        queue.drainTick(s -> applied.add(s.x()), g -> corrections.incrementAndGet());
        assertEquals(5, applied.size());
    }

    @Test
    void correctionsDoNotRefillTheBurstBudget() {
        var queue = new PotSyncQueue();
        var applied = new ArrayList<Double>();
        var corrections = new AtomicInteger();
        for (int tick = 0; tick < 11; tick++) {
            if (applied.size() == corrections.get() * 4) {
                for (int i = 0; i < 5; i++) {
                    queue.accept(queue.generation(), new State(i, 0, 0, 0, 0, 1, 0, 0, 0, 0), g -> fail());
                }
            }
            queue.drainTick(s -> s.x() < 4 && applied.add(s.x()), g -> corrections.incrementAndGet());
            assertTrue(applied.size() <= 5 + tick);
        }
        assertEquals(3, corrections.get());
        assertEquals(12, applied.size());
    }

    @Test
    void syncQueueRejectsOverflowInsteadOfDroppingMidStreamPacket() {
        var queue = new PotSyncQueue();
        var corrections = new AtomicInteger();
        for (int i = 0; i < 9; i++) {
            queue.accept(0, new State(i * .1, 0, 0, 0, 0, 1, 0, 0, 0, 0), g -> corrections.incrementAndGet());
        }
        assertEquals(1, corrections.get());
        assertEquals(1, queue.generation());
    }

    @Test
    void sustainedStaleGenerationResendsCurrentGenerationWithoutBumping() {
        var queue = new PotSyncQueue();
        var resent = new ArrayList<Integer>();
        queue.reset();
        assertEquals(1, queue.generation());

        for (int tick = 0; tick < PotSyncQueue.STALE_RESEND_TICKS - 1; tick++) {
            queue.drainTick(s -> true, resent::add);
            queue.accept(0, new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0), resent::add);
        }
        assertTrue(resent.isEmpty(), "in-flight stale packets should be ignored initially");

        queue.drainTick(s -> true, resent::add);
        queue.accept(0, new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0), resent::add);
        assertEquals(List.of(1), resent);
        assertEquals(1, queue.generation());

        // After the single mount-race resend, sustained stale packets must not resend again.
        for (int tick = 0; tick < PotSyncQueue.STALE_RESEND_TICKS + 5; tick++) {
            queue.drainTick(s -> true, resent::add);
            queue.accept(0, new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0), resent::add);
        }
        assertEquals(List.of(1), resent);
    }

    @Test
    void highRttAfterRejectDoesNotTriggerSecondCorrection() {
        var queue = new PotSyncQueue();
        var corrections = new ArrayList<Integer>();
        for (int i = 0; i < 9; i++) {
            queue.accept(0, new State(i * .1, 0, 0, 0, 0, 1, 0, 0, 0, 0), corrections::add);
        }
        assertEquals(List.of(1), corrections);
        for (int tick = 0; tick < 30; tick++) {
            queue.drainTick(s -> true, corrections::add);
            queue.accept(0, new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0), corrections::add);
        }
        assertEquals(List.of(1), corrections);
        assertEquals(1, queue.generation());
    }

    @Test
    void syncSessionAcceptsEqualOrNewerCorrectionAndRejectsOlderGeneration() {
        var session = new PotSyncSession();
        session.attach(7, 5);
        assertFalse(session.acceptCorrection(7, 4));
        assertEquals(5, session.generation());
        assertTrue(session.acceptCorrection(7, 5));
        assertEquals(5, session.generation());
        assertTrue(session.acceptCorrection(7, 6));
        assertEquals(6, session.generation());
        assertFalse(session.acceptCorrection(8, 10));
        assertEquals(6, session.generation());
    }

    @Test
    void aNonfiniteCorrectionCannotAdvanceTheSessionPastAValidOne() {
        var session = new PotSyncSession();
        session.attach(7, Integer.MAX_VALUE);
        for (float n : new float[]{Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            for (var invalid : List.of(new State(n, 0, 0, 0, 0, 1, 0, 0, 0, 0),
                                       new State(0, n, 0, 0, 0, 1, 0, 0, 0, 0),
                                       new State(0, 0, n, 0, 0, 1, 0, 0, 0, 0),
                                       new State(0, 0, 0, n, 0, 1, 0, 0, 0, 0),
                                       new State(0, 0, 0, 0, n, 1, 0, 0, 0, 0),
                                       new State(0, 0, 0, 0, 0, n, 0, 0, 0, 0),
                                       new State(0, 0, 0, 0, 0, 1, n, 0, 0, 0),
                                       new State(0, 0, 0, 0, 0, 1, 0, n, 0, 0),
                                       new State(0, 0, 0, 0, 0, 1, 0, 0, n, 0),
                                       new State(0, 0, 0, 0, 0, 1, 0, 0, 0, n),
                                       new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, n),
                                       new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, n))) {
                assertFalse(session.acceptCorrection(7, Integer.MIN_VALUE + 1, invalid), invalid::toString);
                assertEquals(Integer.MAX_VALUE, session.generation());
                assertFalse(valid(invalid));
            }
        }
        var correction = new State(80, -70, 15, 0, 0, 1, 0, 0, 0, 0);
        assertFalse(session.acceptCorrection(8, Integer.MIN_VALUE, correction));
        assertTrue(session.acceptCorrection(7, Integer.MIN_VALUE, correction));
        assertFalse(session.acceptCorrection(7, Integer.MAX_VALUE, correction));
        assertEquals(Integer.MIN_VALUE, session.generation());
    }

    @Test
    void resetClearsPendingPacketsAndReportsPendingSize() {
        var queue = new PotSyncQueue();
        var state = new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0);
        queue.accept(0, state, g -> fail("unexpected rejection"));
        queue.accept(0, state, g -> fail("unexpected rejection"));
        assertEquals(2, queue.pendingSize());

        queue.reset();
        assertEquals(0, queue.pendingSize());
        assertEquals(1, queue.generation());
        var applied = new AtomicInteger();
        queue.drainTick(s -> {
            applied.incrementAndGet();
            return true;
        }, g -> fail("unexpected rejection"));
        assertEquals(0, applied.get());
    }

    @Test
    void aTurnAllowsLateralMotionButStillChargesAllThreeAxesToTheSameDistanceLimit() {
        assertFalse(valid(new State(0, 0, .01, 0, 0, 1, 0, 0, 0, 0)));
        assertTrue(valid(new State(0, 0, Math.nextDown(.01), 0, 0, 1, 0, 0, 0, 0)));
        assertTrue(valid(new State(1, 1, 6, 90, 0, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(2, 0, 6, 90, 0, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(2, -6, 0, 90, 0, 1, 0, 0, 0, 0)));
    }

    @Test
    void aDiagonalStepUsesThePreviousPositionAndOnlyTheNormalDrift() {
        for (double offset : new double[]{0, 29_999_900, -29_999_900}) {
            double x = offset, y = 80, z = -offset;
            for (int side : new int[]{-1, 1}) {
                float yaw = side * 45;
                for (double drift : new double[]{-.011, -.009, 0, .009, .011}) {
                    double dx = (3 - side * drift) / Math.sqrt(2);
                    double dz = (side * 3 + drift) / Math.sqrt(2);
                    var step = new State(x + dx, y + 5, z + dz, yaw, 0, 1, 0, 0, 0, 0);
                    assertEquals(Math.abs(drift) < .01,
                                 PacketValidation.valid(step, true, x, y, z, yaw),
                                 step::toString);
                    assertTrue(PacketValidation.valid(step, true, x, y, z, yaw - 6), step::toString);
                }
            }
        }
    }

    @Test
    void impactAndScrapeIncludeTheSpeedCapAndRejectTheNextFloat() {
        assertTrue(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 160, 160)));
        for (float outside : new float[]{Math.nextDown(0f), Math.nextUp(160f)}) {
            assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, outside, 0)));
            assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, 0, 0, outside)));
        }
    }

    @Test
    void anEarlyStrikeMustMatchThePlaneBeforeOrAfterASnapAcrossTheYawWrap() {
        var end = new State(0, 0, 0, -95, 0, 1, 0, 0, 0, 0);
        for (int step : new int[]{1, HammerPhysics.STEPS - 1}) {
            for (float yaw : new float[]{179, 180, -180, -175, -101, -95, -89}) {
                assertTrue(new Strike(0, 1, 0, yaw, step).matchesPose(179, end), "yaw=" + yaw);
            }
            for (float yaw : new float[]{181, -181, -174.98f, -135, -101.02f, -88.98f, Float.NaN}) {
                assertFalse(new Strike(0, 1, 0, yaw, step).matchesPose(179, end), "yaw=" + yaw);
            }
        }
        for (int step : new int[]{-1, 0, HammerPhysics.STEPS + 1}) {
            assertFalse(new Strike(0, 1, 0, 179, step).matchesPose(179, end));
        }
    }

    @Test
    void aFinalStrikeMustFollowTheTiltedShoulderAndTheEndOfTheShaft() {
        var s = new PotPhysicsState(3, 4, -5, 37);
        s.tilt = .35;
        s.angle = -.54;
        s.length = 1.8;
        s.u = 2.5;
        double reach = s.u + PotPhysicsState.SHOULDER * Math.sin(s.tilt) + s.length * Math.cos(s.angle);
        double x = 3 + reach * Math.cos(Math.toRadians(37));
        double y = 4 + PotPhysicsState.SHOULDER + s.length * Math.sin(s.angle);
        double z = -5 + reach * Math.sin(Math.toRadians(37));
        int last = HammerPhysics.STEPS;
        var strike = Strike.at(s, last);
        assertEquals(x, strike.x(), 1e-12);
        assertEquals(y, strike.y(), 1e-12);
        assertEquals(z, strike.z(), 1e-12);
        var end = new PotDrive(s).pose();
        assertTrue(strike.matchesPose(34, end));
        assertTrue(new Strike(x + .024, y - .024, z + .024, 37, last).matchesPose(34, end));
        assertFalse(new Strike(x, y, z, 34, last).matchesPose(34, end));
        assertFalse(new Strike(x - .026, y, z, 37, last).matchesPose(34, end));
        assertFalse(new Strike(x, y + .026, z, 37, last).matchesPose(34, end));
        assertFalse(new Strike(x, y, z - .026, 37, last).matchesPose(34, end));
    }

    @Test
    void finalStrikeToleranceIsExclusiveAlongAllThreeAxes() {
        // Directly below the shoulder, all three offsets stay small enough to distinguish adjacent doubles.
        var state = new PotPhysicsState(0, 0, 0, 0);
        state.angle = (float) (-Math.PI / 2);
        state.length = (float) PotPhysicsState.SHOULDER;
        int last = HammerPhysics.STEPS;
        var head = Strike.at(state, last);
        var end = new PotDrive(state).pose();
        for (double delta : new double[]{Math.nextDown(.025), .025}) {
            boolean inside = delta < .025;
            assertEquals(inside, new Strike(head.x() + delta, head.y(), head.z(), 0, last).matchesPose(0, end));
            assertEquals(inside, new Strike(head.x(), head.y() + delta, head.z(), 0, last).matchesPose(0, end));
            assertEquals(inside, new Strike(head.x(), head.y(), head.z() + delta, 0, last).matchesPose(0, end));
        }
    }

    @Test
    void checksExactPlaneYawAngleControlAndEffectBoundaries() {
        float pi = (float) Math.PI;
        assertTrue(valid(new State(0, 0, 0.009, 0, 0, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0.011, 0, 0, 1, 0, 0, 0, 0)));
        assertTrue(PacketValidation.valid(new State(0, 0, 0, 180, 0, 1, 0, 0, 0, 0), true, 0, 0, 0, 90));
        assertTrue(PacketValidation.valid(new State(0, 0, 0, 105, 0, 1, 0, 0, 0, 0), true, 0, 0, 0, 0));
        assertFalse(PacketValidation.valid(new State(0, 0, 0, 105.01f, 0, 1, 0, 0, 0, 0), true, 0, 0, 0, 0));
        assertTrue(valid(new State(0, 0, 0, 0, pi, 1, 0, 0, 0, 0)));
        assertTrue(valid(new State(0, 0, 0, 0, -pi, 1, 0, 0, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, Math.nextUp(pi), 1, 0, 0, 0, 0)));
        float cv = (float) PotPhysicsState.CONTROL_CENTER_V;
        float cr = (float) PotPhysicsState.CONTROL;
        assertTrue(valid(new State(0, 0, 0, 0, 0, 1, cr, cv, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, cr + 0.01f, cv, 0, 0)));
        assertTrue(valid(new State(0, 0, 0, 0, 0, 1, 0, cv - cr, 0, 0)));
        assertFalse(valid(new State(0, 0, 0, 0, 0, 1, 0, cv - cr - 0.01f, 0, 0)));
    }
}
