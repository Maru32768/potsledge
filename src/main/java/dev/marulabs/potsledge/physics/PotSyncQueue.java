package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.PacketValidation.State;

import java.util.ArrayDeque;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

public final class PotSyncQueue {
    private static final int MAX_BURST = 5;
    private static final int MAX_QUEUE = 8;
    static final int STALE_RESEND_TICKS = 10;

    private final ArrayDeque<State> pending = new ArrayDeque<>();
    private int generation;
    private int budget = MAX_BURST;
    private int ticksSinceCorrection;
    private boolean correctionSent;

    public int generation() {
        return generation;
    }

    int pendingSize() {
        return pending.size();
    }

    public void reset() {
        pending.clear();
        budget = MAX_BURST;
        ticksSinceCorrection = 0;
        correctionSent = false;
        generation++;
    }

    public void accept(int packetGeneration, State state, IntConsumer onReject) {
        if (packetGeneration != generation) {
            // Resend the current generation once after a mount/reset race where no correction was sent.
            if (!correctionSent && ticksSinceCorrection >= STALE_RESEND_TICKS) {
                ticksSinceCorrection = 0;
                correctionSent = true;
                onReject.accept(generation);
            }
            return;
        }
        if (pending.size() >= MAX_QUEUE) {
            reject(onReject);
            return;
        }
        ticksSinceCorrection = 0;
        correctionSent = true;
        pending.addLast(state);
    }

    public void drainTick(Predicate<State> step, IntConsumer onReject) {
        if (ticksSinceCorrection < STALE_RESEND_TICKS) {
            ticksSinceCorrection++;
        }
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
        ticksSinceCorrection = 0;
        correctionSent = true;
        onReject.accept(++generation);
    }
}
