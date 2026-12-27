package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PotPhysicsStateTest {
    @Test
    void aCopyCarriesEveryField() throws IllegalAccessException {
        var state = new PotPhysicsState(0, 0, 0, 0);
        var expected = new LinkedHashMap<Field, Object>();
        double value = 2.5;
        for (var field : PotPhysicsState.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            if (field.getType() == double.class) {
                field.setDouble(state, value++);
            } else if (field.getType() == PlaneBasis.class) {
                field.set(state, new PlaneBasis(value++));
            } else {
                fail("Teach PotPhysicsState.copy() and this test to copy " + field);
            }
            expected.put(field, field.get(state));
        }
        var copy = state.copy();
        assertNotSame(state, copy);
        for (var entry : expected.entrySet()) {
            var field = entry.getKey();
            assertEquals(entry.getValue(), field.get(copy), field.getName());
            field.set(copy, field.getType() == PlaneBasis.class ? new PlaneBasis(-1) : -1.0);
            assertEquals(entry.getValue(), field.get(state), field.getName());
        }
    }

    @Test
    void aTurnProjectsBothVelocityAndLeanOntoTheNewPlane() {
        var s = new PotPhysicsState(3, 4, -2, 30);
        s.u = 7;
        s.vu = -8;
        s.vv = 3;
        s.tilt = .2;
        s.tiltSpeed = -.6;
        double x = s.x(), z = s.z();
        s.setPlaneYaw(150);
        assertEquals(x, s.x(), 1e-12);
        assertEquals(z, s.z(), 1e-12);
        assertEquals(4, s.vu, 1e-12);
        assertEquals(3, s.vv);
        assertEquals(-.1, s.tilt, 1e-12);
        assertEquals(.3, s.tiltSpeed, 1e-12);
        assertEquals(-PotPhysicsState.SHOULDER * Math.sin(.1), s.shoulderU(), 1e-12);
    }

    @Test
    void snappingSkipsTheNearestCardinalOnlyWithinHalfADegree() {
        for (int side : new int[]{-1, 1}) {
            var onEdge = new PotPhysicsState(0, 0, 0, side * 89.5);
            onEdge.snapCardinal(side);
            assertEquals(side * 90, onEdge.plane.yawDeg());
            var near = new PotPhysicsState(0, 0, 0, side * 89.51);
            near.snapCardinal(0);
            assertEquals(side * 89.51, near.plane.yawDeg());
            near.snapCardinal(side);
            assertEquals(180, near.plane.yawDeg());
        }
    }

    @Test
    void turningIntoANarrowShaftFindsTheOpenDirectionAndCarriesTheCursorAlong() {
        var walls = List.of(new Box(-3, -3, -.45, 3, 1, 1, 1),
                            new Box(.45, -3, 3, 3, 1, 1, 2),
                            new Box(-.45, 1.7, .45, 3, 1, 1, 3));
        for (double angle : new double[]{0, Math.PI / 2}) {
            var s = new PotPhysicsState(5, 0, -6, 0);
            s.angle = angle;
            s.aim(s.headRelU() + .1, s.headRelV() + .15);
            PotDrive.turnTo(s, 90, turned -> {
                assertEquals(90, turned.plane.yawDeg());
                return walls;
            });
            assertEquals(0, s.headRelU(), 1e-10);
            assertEquals(-1, s.headRelV(), 1e-10);
            assertEquals(.1, s.targetU - s.headRelU(), 1e-10);
            assertEquals(.15, s.targetV - s.headRelV(), 1e-10);
        }
    }

    @Test
    void aTurnRetractsToTheExactMinimumBeforeChangingTheHammerAngle() {
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.length = 1.27;
        s.aim(1.4, -.15);
        double wall = PotPhysicsState.MIN + PotPhysicsState.HEAD;
        HammerPhysics.fitToPlane(s, ignored -> List.of(new Box(wall, -1, 2, 3, 1, 1, 1)));
        assertEquals(0, s.angle);
        assertEquals(PotPhysicsState.MIN, s.length);
        assertEquals(.13, s.targetU - s.headRelU(), 1e-12);
        assertEquals(-.15, s.targetV - s.headRelV(), 1e-12);
    }

    @Test
    void aBlockedVerticalHammerSwingsTowardsTheOpenSideOfTheShoulder() {
        for (int side : new int[]{-1, 1}) {
            var s = new PotPhysicsState(5, 3, -6, 35);
            s.u = 2;
            s.tilt = side * .35;
            s.setHeadOffset(0, 1.5);
            s.aim(.1, 1.37);
            double x = s.u + s.shoulderU(), y = s.v + PotPhysicsState.SHOULDER;
            var ceiling = new Box(x - (side > 0 ? 2 : .1), y + .4, x + (side > 0 ? .1 : 2), y + 3, 1, 1, 1);
            HammerPhysics.fitToPlane(s, ignored -> List.of(ceiling));
            assertEquals(1.5, s.length, 1e-12);
            assertEquals(Math.PI / 2 - side * Math.PI / 8, s.angle, 1e-12);
            assertEquals(.1, s.targetU - s.headRelU(), 1e-12);
            assertEquals(-.13, s.targetV - s.headRelV(), 1e-12);
        }
    }

    @Test
    void relocatingABlockedHeadStopsTheHammerButPreservesTheLean() {
        var state = new PotPhysicsState(0, 0, 0, 0);
        state.omega = 2;
        state.extensionSpeed = -3;
        state.tilt = .2;
        state.tiltSpeed = -.4;
        double u = state.headU(), v = state.headV();
        var obstacle = new Box(u - .1, v - .1, u + .1, v + .1, 1, 1, 1);

        HammerPhysics.fitToPlane(state, s -> List.of(obstacle));

        assertTrue(Math.max(Math.abs(state.headU() - u), Math.abs(state.headV() - v)) >= .1 + PotPhysicsState.HEAD);
        assertEquals(0, state.omega);
        assertEquals(0, state.extensionSpeed);
        assertEquals(.2, state.tilt);
        assertEquals(-.4, state.tiltSpeed);
    }
}
