package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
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
        assertEquals(java.util.List.of(1), resent);
        assertEquals(1, queue.generation());

        // After the single mount-race resend, sustained stale packets must not resend again.
        for (int tick = 0; tick < PotSyncQueue.STALE_RESEND_TICKS + 5; tick++) {
            queue.drainTick(s -> true, resent::add);
            queue.accept(0, new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0), resent::add);
        }
        assertEquals(java.util.List.of(1), resent);
    }

    @Test
    void highRttAfterRejectDoesNotTriggerSecondCorrection() {
        var queue = new PotSyncQueue();
        var corrections = new ArrayList<Integer>();
        for (int i = 0; i < 9; i++) {
            queue.accept(0, new State(i * .1, 0, 0, 0, 0, 1, 0, 0, 0, 0), corrections::add);
        }
        assertEquals(java.util.List.of(1), corrections);
        for (int tick = 0; tick < 30; tick++) {
            queue.drainTick(s -> true, corrections::add);
            queue.accept(0, new State(0, 0, 0, 0, 0, 1, 0, 0, 0, 0), corrections::add);
        }
        assertEquals(java.util.List.of(1), corrections);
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
