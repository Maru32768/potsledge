package dev.marulabs.potsledge.physics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DismountHoldTrackerTest {
    @Test
    void continuousAndOneShot() {
        var hold = new DismountHoldTracker();
        for (int i = 0; i < 14; i++) {
            assertFalse(hold.update(true));
        }
        assertEquals(14f / 15, hold.progress());
        assertFalse(hold.update(false));
        assertEquals(0, hold.progress());
        for (int i = 0; i < 14; i++) {
            assertFalse(hold.update(true));
        }
        assertTrue(hold.update(true));
        assertEquals(1, hold.progress());
        assertFalse(hold.update(true));
    }
}
