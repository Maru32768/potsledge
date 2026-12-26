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
    void cardinalSlicesIncludeTheLastTouchingFaceOnEitherSide() {
        double half = PotPhysicsState.WIDTH / 2;
        for (double side : new double[]{-1, 1}) {
            double edge = side * half;
            double outside = side * Math.nextUp(half);
            var east = new PlaneBasis(0);
            var south = new PlaneBasis(90);
            assertNotNull(east.chord(1, 2, edge, edge, half));
            assertNull(east.chord(1, 2, outside, outside, half));
            assertNotNull(south.chord(edge, edge, 1, 2, half));
            assertNull(south.chord(outside, outside, 1, 2, half));
        }
    }

    @Test
    void aDiagonalCornerBecomesAThinObstacleAtTheCentreOfTheOverlap() {
        double half = PotPhysicsState.WIDTH / 2;
        for (double yaw : new double[]{45, -135}) {
            var plane = new PlaneBasis(yaw);
            double sign = Math.signum(yaw);
            var graze = plane.sliceAabb(1, 2, 2.5, 3.5, 6, 7, half, .13, 8, 45);
            assertNotNull(graze);
            assertEquals(sign * 2.25 * Math.sqrt(2), graze.left(), 1e-12);
            assertEquals(graze.left(), graze.right());
            assertEquals(6, graze.bottom());
            assertEquals(7, graze.top());
            assertEquals(.13, graze.friction());
            assertEquals(8, graze.gripSpeed());
            assertEquals(45, graze.block());
            var full = plane.sliceAabb(1, 2, 1, 2, 6, 7, half, .13, 8, 45);
            assertNotNull(full);
            double lo = (1 - half) * Math.sqrt(2), hi = (2 + half) * Math.sqrt(2);
            assertEquals((yaw > 0 ? lo : -hi) + half, full.left(), 1e-12);
            assertEquals((yaw > 0 ? hi : -lo) - half, full.right(), 1e-12);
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

    @Test
    void projectAndChordMatchAnalyticalAxisAndObliqueSlices() {
        var east = new PlaneBasis(0);
        assertEquals(3.0, east.project(3.0, 4.0), 1e-12);
        var south = new PlaneBasis(90);
        assertEquals(4.0, south.project(3.0, 4.0), 1e-12);

        // Axis-aligned inclusion/exclusion at the exact halfWidth boundary.
        var eastChord = east.chord(-1.0, 2.0, -0.5, 0.5, 0.25);
        assertNotNull(eastChord);
        assertEquals(-1.25, eastChord.enter(), 1e-12);
        assertEquals(2.25, eastChord.exit(), 1e-12);
        assertNull(east.chord(-1.0, 2.0, 0.26, 0.5, 0.25));
        assertNull(east.chord(-1.0, 2.0, -0.5, -0.26, 0.25));

        var southChord = south.chord(-0.5, 0.5, -1.0, 2.0, 0.25);
        assertNotNull(southChord);
        assertEquals(-1.25, southChord.enter(), 1e-12);
        assertEquals(2.25, southChord.exit(), 1e-12);
        assertNull(south.chord(0.26, 0.5, -1.0, 2.0, 0.25));
        assertNull(south.chord(-0.5, -0.26, -1.0, 2.0, 0.25));

        // Oblique yaw checks exact enter/exit math and rejects vanishing chords.
        var oblique = new PlaneBasis(30);
        var chord = oblique.chord(-0.5, 1.5, -0.25, 0.75, 0.25);
        assertNotNull(chord);
        double ux = Math.cos(Math.toRadians(30)), uz = Math.sin(Math.toRadians(30));
        assertEquals(-0.75 / ux, chord.enter(), 1e-12);
        assertEquals(1.0 / uz, chord.exit(), 1e-12);
        assertNull(east.chord(-5e-10, 5e-10, -0.5, 0.5, 0.0));
    }
}
