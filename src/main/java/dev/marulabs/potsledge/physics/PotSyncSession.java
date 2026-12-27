package dev.marulabs.potsledge.physics;

public final class PotSyncSession {
    private boolean attached;
    private int entityId;
    private int generation;

    public void attach(int entityId, int initialGeneration) {
        attached = true;
        this.entityId = entityId;
        this.generation = initialGeneration;
    }

    public void detach() {
        attached = false;
        generation = 0;
    }

    public int generation() {
        return generation;
    }

    public boolean isAttached(int entityId) {
        return attached && this.entityId == entityId;
    }

    public boolean acceptCorrection(int entityId, int newGeneration, PacketValidation.State correction) {
        return correction.finite() && acceptCorrection(entityId, newGeneration);
    }

    public boolean acceptCorrection(int entityId, int newGeneration) {
        // Generations wrap. Only advances of less than half the counter range are unambiguous.
        if (!isAttached(entityId) || newGeneration - generation < 0) {
            return false;
        }
        generation = newGeneration;
        return true;
    }
}
