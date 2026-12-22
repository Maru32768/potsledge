package dev.marulabs.potsledge.physics;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsParamsTest {
    private static final RecordComponent[] COMPONENTS = PhysicsParams.class.getRecordComponents();

    @Test
    void defaultsAreAlreadyInRange() {
        assertEquals(PhysicsParams.DEFAULT, PhysicsParams.DEFAULT.sanitized());
    }

    @Test
    void sanitizedClampsEachComponentAroundItsDefault() {
        for (var component : COMPONENTS) {
            String name = component.getName();
            double standard = PhysicsParams.DEFAULT.get(name);
            double low = PhysicsParams.DEFAULT.with(name, -1e12)
                                              .sanitized()
                                              .get(name);
            double high = PhysicsParams.DEFAULT.with(name, 1e12)
                                               .sanitized()
                                               .get(name);
            assertTrue(low > -1e12 && low <= standard && standard <= high && high < 1e12 && low < high,
                       name + " range [" + low + ", " + high + "] around " + standard);
            assertEquals(low,
                         PhysicsParams.DEFAULT.with(name, low)
                                              .sanitized()
                                              .get(name),
                         name);
            assertEquals(high,
                         PhysicsParams.DEFAULT.with(name, high)
                                              .sanitized()
                                              .get(name),
                         name);
            double inside = (low + high) / 2;
            assertEquals(inside,
                         PhysicsParams.DEFAULT.with(name, inside)
                                              .sanitized()
                                              .get(name),
                         name);
        }
    }

    @Test
    void sanitizedReplacesNonFiniteValuesWithTheDefault() {
        for (var component : COMPONENTS) {
            String name = component.getName();
            for (double broken : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                assertEquals(PhysicsParams.DEFAULT.get(name),
                             PhysicsParams.DEFAULT.with(name, broken)
                                                  .sanitized()
                                                  .get(name),
                             name);
            }
        }
    }

    @Test
    void sanitizedLeavesTheOtherComponentsAlone() {
        var changed = PhysicsParams.DEFAULT.with("gravity", 1e12)
                                           .sanitized();
        for (var component : COMPONENTS) {
            String name = component.getName();
            if (!name.equals("gravity")) {
                assertEquals(PhysicsParams.DEFAULT.get(name), changed.get(name), name);
            }
        }
    }

    @Test
    void mouseSensitivityKeepsItsContract() {
        assertEquals(1.95, PhysicsParams.DEFAULT.mouseSensitivity());
        assertEquals(.1,
                     PhysicsParams.DEFAULT.with("mouseSensitivity", 0)
                                          .sanitized()
                                          .mouseSensitivity());
        assertEquals(5,
                     PhysicsParams.DEFAULT.with("mouseSensitivity", 9)
                                          .sanitized()
                                          .mouseSensitivity());
    }
}
