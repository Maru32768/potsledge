package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static dev.marulabs.potsledge.physics.HammerPhysics.STEP_DT;

public final class PhysicsMetrics {
    private static final PhysicsParams MEASURED = PhysicsParams.DEFAULT.with("mouseSensitivity", 1.926)
                                                                       .with("stoneFriction", .8)
                                                                       .with("potGrip", 1)
                                                                       .with("headGrip", 10)
                                                                       .with("gripSpeed", 4)
                                                                       .with("gravity", 24)
                                                                       .with("swingSpeed", 880)
                                                                       .with("swingGain", 60)
                                                                       .with("swingForce", 225);

    private PhysicsMetrics() {
    }

    private static Box floor(PhysicsParams p) {
        return new Box(-100, -1, 100, 0, p.stoneFriction(), p.gripSpeed(), 1);
    }

    private static int steps(double seconds) {
        return (int) Math.round(seconds / STEP_DT);
    }

    private static void idle(PotPhysicsState s, List<Box> terrain, PhysicsParams p, double seconds) {
        for (int i = 0; i < steps(seconds); i++) {
            HammerPhysics.substep(s, terrain, 0, 0, p);
        }
    }

    private static double[] stroke(PotPhysicsState s,
                                   List<Box> terrain,
                                   PhysicsParams p,
                                   double cu,
                                   double cv,
                                   double seconds,
                                   double holdSeconds) {
        int move = steps(seconds);
        double peakV = s.v;
        double maxSpeed = 0;
        for (int i = 0; i < move + steps(holdSeconds); i++) {
            HammerPhysics.substep(s, terrain, i < move ? cu / move : 0, i < move ? cv / move : 0, p);
            peakV = Math.max(peakV, s.v);
            maxSpeed = Math.max(maxSpeed, Math.hypot(s.vu, s.vv));
        }
        return new double[]{peakV, maxSpeed};
    }

    private static String launchRow(PhysicsParams p, double counts, double seconds) {
        var terrain = List.of(floor(p));
        var s = new PotPhysicsState(0, 0, 0, 0);
        double len = .94;
        double ang = Math.toRadians(-78);
        s.setHeadOffset(len * Math.cos(ang), len * Math.sin(ang));
        s.aim(s.headRelU(), s.headRelV());
        idle(s, terrain, p, .5);
        double[] res = stroke(s, terrain, p, 0, -counts, seconds, 1.0);
        return String.format(Locale.ROOT,
                             "  pushDown(%4.0f, %.3fs): peak=%.2f end=%.2f maxSpeed=%.1f",
                             counts,
                             seconds,
                             res[0],
                             s.v,
                             res[1]);
    }

    private static String rowRow(PhysicsParams p, double counts, double seconds) {
        var terrain = List.of(floor(p));
        var s = new PotPhysicsState(0, 0, 0, 0);
        double len = 1.55;
        double ang = Math.toRadians(-35);
        s.setHeadOffset(len * Math.cos(ang), len * Math.sin(ang));
        s.aim(s.headRelU(), s.headRelV());
        idle(s, terrain, p, .5);
        double startU = s.u;
        double[] res = stroke(s, terrain, p, -counts, 0, seconds, 1.0);
        return String.format(Locale.ROOT,
                             "  row(%3.0f, %.1fs): du=%.2f maxSpeed=%.1f",
                             counts,
                             seconds,
                             s.u - startU,
                             res[1]);
    }

    private static String latencyStats(PhysicsParams p) {
        var terrain = List.of(floor(p),
                              new Box(1.2, 0, 3.2, 2.0, p.stoneFriction(), p.gripSpeed(), 2),
                              new Box(-3.0, 0, -1.5, 1.5, .02, 2.0, 3));
        var s = new PotPhysicsState(0, 0, 0, 0);
        s.setHeadOffset(1.0, .2);
        s.aim(1.0, .2);
        for (int i = 0; i < 1000; i++) {
            HammerPhysics.substep(s, terrain, Math.sin(i * .1) * 5, Math.cos(i * .1) * 5, p);
        }
        int samples = 2000;
        long[] times = new long[samples];
        for (int i = 0; i < samples; i++) {
            long start = System.nanoTime();
            HammerPhysics.substep(s, terrain, Math.sin(i * .1) * 5, Math.cos(i * .1) * 5, p);
            times[i] = System.nanoTime() - start;
        }
        Arrays.sort(times);
        return String.format(Locale.ROOT,
                             "  substep latency (us): p50=%.2f p95=%.2f p99=%.2f (target < 200.00)",
                             times[samples / 2] / 1000.0,
                             times[(int) (samples * .95)] / 1000.0,
                             times[(int) (samples * .99)] / 1000.0);
    }

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args.length > 0 ? args[0] : "build/metrics.txt");
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        var lines = new java.util.ArrayList<String>();
        for (var entry : List.of(new Named("MEASURED", MEASURED), new Named("DEFAULT", PhysicsParams.DEFAULT))) {
            lines.add("=== " + entry.name + " ===");
            lines.add("Ground hoist/jump:");
            for (double[] spec : new double[][]{{208, .0625}, {415, .0625}, {415, .125}, {415, .25}, {830, .125}, {830, .375}, {830, .75}, {600, .1}, {600, .3}, {600, .5}}) {
                lines.add(launchRow(entry.params, spec[0], spec[1]));
            }
            lines.add("Floor row:");
            for (double[] spec : new double[][]{{200, .1}, {300, .1}, {400, .1}, {500, .1}, {600, .1}, {720, .1}, {800, .1}, {400, .2}, {800, .4}}) {
                lines.add(rowRow(entry.params, spec[0], spec[1]));
            }
            double grade = Math.tan(Math.toRadians(23));
            var leanState = new PotPhysicsState(0, grade * PotPhysicsState.WIDTH / 2, 0, 0);
            var incline = List.of(new Box(-4,
                                          -3,
                                          4,
                                          4 * grade,
                                          entry.params.stoneFriction(),
                                          entry.params.gripSpeed(),
                                          1).withRises(0, 8 * grade));
            for (int i = 0; i < steps(3.0); i++) {
                HammerPhysics.substep(leanState, incline, 0, 0, entry.params);
            }
            lines.add(String.format(Locale.ROOT, "  slope(23 deg) tilt=%.2f deg", Math.toDegrees(leanState.tilt)));
            lines.add(latencyStats(entry.params));
        }
        Files.write(out, lines);
        System.out.println("Wrote physics metrics to " + out.toAbsolutePath());
    }

    private record Named(String name, PhysicsParams params) {
    }
}
