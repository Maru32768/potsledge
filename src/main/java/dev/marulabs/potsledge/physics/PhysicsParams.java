package dev.marulabs.potsledge.physics;

import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.util.List;

// Masses are in units of the hammer's mass, so forces are in hammer masses x blocks/s^2.
public record PhysicsParams(double mouseSensitivity, double soundVolume, double stoneFriction, double potGrip,
        double headGrip, double headSlip, double gripSpeed, double gravity, double airDrag, double bodyMass,
        double hammerBalance, double swingSpeed, double swingGain, double swingSoft, double swingForce,
        double extendSpeed, double extendReach, double extendForce, double cursorSlowGain, double cursorFastGain,
        double cursorGainSpeed, double cursorReturn, double cursorReturnReach, double cursorPin, double cursorPinMoving,
        double cameraFollow, double tiltRock, double tiltRighting, double slimeBounce) {
    private static final RecordComponent[] COMPONENTS = PhysicsParams.class.getRecordComponents();

    private record Def(String name, double standard, double min, double max) {
    }

    // potGrip holds the pot at friction .8 on default ground, where the head works from .175.
    private static final List<Def> DEFS = List.of(new Def("mouseSensitivity", 1.95, .1, 5),
                                                  new Def("soundVolume", 100, 0, 100),
                                                  new Def("stoneFriction", .175, 0, 2),
                                                  new Def("potGrip", .8 / .175, 0, 20),
                                                  new Def("headGrip", 6, 0, 20),
                                                  new Def("headSlip", .1, 0, 20),
                                                  new Def("gripSpeed", 6.5, .5, 40),
                                                  new Def("gravity", 22, 5, 60),
                                                  new Def("airDrag", .22, 0, 2),
                                                  new Def("bodyMass", 7, 2, 20),
                                                  new Def("hammerBalance", .6, .5, 1),
                                                  new Def("swingSpeed", 1400, 100, 3600),
                                                  new Def("swingGain", 75, 1, 200),
                                                  new Def("swingSoft", .5, .01, 2),
                                                  new Def("swingForce", 270, 0, 3000),
                                                  new Def("extendSpeed", 40, 5, 200),
                                                  new Def("extendReach", 1.75, .3, 4),
                                                  new Def("extendForce", 700, 0, 3000),
                                                  new Def("cursorSlowGain", 1.2, 0, 10),
                                                  new Def("cursorFastGain", 10, .1, 30),
                                                  new Def("cursorGainSpeed", 15500, 1000, 40000),
                                                  new Def("cursorReturn", 7.2, 0, 100),
                                                  new Def("cursorReturnReach", 1.1, .1, 10),
                                                  new Def("cursorPin", 1, 0, 1),
                                                  new Def("cursorPinMoving", 1, 0, 1),
                                                  new Def("cameraFollow", 8.5, 1, CameraLag.FIXED),
                                                  new Def("tiltRock", .5, .1, 20),
                                                  new Def("tiltRighting", 7.5, 1, 60),
                                                  new Def("slimeBounce", .8, 0, 1));

    static {
        if (DEFS.size() != COMPONENTS.length) {
            throw new IllegalStateException(DEFS.size() + " defs for " + COMPONENTS.length + " components");
        }
        for (int i = 0; i < COMPONENTS.length; i++) {
            Def def = DEFS.get(i);
            boolean ordered = Double.isFinite(def.min) && Double.isFinite(def.standard) && Double.isFinite(def.max)
                    && def.min <= def.standard && def.standard <= def.max && def.min < def.max;
            if (!def.name.equals(COMPONENTS[i].getName()) || !ordered) {
                throw new IllegalStateException(def + " for " + COMPONENTS[i].getName());
            }
        }
    }

    public static final PhysicsParams DEFAULT = of(DEFS.stream()
                                                       .mapToDouble(Def::standard)
                                                       .toArray());

    public double get(String name) {
        return values()[index(name)];
    }

    public static double min(String name) {
        return DEFS.get(index(name)).min;
    }

    public static double max(String name) {
        return DEFS.get(index(name)).max;
    }

    public PhysicsParams with(String name, double value) {
        double[] v = values();
        v[index(name)] = value;
        return of(v);
    }

    public PhysicsParams sanitized() {
        double[] v = values();
        for (int i = 0; i < v.length; i++) {
            Def def = DEFS.get(i);
            v[i] = Double.isFinite(v[i]) ? Math.clamp(v[i], def.min, def.max) : def.standard;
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
