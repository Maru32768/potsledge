package dev.marulabs.potsledge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PotItemTest {
    @Test
    void placementYawMapsAllCardinalsAndNormalizesWestToPositive180() {
        assertEquals(90f, PotItem.placementYaw(0f));
        assertEquals(180f, PotItem.placementYaw(90f));
        assertEquals(0, Float.compare(180f, PotItem.placementYaw(90f)));
        assertEquals(-90f, PotItem.placementYaw(180f));
        assertEquals(0f, PotItem.placementYaw(270f));
        assertEquals(0f, PotItem.placementYaw(-90f));
        assertEquals(90f, PotItem.placementYaw(360f));
        assertEquals(90f, PotItem.placementYaw(-360f));
        assertEquals(90f, PotItem.placementYaw(44f));
        assertEquals(180f, PotItem.placementYaw(45f));
        assertEquals(180f, PotItem.placementYaw(134f));
        assertEquals(-90f, PotItem.placementYaw(135f));
        assertEquals(-90f, PotItem.placementYaw(224f));
        assertEquals(0f, PotItem.placementYaw(225f));
        assertEquals(0f, PotItem.placementYaw(314f));
        assertEquals(90f, PotItem.placementYaw(315f));
    }
}
