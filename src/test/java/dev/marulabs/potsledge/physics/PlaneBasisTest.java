package dev.marulabs.potsledge.physics;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.DoubleRange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlaneBasisTest {
    @Property(tries = 100, seed = "473")
    void rightHandedAndEnergyBounded(@ForAll @DoubleRange(min = -360, max = 360) double yaw,
                                     @ForAll @DoubleRange(min = -28, max = 28) double speed,
                                     @ForAll @DoubleRange(min = -180, max = 180) double delta) {
        var s = new PotPhysicsState(4, 0, -2, yaw);
        var b = s.plane;
        assertEquals(1, Math.hypot(b.ux(), b.uz()), 1e-12);
        assertEquals(1, Math.hypot(b.nx(), b.nz()), 1e-12);
        assertEquals(0, b.project(b.nx(), b.nz()), 1e-12);
        assertEquals(-b.uz(), b.nx());
        assertEquals(b.ux(), b.nz());
        assertEquals(-b.nx(), -Math.sin(Math.toRadians(b.cameraYaw())), 1e-12);
        assertEquals(-b.nz(), Math.cos(Math.toRadians(b.cameraYaw())), 1e-12);
        s.vu = speed;
        s.u = 7;
        double x = s.x(), z = s.z();
        s.rotateDegrees(delta);
        assertEquals(x, s.x(), 1e-12);
        assertEquals(z, s.z(), 1e-12);
        assertTrue(s.vu * s.vu <= speed * speed + 1e-9);
    }

    @Test
    void obliqueSlicingExcludesOffPlaneBlocksAndKeepsDiagonalSolids() {
        for (double yaw : new double[]{0, 37, 45, 90, 135, 180, -45, -135}) {
            var b = new PlaneBasis(yaw);
            assertNotNull(b.sliceAabb(-0.5, 0.5, -0.5, 0.5, 0, 1, .375, 3, 4, 0));
            double offX = b.nx() * 2.5, offZ = b.nz() * 2.5;
            assertNull(b.sliceAabb(offX - .5, offX + .5, offZ - .5, offZ + .5, 0, 1, .375, 3, 4, 0));
        }
    }

    @Test
    void cardinalSnapAlignsObliqueAnglesTo0_90_180_270() {
        var s = new PotPhysicsState(0, 0, 0, 37);
        s.snapCardinal(1);
        assertEquals(90, s.plane.yawDeg(), 1e-9);
        s.snapCardinal(1);
        assertEquals(180, s.plane.yawDeg(), 1e-9);
        s.snapCardinal(1);
        assertEquals(-90, s.plane.yawDeg(), 1e-9);

        var left = new PotPhysicsState(0, 0, 0, 37);
        left.snapCardinal(-1);
        assertEquals(0, left.plane.yawDeg(), 1e-9);
        left.snapCardinal(-1);
        assertEquals(-90, left.plane.yawDeg(), 1e-9);
    }
}
