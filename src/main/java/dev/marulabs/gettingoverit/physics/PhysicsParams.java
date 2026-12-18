package dev.marulabs.gettingoverit.physics;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;

public record PhysicsParams(
        double mouseSensitivity,
        double stoneFriction
) {
    public static final PhysicsParams DEFAULT = new PhysicsParams(1.5, 1.0);

    // {min, max} per component, in declaration order.
    private static final double[][] RANGES = {{.1, 2.4}, {0, 20}};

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
