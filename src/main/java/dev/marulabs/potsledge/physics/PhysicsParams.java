package dev.marulabs.potsledge.physics;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;

// Masses are in units of the hammer's mass, so forces are in hammer masses x blocks/s^2.
public record PhysicsParams(double mouseSensitivity, double soundVolume, double stoneFriction, double potGrip,
        double headGrip, double headSlip, double gripSpeed, double gravity, double airDrag, double bodyMass,
        double hammerBalance, double swingSpeed, double swingGain, double swingSoft, double swingForce,
        double extendSpeed, double extendReach, double extendForce, double cursorSlowGain, double cursorFastGain,
        double cursorGainSpeed, double cursorReturn, double cursorReturnReach, double cursorPin, double cursorPinMoving,
        double cameraFollow, double tiltRock, double tiltRighting) {
    // potGrip holds the pot at friction .8 on default ground, where the head works from .175.
    public static final PhysicsParams DEFAULT = new PhysicsParams(1.95,
                                                                  100,
                                                                  .175,
                                                                  .8 / .175,
                                                                  6,
                                                                  .1,
                                                                  6.5,
                                                                  22,
                                                                  .22,
                                                                  7,
                                                                  .6,
                                                                  1400,
                                                                  75,
                                                                  .5,
                                                                  270,
                                                                  40,
                                                                  1.75,
                                                                  700,
                                                                  1.2,
                                                                  10,
                                                                  15500,
                                                                  7.2,
                                                                  1.1,
                                                                  1,
                                                                  1,
                                                                  8.5,
                                                                  .5,
                                                                  7.5);

    // {min, max} per component, in declaration order.
    private static final double[][] RANGES = {{.1, 5}, {0, 100}, {0, 2}, {0, 20}, {0, 20}, {0, 20}, {.5, 40}, {5, 60}, {0, 2}, {2, 20}, {.5, 1}, {100, 3600}, {1, 200}, {.01, 2}, {0, 3000}, {5, 200}, {.3, 4}, {0, 3000}, {0, 10}, {.1, 30}, {1000, 40000}, {0, 100}, {.1, 10}, {0, 1}, {0, 1}, {1, CameraLag.FIXED}, {.1, 20}, {1, 60}};

    private static final RecordComponent[] COMPONENTS = PhysicsParams.class.getRecordComponents();

    public double get(String name) {
        return values()[index(name)];
    }

    public static double min(String name) {
        return RANGES[index(name)][0];
    }

    public static double max(String name) {
        return RANGES[index(name)][1];
    }

    public PhysicsParams with(String name, double value) {
        double[] v = values();
        v[index(name)] = value;
        return of(v);
    }

    public PhysicsParams sanitized() {
        double[] v = values(), fallback = DEFAULT.values();
        for (int i = 0; i < v.length; i++) {
            v[i] = Double.isFinite(v[i]) ? Math.clamp(v[i], RANGES[i][0], RANGES[i][1]) : fallback[i];
        }
        return of(v);
    }

    private double[] values() {
        double[] v = new double[COMPONENTS.length];
        try {
            for (int i = 0; i < v.length; i++) {
                v[i] = (double) COMPONENTS[i].getAccessor()
                                             .invoke(this);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return v;
    }

    private static PhysicsParams of(double[] v) {
        Class<?>[] types = new Class<?>[COMPONENTS.length];
        Object[] args = new Object[COMPONENTS.length];
        for (int i = 0; i < types.length; i++) {
            types[i] = double.class;
            args[i] = v[i];
        }
        try {
            Constructor<PhysicsParams> canonical = PhysicsParams.class.getDeclaredConstructor(types);
            return canonical.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int index(String name) {
        for (int i = 0; i < COMPONENTS.length; i++) {
            if (COMPONENTS[i].getName()
                             .equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException(name);
    }
}
