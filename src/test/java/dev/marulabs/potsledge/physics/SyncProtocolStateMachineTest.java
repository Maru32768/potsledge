package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.PacketValidation.State;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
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
        var applied = new ArrayList<Integer>();
        var staleSeqs = new java.util.HashSet<Integer>();

        // Start with a possible stale-generation mount race.
        server.reset();
        if (random.nextBoolean()) {
            server.reset();
        }
        client.attach(entityId, random.nextBoolean() ? server.generation() : Math.max(0, server.generation() - 1));

        // Phase 1: chaotic network for 40 ticks (drops, reordering, bursts, invalid moves, wrong entity corrections).
        int nextSeq = 1;
        for (int tick = 0; tick < 40; tick++) {
            int now = tick;
            int bursts = random.nextInt(4) == 0 ? 10 : random.nextInt(0, 3);
            for (int b = 0; b < bursts; b++) {
                boolean invalid = random.nextInt(12) == 0;
                double x = invalid ? -1 : nextSeq++;
                int delay = random.nextInt(0, 4);
                int sendGen = random.nextInt(10) == 0 ? Math.max(0, client.generation() - 1) : client.generation();
                c2s.add(new Envelope(entityId, sendGen, new State(x, 0, 0, 0, 0, 1, 0, 0, 0, 0), tick + delay));
            }
            if (random.nextInt(15) == 0) {
                s2c.add(new Correction(entityId + 1, 999, tick));
            }
            if (random.nextInt(20) == 0) {
                server.reset();
                // Simulate a mount notification arriving before the updated generation metadata.
                client.attach(entityId, Math.max(0, server.generation() - 1));
            }

            deliverC2S(tick, c2s, s2c, server, entityId, random);
            server.drainTick(state -> {
                if (state.x() < 0) {
                    return false;
                }
                applied.add((int) state.x());
                return true;
            }, gen -> {
                if (random.nextInt(5) != 0) {
                    s2c.add(new Correction(entityId, gen, now + random.nextInt(0, 3)));
                }
            });
            deliverS2C(tick, s2c, client, entityId);
            assertTrue(server.pendingSize() <= 8, "seed=" + seed + " queue overflow: " + server.pendingSize());
        }

        // Phase 2: clean steady network; client must recover and make progress within 25 ticks.
        int appliedAtRecoveryStart = applied.size();
        for (int tick = 40; tick < 65; tick++) {
            int now = tick;
            int seq = nextSeq++;
            int expectedGen = server.generation();
            c2s.add(new Envelope(entityId, client.generation(), new State(seq, 0, 0, 0, 0, 1, 0, 0, 0, 0), tick));
            for (Envelope env : new ArrayList<>(c2s)) {
                if (env.deliverTick() <= tick) {
                    c2s.remove(env);
                    if (env.generation() != expectedGen) {
                        staleSeqs.add((int) env.state()
                                               .x());
                    }
                    server.accept(env.generation(), env.state(), gen -> s2c.add(new Correction(entityId, gen, now)));
                }
            }
            server.drainTick(state -> {
                if (state.x() < 0) {
                    return false;
                }
                int id = (int) state.x();
                assertFalse(staleSeqs.contains(id), "seed=" + seed + " applied stale seq=" + id);
                applied.add(id);
                return true;
            }, gen -> s2c.add(new Correction(entityId, gen, now)));
            deliverS2C(tick, s2c, client, entityId);
            assertTrue(server.pendingSize() <= 8, "seed=" + seed + " queue overflow: " + server.pendingSize());
        }
        assertTrue(applied.size() > appliedAtRecoveryStart,
                   "seed=" + seed + " client failed to recover within 25 ticks (clientGen=" + client.generation()
                           + ", serverGen=" + server.generation() + ")");
        assertEquals(server.generation(), client.generation(), "seed=" + seed + " client/server gen diverged");
    }

    private static void deliverC2S(int tick,
                                   List<Envelope> c2s,
                                   List<Correction> s2c,
                                   PotSyncQueue server,
                                   int entityId,
                                   Random random) {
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
                if (random.nextInt(5) != 0) {
                    s2c.add(new Correction(entityId, gen, tick + random.nextInt(0, 3)));
                }
            });
        }
    }

    private static void deliverS2C(int tick, List<Correction> s2c, PotSyncSession client, int entityId) {
        var iter = s2c.iterator();
        while (iter.hasNext()) {
            var corr = iter.next();
            if (corr.deliverTick() <= tick) {
                iter.remove();
                boolean accepted = client.acceptCorrection(corr.entityId(), corr.generation());
                assertEquals(corr.entityId() == entityId, accepted);
            }
        }
    }
}
