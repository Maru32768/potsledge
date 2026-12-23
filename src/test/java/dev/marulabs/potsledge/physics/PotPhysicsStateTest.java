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
