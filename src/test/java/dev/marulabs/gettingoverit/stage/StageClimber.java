package dev.marulabs.gettingoverit.stage;

import dev.marulabs.gettingoverit.physics.CollisionWorld;
import dev.marulabs.gettingoverit.physics.HammerPhysics;
import dev.marulabs.gettingoverit.physics.PhysicsParams;
import dev.marulabs.gettingoverit.physics.PlaneBasis;
import dev.marulabs.gettingoverit.physics.PotPhysicsState;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import static java.lang.Math.*;

public final class StageClimber {
    private static final int SECONDS = 280;
    private static final Stroke SETTLE = new Stroke(0, 0, 0, 12);
    private static final Field[] FIELDS = Arrays.stream(PotPhysicsState.class.getDeclaredFields())
            .filter(f -> !Modifier.isStatic(f.getModifiers())).toArray(Field[]::new);

    private static PotPhysicsState copy(PotPhysicsState state) {
        var next = new PotPhysicsState(0, 0, 0, 0);
        try {
            for (var f : FIELDS) {
                if (!f.getType().isPrimitive() && f.getType() != PlaneBasis.class)
                    throw new IllegalStateException("Need a copy strategy for " + f);
                f.set(next, f.get(state));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return next;
    }

    record Stroke(int u, int v, int moving, int hold) {
        static Stroke draw(Random random) {
            if (random.nextInt(5) == 0) return new Stroke(0, 0, 0, 4 + random.nextInt(12));
            int counts = 200 * (1 + random.nextInt(4));
            double angle = (random.nextBoolean() ? random.nextInt(16) : -random.nextInt(9)) * PI / 8;
            return new Stroke((int) round(counts * cos(angle)), (int) round(counts * sin(angle)),
                    2 + random.nextInt(3), random.nextInt(7));
        }

        void play(PotPhysicsState s, CollisionWorld terrain) {
            int steps = moving * HammerPhysics.STEPS;
            for (int i = 0; i < steps + hold * HammerPhysics.STEPS; i++)
                HammerPhysics.substep(s, terrain.slice(s), i < steps ? (double) u / steps : 0,
                        i < steps ? (double) v / steps : 0, PhysicsParams.DEFAULT);
        }
    }

    private final Supplier<PotPhysicsState> start;
    private final int[] goal;
    private final int ground;
    private final long seed;

    // start makes the pot's first state in the numbers its terrain is given in: the game measures u from where
    // the pot starts and v as the world's height, and a route found in other numbers drifts away from the game's
    // within seconds. goal is a block column by the state's x() and a height above ground, which is the v of
    // the course's lowest floor.
    StageClimber(Supplier<PotPhysicsState> start, int[] goal, int ground, long seed) {
        this.start = start;
        this.goal = goal;
        this.ground = ground;
        this.seed = seed;
    }

    private boolean atGoal(PotPhysicsState s) {
        return floor(s.x()) == goal[0] && abs(s.v - ground - goal[1]) < .001 && s.load > 0 && hypot(s.vu, s.vv) < .05;
    }

    private boolean staysAtGoal(PotPhysicsState s, CollisionWorld terrain) {
        if (!atGoal(s)) return false;
        var next = copy(s);
        for (int i = 0; i < SETTLE.hold * HammerPhysics.STEPS; i++) {
            HammerPhysics.substep(next, terrain.slice(next), 0, 0, PhysicsParams.DEFAULT);
            if (!atGoal(next)) return false;
        }
        return true;
    }

    private record Cell(int x, int y, boolean airborne) {
        static Cell of(PotPhysicsState s) {
            return new Cell((int) floor(s.x()), (int) round(s.v), s.load == 0);
        }
    }

    private record Pose(int x, int y, int angle, int vx, int vy) {
        static Pose of(PotPhysicsState s) {
            return new Pose((int) floor(s.x() * 3), (int) round(s.v * 2), (int) round(s.angle * 4 / PI),
                    (int) signum(rint(s.vu / 3)), (int) signum(rint(s.vv / 3)));
        }
    }

    private record Node(PotPhysicsState state, Node parent, Stroke stroke, int depth) {
        Node extend(Stroke move, CollisionWorld terrain) {
            var next = copy(state);
            move.play(next, terrain);
            return new Node(next, this, move, depth + 1);
        }
    }

    private static class Bucket {
        final HashMap<Pose, Integer> index = new HashMap<>();
        final List<Node> poses = new ArrayList<>();
        final int first;
        double priority;

        Bucket(int first, double priority) {
            this.first = first;
            this.priority = priority;
        }

        void add(Node node) {
            int i = index.computeIfAbsent(Pose.of(node.state), k -> poses.size());
            if (i == poses.size()) poses.add(node);
            else if (node.depth <= poses.get(i).depth) poses.set(i, node);
        }
    }

    private final HashMap<Cell, Bucket> archive = new HashMap<>();
    private final PriorityQueue<Bucket> frontier = new PriorityQueue<>(Comparator.comparingDouble(b -> b.priority));

    // A long traverse may run away from the goal. Only favour its column strongly near the end.
    private double distance(Cell cell) {
        int dx = abs(cell.x - goal[0]), dy = abs(cell.y - ground - goal[1]);
        return dy + .04 * dx + min(6, dx + dy) + (cell.airborne ? 2 : 0);
    }

    private void save(Node node, int trial) {
        archive.computeIfAbsent(Cell.of(node.state), cell -> {
            var bucket = new Bucket(trial, distance(cell));
            frontier.add(bucket);
            return bucket;
        }).add(node);
    }

    private Node pick(Random random) {
        var bucket = frontier.remove();
        bucket.priority += .025;
        frontier.add(bucket);
        return bucket.poses.get(random.nextInt(bucket.poses.size()));
    }

    record Result(boolean reached, List<Stroke> route, int trials) {}

    Result search(CollisionWorld terrain, int limit) throws Exception {
        return search(() -> terrain, 1, limit);
    }

    private Result search(Supplier<CollisionWorld> terrain, int threads, int limit) throws Exception {
        archive.clear();
        frontier.clear();
        var random = new Random(seed);
        var worlds = ThreadLocal.withInitial(terrain);
        var best = new Node(start.get(), null, null, 0);
        int tried = 0;
        save(best, tried);
        long begin = System.nanoTime();
        try (var pool = Executors.newFixedThreadPool(threads)) {
            while (tried < limit && System.nanoTime() - begin < SECONDS * 1_000_000_000L) {
                // Draw and accept in a fixed order so scheduling cannot change the route for a seed.
                var batch = new ArrayList<Callable<Node>>();
                for (int i = 0; i < min(64, limit - tried); i++) {
                    var parent = pick(random);
                    var move = Stroke.draw(random);
                    batch.add(() -> parent.extend(move, worlds.get()));
                }
                for (var future : pool.invokeAll(batch)) {
                    var node = future.get();
                    save(node, ++tried);
                    if (atGoal(node.state)) {
                        var rested = node.extend(SETTLE, worlds.get());
                        if (staysAtGoal(rested.state, worlds.get())) return result(rested, true, tried);
                    }
                    if (node.state.load > 0 && (best.state.load == 0 ||
                            distance(Cell.of(node.state)) < distance(Cell.of(best.state)))) best = node;
                }
            }
        }
        return result(best, false, tried);
    }

    private Result result(Node last, boolean reached, int tried) {
        var path = new ArrayList<Node>();
        for (Node node = last; node != null; node = node.parent) path.add(node);
        var from = path.getLast().state;
        int previous = 0, most = 0;
        String hardest = "";
        System.out.println("Trials between first visits to route cells (u, v), ending at rest for a successful climb:");
        for (var node : path.reversed()) {
            var s = node.state;
            double span = hypot(s.u - from.u, s.v - from.v);
            if (node != last && span < 5) continue;
            if (!reached && span < .5) continue;
            int first = node == last && reached ? tried : archive.get(Cell.of(s)).first;
            if (first <= previous) continue;
            String stretch = String.format(Locale.ROOT, "(%6.2f, %5.2f) -> (%6.2f, %5.2f) %7d",
                    from.x(), from.v - ground, s.x(), s.v - ground, first - previous);
            System.out.printf("  %s%n", stretch);
            if (first - previous > most) {
                most = first - previous;
                hardest = stretch;
            }
            previous = first;
            from = s;
        }
        if (most > 0) System.out.println("Most trials: " + hardest);
        if (!reached) {
            System.out.printf("%d trials since the last milestone%n", tried - previous);
            var highest = archive.keySet().stream().filter(c -> !c.airborne).mapToInt(Cell::y).max();
            highest.ifPresent(y -> {
                var columns = archive.keySet().stream().filter(c -> !c.airborne && c.y == y).mapToInt(Cell::x).summaryStatistics();
                System.out.printf("Highest supported cells at y=%d, westernmost x=%d, easternmost x=%d%n",
                        y - ground, columns.getMin(), columns.getMax());
            });
        }
        System.out.printf(Locale.ROOT, "%s at (%.2f, %.2f) after %d trials%n",
                reached ? "Reached goal" : "Goal not reached. Best foothold", last.state.x(), last.state.v - ground, tried);
        return new Result(reached, path.reversed().stream().skip(1).map(Node::stroke).toList(), tried);
    }

    void prove(List<Stroke> route, Path file, CollisionWorld terrain) throws IOException {
        var lines = new ArrayList<String>();
        lines.add("# countsRight countsUp movingTicks idleTicks (20 ticks/s, counts spread evenly)");
        for (var move : route) lines.add(move.u + " " + move.v + " " + move.moving + " " + move.hold);
        Files.write(file, lines);
        var s = start.get();
        for (String line : Files.readAllLines(file)) {
            if (line.startsWith("#")) continue;
            int[] a = Arrays.stream(line.split(" ")).mapToInt(Integer::parseInt).toArray();
            new Stroke(a[0], a[1], a[2], a[3]).play(s, terrain);
        }
        if (!staysAtGoal(s, terrain)) throw new IllegalStateException("Replay missed the goal: " + file);
        System.out.println("Replay passed: " + file);
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(System.getProperty("stage.root", "."));
        var stage = Stage.parse(Files.readAllLines(root.resolve(args[0])));
        long seed = args.length > 1 ? Long.parseLong(args[1]) : 1;
        int limit = args.length > 2 ? Integer.parseInt(args[2]) : 1_000_000;
        System.out.printf("Seed %d, up to %d trials or %d s%n", seed, limit, SECONDS);
        var terrain = StageTerrain.of(stage);
        var climber = new StageClimber(terrain::start, stage.goal(), Stage.GROUND, seed);
        long begin = System.nanoTime();
        var result = climber.search(() -> StageTerrain.of(stage), min(16, Runtime.getRuntime().availableProcessors()), limit);
        System.out.printf(Locale.ROOT, "Search %.2f s, play %.2f s, %d strokes%n",
                (System.nanoTime() - begin) * 1e-9, result.route.stream().mapToInt(m -> m.moving + m.hold).sum() * .05,
                result.route.stream().filter(m -> m.moving > 0).count());
        Path file = root.resolve("build/climb.txt");
        if (!result.reached) {
            Files.deleteIfExists(file);
            throw new IllegalStateException("No route found within the search budget");
        }
        climber.prove(result.route, file, terrain);
    }
}
