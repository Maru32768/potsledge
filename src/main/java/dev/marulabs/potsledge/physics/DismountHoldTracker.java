package dev.marulabs.potsledge.physics;

public final class DismountHoldTracker {
    public static final int REQUIRED = 15;
    private int ticks;

    public boolean update(boolean held) {
        if (!held) {
            ticks = 0;
        } else if (ticks <= REQUIRED) {
            ticks++;
        }
        return ticks == REQUIRED;
    }

    public float progress() {
        return Math.min(1f, (float) ticks / REQUIRED);
    }
}
