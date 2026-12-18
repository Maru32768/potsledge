package dev.marulabs.gettingoverit.physics;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;

// Masses are in units of the hammer's mass, so forces are in hammer masses x blocks/s^2.
public record PhysicsParams(
        double mouseSensitivity,
        double stoneFriction,
        double headGrip,
        double gravity,
        double airDrag,
        double bodyMass,
        double swingSpeed,
        double swingGain,
        double swingForce,
        double extendSpeed,
        double extendReach,
        double extendForce,
        double cursorSlowGain,
        double cursorFastGain,
        double cursorGainSpeed,
        double cursorReturn,
        double returnSlowSpeed,
        double returnFastSpeed,
        double flickHold
) {
    public static final PhysicsParams DEFAULT = new PhysicsParams(
            1.5, .8, 5, 24, .22, 7, 800, 20, 750, 40, 1.77, 470, .3, 4.7, 12000, 15, 2500, 4000, .1);

    // {min, max} per component, in declaration order.
    private static final double[][] RANGES = {
            {.1, 2.4}, {0, 2}, {0, 20}, {5, 60}, {0, 2}, {2, 20}, {100, 1500}, {1, 60}, {0, 3000},
            {5, 80}, {.3, 4}, {0, 3000}, {0, 10}, {.1, 10}, {1000, 40000}, {0, 60}, {0, 20000}, {100, 40000},
            {.01, .5}};

    private static final RecordComponent[] COMPONENTS = PhysicsParams.class.getRecordComponents();

    public double get(String name) {
        return values()[index(name)];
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
            for (int i = 0; i < v.length; i++) v[i] = (double) COMPONENTS[i].getAccessor().invoke(this);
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
        for (int i = 0; i < COMPONENTS.length; i++) if (COMPONENTS[i].getName().equals(name)) return i;
        throw new IllegalArgumentException(name);
    }
}
