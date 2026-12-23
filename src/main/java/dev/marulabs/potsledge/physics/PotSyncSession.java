package dev.marulabs.potsledge.physics;

public final class PotSyncSession {
    private static final int DETACHED = Integer.MIN_VALUE;

    private int entityId = DETACHED;
    private int generation;

    public void attach(int entityId, int initialGeneration) {
        this.entityId = entityId;
        this.generation = initialGeneration;
    }

    public void detach() {
        entityId = DETACHED;
        generation = 0;
    }

    public int generation() {
        return generation;
    }

    public boolean isAttached(int entityId) {
        return this.entityId != DETACHED && this.entityId == entityId;
    }

    public boolean acceptCorrection(int entityId, int newGeneration) {
        if (!isAttached(entityId) || newGeneration < generation) {
            return false;
        }
        generation = newGeneration;
        return true;
    }
}
