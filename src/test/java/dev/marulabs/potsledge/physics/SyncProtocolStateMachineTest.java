package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SyncProtocolStateMachineTest {
    private record Envelope(int entityId, int generation, State state, int deliverTick) {
    }

    private record Correction(int entityId, int generation, int deliverTick) {
    }

    @Test
    void attachmentIsIndependentOfTheEntityId() {
        var client = new PotSyncSession();
        for (int id : new int[]{Integer.MIN_VALUE, -1, 0, Integer.MAX_VALUE}) {
            assertFalse(client.isAttached(id));
            client.attach(id, 7);
            assertTrue(client.acceptCorrection(id, 8));
            assertFalse(client.acceptCorrection(id + 1, 9));
            assertEquals(8, client.generation());
            client.detach();
            assertFalse(client.acceptCorrection(id, 9));
            assertEquals(0, client.generation());
        }
    }

    @Test
    void reorderedCorrectionsFollowTheLatestGenerationAcrossWraparound() {
        var client = new PotSyncSession();
        for (long start : new long[]{Integer.MAX_VALUE, -1, 0, Integer.MIN_VALUE}) {
            client.attach(42, (int) start);
            long latest = start;
            for (int offset : new int[]{1, 0, -1, 1, 5, 3, 4, 5, 2, 6}) {
                long sent = start + offset;
                assertEquals(sent >= latest, client.acceptCorrection(42, (int) sent), "generation " + sent);
                latest = Math.max(latest, sent);
                assertEquals((int) latest, client.generation());
            }
            assertFalse(client.acceptCorrection(42, (int) (latest + (1L << 31))));
            assertEquals((int) latest, client.generation());
        }
    }

    @Test
    void strayStalePacketDuringHealthyPlayDoesNotTriggerCorrection() {
        var queue = new PotSyncQueue();
        var corrections = new ArrayList<Integer>();
        var applied = new ArrayList<Double>();
        queue.reset();
        int gen = queue.generation();

        for (int tick = 0; tick < 20; tick++) {
            queue.accept(gen, new State(tick, 0, 0, 0, 0, 1, 0, 0, 0, 0), corrections::add);
            if (tick == 15) {
                queue.accept(gen - 1, new State(99, 0, 0, 0, 0, 1, 0, 0, 0, 0), corrections::add);
            }
            queue.drainTick(s -> applied.add(s.x()), corrections::add);
        }
        assertTrue(corrections.isEmpty(), "stray stale packet triggered correction: " + corrections);
        assertEquals(20, applied.size());
    }

    @Property(tries = 100)
    void safetyAndLivenessHoldUnderRacesDropsReorderingAndBursts(@ForAll long seed) {
        exerciseNetwork(seed, 14, 45);
        exerciseNetwork(seed, 120, 160);
    }

    private static void exerciseNetwork(long seed, int maxDelay, int recoveryTicks) {
        var random = new Random(seed);
        var server = new PotSyncQueue();
        var client = new PotSyncSession();
        int entityId = 42;
        var c2s = new ArrayList<Envelope>();
        var s2c = new ArrayList<Correction>();
        var seqGen = new HashMap<Integer, Integer>();
        // Keep the model's generations in increasing order while the client's wire counter wraps.
        int offset = random.nextBoolean() ? Integer.MAX_VALUE - random.nextInt(4) : 0;

        // Start with a possible stale-generation mount race.
        server.reset();
        if (random.nextBoolean()) {
            server.reset();
        }
        client.attach(entityId, offset + server.generation() - random.nextInt(2));

        // With a long round trip, a whole burst can still be in transit when regular traffic resumes.
        int nextSeq = 1;
        for (int tick = 0; tick < 40; tick++) {
            int now = tick;
            int bursts = random.nextInt(4) == 0 ? 10 : random.nextInt(0, 3);
            for (int b = 0; b < bursts; b++) {
                if (random.nextInt(10) == 0) {
                    continue;
                }
                boolean invalid = random.nextInt(12) == 0;
                int seq = invalid ? -1 : nextSeq++;
                int delay = random.nextInt(maxDelay + 1);
                int sendGen = client.generation() - offset - (random.nextInt(10) == 0 ? 1 : 0);
                if (seq > 0) {
                    seqGen.put(seq, sendGen);
                }
                c2s.add(new Envelope(entityId, sendGen, new State(seq, 0, 0, 0, 0, 1, 0, 0, 0, 0), tick + delay));
            }
            if (random.nextInt(15) == 0) {
                s2c.add(new Correction(entityId + 1, 999, tick));
            }
            if (random.nextInt(20) == 0) {
                server.reset();
                // Simulate a mount notification arriving before the updated generation metadata.
                client.attach(entityId, offset + server.generation() - 1);
            }

            deliverC2S(tick, c2s, s2c, server, entityId, random, maxDelay);
            server.drainTick(state -> {
                if (state.x() < 0) {
                    return false;
                }
                int id = (int) state.x();
                assertEquals(server.generation(),
                             seqGen.get(id),
                             "seed=" + seed + " applied stale seq=" + id + " during chaotic phase");
                return true;
            }, gen -> s2c.add(new Correction(entityId, gen, now + random.nextInt(maxDelay + 1))));
            deliverS2C(tick, s2c, client, entityId, offset);
            assertTrue(server.pendingSize() <= 8, "seed=" + seed + " queue overflow: " + server.pendingSize());
        }

        // A successful delivery from the burst does not prove that fresh inputs are getting through.
        int firstRecoverySeq = nextSeq;
        boolean[] recoveryApplied = {false};
        for (int tick = 40; tick < 40 + recoveryTicks; tick++) {
            int now = tick;
            int seq = nextSeq++;
            int sendGen = client.generation() - offset;
            seqGen.put(seq, sendGen);
            c2s.add(new Envelope(entityId, sendGen, new State(seq, 0, 0, 0, 0, 1, 0, 0, 0, 0), tick));
            for (Envelope env : new ArrayList<>(c2s)) {
                if (env.deliverTick() <= tick) {
                    c2s.remove(env);
                    server.accept(env.generation(), env.state(), gen -> s2c.add(new Correction(entityId, gen, now)));
                }
            }
            server.drainTick(state -> {
                if (state.x() < 0) {
                    return false;
                }
                int id = (int) state.x();
                assertEquals(server.generation(), seqGen.get(id), "seed=" + seed + " applied stale seq=" + id);
                if (id >= firstRecoverySeq) {
                    recoveryApplied[0] = true;
                }
                return true;
            }, gen -> s2c.add(new Correction(entityId, gen, now)));
            deliverS2C(tick, s2c, client, entityId, offset);
            assertTrue(server.pendingSize() <= 8, "seed=" + seed + " queue overflow: " + server.pendingSize());
        }
        assertTrue(recoveryApplied[0],
                   "seed=" + seed + " client failed to recover within " + recoveryTicks + " ticks (clientGen="
                           + client.generation() + ", serverGen=" + server.generation() + ")");
        assertEquals(server.generation(), client.generation() - offset, "seed=" + seed + " client/server gen diverged");
    }

    private static void deliverC2S(int tick,
                                   List<Envelope> c2s,
                                   List<Correction> s2c,
                                   PotSyncQueue server,
                                   int entityId,
                                   Random random,
                                   int maxDelay) {
        var ready = new ArrayList<Envelope>();
        var iter = c2s.iterator();
        while (iter.hasNext()) {
            var env = iter.next();
            if (env.deliverTick() <= tick) {
                ready.add(env);
                iter.remove();
            }
        }
        Collections.shuffle(ready, random);
        for (var env : ready) {
            server.accept(env.generation(),
                          env.state(),
                          gen -> s2c.add(new Correction(entityId, gen, tick + random.nextInt(maxDelay + 1))));
        }
    }

    private static void deliverS2C(int tick, List<Correction> s2c, PotSyncSession client, int entityId, int offset) {
        var iter = s2c.iterator();
        while (iter.hasNext()) {
            var corr = iter.next();
            if (corr.deliverTick() <= tick) {
                iter.remove();
                int genBefore = client.generation() - offset;
                boolean accepted = client.acceptCorrection(corr.entityId(), corr.generation() + offset);
                boolean shouldAccept = corr.entityId() == entityId && corr.generation() >= genBefore;
                assertEquals(shouldAccept, accepted);
                assertEquals(shouldAccept ? corr.generation() : genBefore, client.generation() - offset);
            }
        }
    }
}
