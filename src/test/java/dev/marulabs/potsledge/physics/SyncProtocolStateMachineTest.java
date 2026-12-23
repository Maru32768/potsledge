package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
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
        var random = new Random(seed);
        var server = new PotSyncQueue();
        var client = new PotSyncSession();
        int entityId = 42;
        var c2s = new ArrayList<Envelope>();
        var s2c = new ArrayList<Correction>();
        var seqGen = new HashMap<Integer, Integer>();
        int[] lastS2cTick = {0};

        // Start with a possible stale-generation mount race.
        server.reset();
        if (random.nextBoolean()) {
            server.reset();
        }
        client.attach(entityId, random.nextBoolean() ? server.generation() : Math.max(0, server.generation() - 1));

        // Phase 1: chaotic network for 40 ticks (drops, reordering, bursts, high RTT up to 14 ticks).
        int nextSeq = 1;
        for (int tick = 0; tick < 40; tick++) {
            int now = tick;
            int bursts = random.nextInt(4) == 0 ? 10 : random.nextInt(0, 3);
            for (int b = 0; b < bursts; b++) {
                boolean invalid = random.nextInt(12) == 0;
                int seq = invalid ? -1 : nextSeq++;
                int delay = random.nextInt(0, 15);
                int sendGen = random.nextInt(10) == 0 ? Math.max(0, client.generation() - 1) : client.generation();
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
                client.attach(entityId, Math.max(0, server.generation() - 1));
            }

            deliverC2S(tick, c2s, s2c, server, entityId, random, lastS2cTick);
            server.drainTick(state -> {
                if (state.x() < 0) {
                    return false;
                }
                int id = (int) state.x();
                assertEquals(server.generation(),
                             seqGen.get(id),
                             "seed=" + seed + " applied stale seq=" + id + " during chaotic phase");
                return true;
            }, gen -> {
                int deliverTick = Math.max(lastS2cTick[0], now + random.nextInt(0, 15));
                lastS2cTick[0] = deliverTick;
                s2c.add(new Correction(entityId, gen, deliverTick));
            });
            deliverS2C(tick, s2c, client, entityId);
            assertTrue(server.pendingSize() <= 8, "seed=" + seed + " queue overflow: " + server.pendingSize());
        }

        // Phase 2: clean steady network; client must recover and apply a newly issued recovery sequence.
        int firstRecoverySeq = nextSeq;
        boolean[] recoveryApplied = {false};
        for (int tick = 40; tick < 85; tick++) {
            int now = tick;
            int seq = nextSeq++;
            int sendGen = client.generation();
            seqGen.put(seq, sendGen);
            c2s.add(new Envelope(entityId, sendGen, new State(seq, 0, 0, 0, 0, 1, 0, 0, 0, 0), tick));
            for (Envelope env : new ArrayList<>(c2s)) {
                if (env.deliverTick() <= tick) {
                    c2s.remove(env);
                    server.accept(env.generation(), env.state(), gen -> {
                        int deliverTick = Math.max(lastS2cTick[0], now);
                        lastS2cTick[0] = deliverTick;
                        s2c.add(new Correction(entityId, gen, deliverTick));
                    });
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
            }, gen -> {
                int deliverTick = Math.max(lastS2cTick[0], now);
                lastS2cTick[0] = deliverTick;
                s2c.add(new Correction(entityId, gen, deliverTick));
            });
            deliverS2C(tick, s2c, client, entityId);
            assertTrue(server.pendingSize() <= 8, "seed=" + seed + " queue overflow: " + server.pendingSize());
        }
        assertTrue(recoveryApplied[0],
                   "seed=" + seed + " client failed to recover within 45 ticks (clientGen=" + client.generation()
                           + ", serverGen=" + server.generation() + ")");
        assertEquals(server.generation(), client.generation(), "seed=" + seed + " client/server gen diverged");
    }

    private static void deliverC2S(int tick,
                                   List<Envelope> c2s,
                                   List<Correction> s2c,
                                   PotSyncQueue server,
                                   int entityId,
                                   Random random,
                                   int[] lastS2cTick) {
        var ready = new ArrayList<Envelope>();
        var iter = c2s.iterator();
        while (iter.hasNext()) {
            var env = iter.next();
            if (env.deliverTick() <= tick) {
                ready.add(env);
                iter.remove();
            }
        }
        for (var env : ready) {
            server.accept(env.generation(), env.state(), gen -> {
                int deliverTick = Math.max(lastS2cTick[0], tick + random.nextInt(0, 15));
                lastS2cTick[0] = deliverTick;
                s2c.add(new Correction(entityId, gen, deliverTick));
            });
        }
    }

    private static void deliverS2C(int tick, List<Correction> s2c, PotSyncSession client, int entityId) {
        var iter = s2c.iterator();
        while (iter.hasNext()) {
            var corr = iter.next();
            if (corr.deliverTick() <= tick) {
                iter.remove();
                int genBefore = client.generation();
                boolean accepted = client.acceptCorrection(corr.entityId(), corr.generation());
                boolean shouldAccept = corr.entityId() == entityId && corr.generation() >= genBefore;
                assertEquals(shouldAccept, accepted);
            }
        }
    }
}
