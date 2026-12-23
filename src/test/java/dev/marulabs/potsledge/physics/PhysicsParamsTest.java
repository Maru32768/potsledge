package dev.marulabs.potsledge.physics;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.LinkedHashMap;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsParamsTest {
    private static final RecordComponent[] COMPONENTS = PhysicsParams.class.getRecordComponents();

    @Test
    void defaultsAreAlreadyInRange() {
        assertEquals(PhysicsParams.DEFAULT, PhysicsParams.DEFAULT.sanitized());
    }

    @Test
    void defaultsKeepTheirExactValues() {
        var golden = new LinkedHashMap<String, Double>();
        golden.put("mouseSensitivity", 1.95);
        golden.put("soundVolume", 100.0);
        golden.put("stoneFriction", .175);
        golden.put("potGrip", 4.571428571428572);
        golden.put("headGrip", 6.0);
        golden.put("headSlip", .1);
        golden.put("gripSpeed", 6.5);
        golden.put("gravity", 22.0);
        golden.put("airDrag", .22);
        golden.put("bodyMass", 7.0);
        golden.put("hammerBalance", .6);
        golden.put("swingSpeed", 1400.0);
        golden.put("swingGain", 75.0);
        golden.put("swingSoft", .5);
        golden.put("swingForce", 270.0);
        golden.put("extendSpeed", 40.0);
        golden.put("extendReach", 1.75);
        golden.put("extendForce", 700.0);
        golden.put("cursorSlowGain", 1.2);
        golden.put("cursorFastGain", 10.0);
        golden.put("cursorGainSpeed", 15500.0);
        golden.put("cursorReturn", 7.2);
        golden.put("cursorReturnReach", 1.1);
        golden.put("cursorPin", 1.0);
        golden.put("cursorPinMoving", 1.0);
        golden.put("cameraFollow", 8.5);
        golden.put("tiltRock", .5);
        golden.put("tiltRighting", 7.5);
        assertEquals(golden.keySet()
                           .stream()
                           .toList(),
                     Arrays.stream(COMPONENTS)
                           .map(RecordComponent::getName)
                           .toList());
        golden.forEach((name, value) -> assertEquals(value, PhysicsParams.DEFAULT.get(name), name));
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
