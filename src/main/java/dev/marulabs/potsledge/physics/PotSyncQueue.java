package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.PacketValidation.State;

import java.util.ArrayDeque;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

public final class PotSyncQueue {
    private static final int MAX_BURST = 5;
    private static final int MAX_QUEUE = 8;

    private final ArrayDeque<State> pending = new ArrayDeque<>();
    private int generation;
    private int budget = MAX_BURST;

    public int generation() {
        return generation;
    }

    public void reset() {
        pending.clear();
        budget = MAX_BURST;
        generation++;
    }

    public void accept(int packetGeneration, State state, IntConsumer onReject) {
        if (packetGeneration != generation) {
            return;
        }
        if (pending.size() >= MAX_QUEUE) {
            reject(onReject);
            return;
        }
        pending.addLast(state);
    }

    public void drainTick(Predicate<State> step, IntConsumer onReject) {
        budget = Math.min(MAX_BURST, budget + 1);
        while (budget > 0 && !pending.isEmpty()) {
            budget--;
            if (!step.test(pending.removeFirst())) {
                reject(onReject);
                return;
            }
        }
    }

    private void reject(IntConsumer onReject) {
        pending.clear();
        budget = MAX_BURST;
        onReject.accept(++generation);
    }
}
