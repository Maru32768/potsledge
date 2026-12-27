package dev.marulabs.potsledge.stage;

import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.HammerPhysics;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PotDrive;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static java.lang.Math.*;

public final class StageClimber {
    static final int DEFAULT_TRIALS = 2_000_000;
    private static final int SECONDS = 900;
    // Capture retains two poses per tick. A short line can request hours of frames before reaching the goal.
    private static final int MAX_ROUTE_TICKS = 60 * 60 * 20;
    static final int MAX_ROUTE_SUBSTEPS = MAX_ROUTE_TICKS * HammerPhysics.STEPS;
    // An hour of a player's mouse, a line for each substep, takes about 20 MiB.
    private static final int MAX_ROUTE_BYTES = 32 * 1024 * 1024;
    // A player turns anywhere on a pad and so comes up beside the goal's column, this far from it at most while
    // on the summit's gold.
    private static final int SUMMIT_REACH = 3;
    private static final Stroke TURN_TICK = new Stroke(0, 0, 0, 1);
    private static final Stroke SETTLE = new Stroke(0, 0, 0, 12);

    sealed interface Move {
        default void play(PotPhysicsState s, CollisionWorld terrain) {
            play(s, terrain, stepped -> {
            });
        }

        void play(PotPhysicsState s, CollisionWorld terrain, Consumer<PotPhysicsState> everySubstep);

        static @Nullable Move parse(String line) {
            String[] word = line.split(" ", 6);
            try {
                if (word[0].equals("mouse")) {
                    return word.length == 5 ? new Mouse(Double.parseDouble(word[1]),
                                                        Double.parseDouble(word[2]),
                                                        Integer.parseInt(word[3]),
                                                        Integer.parseInt(word[4]))
                            : null;
                }
                if (word[0].equals("yaw")) {
                    return word.length == 2 ? new Yaw(Double.parseDouble(word[1])) : null;
                }
                if (word[0].equals("turn")) {
                    return word.length == 2 ? new Turn(Integer.parseInt(word[1])) : null;
                }
                if (word.length != 4) {
                    return null;
                }
                int u = Integer.parseInt(word[0]), v = Integer.parseInt(word[1]);
                int moving = Integer.parseInt(word[2]), hold = Integer.parseInt(word[3]);
                if (moving < 0 || hold < 0 || (long) moving + hold > MAX_ROUTE_TICKS) {
                    return null;
                }
                if (moving == 0 && (u != 0 || v != 0 || hold == 0)) {
                    return null;
                }
                return new Stroke(u, v, moving, hold);
            } catch (IllegalArgumentException invalid) {
                return null;
            }
        }
    }

    // What the client does for a turn key: the plane goes to a yaw about the pot, and a head that the new
    // plane has a block for moves out of it.
    record Turn(int yaw) implements Move {
        Turn {
            if (yaw % 90 != 0) {
                throw new IllegalArgumentException("Turn yaw must be a multiple of 90 degrees: " + yaw);
            }
        }

        int ticks(double from) {
            return abs(IEEEremainder(yaw - from, 360)) == 180 ? 2 : 1;
        }

        @Override
        public void play(PotPhysicsState s, CollisionWorld terrain, Consumer<PotPhysicsState> everySubstep) {
            double from = s.plane.yawDeg();
            double delta = IEEEremainder(yaw - from, 360);
            int ticks = ticks(from);
            // The server checks each quarter turn in a sync of its own. Even an intermediate plane can
            // move the hammer when it meets a block. A waypoint on the current heading only waits.
            for (int tick = 1; tick <= ticks; tick++) {
                if (delta != 0) {
                    PotDrive.turnTo(s, from + delta * tick / ticks, terrain);
                }
                TURN_TICK.play(s, terrain, everySubstep);
            }
        }
    }

    // A player's own turn, which takes no time.
    record Yaw(double degrees) implements Move {
        Yaw {
            if (!Double.isFinite(degrees)) {
                throw new IllegalArgumentException("Yaw must be finite: " + degrees);
            }
        }

        @Override
        public void play(PotPhysicsState s, CollisionWorld terrain, Consumer<PotPhysicsState> everySubstep) {
            PotDrive.turnTo(s, degrees, terrain);
        }
    }

    // A player's own mouse: substeps that each take one of the equal shares of a frame's counts.
    record Mouse(double u, double v, int shares, int substeps) implements Move {
        Mouse {
            if (!Double.isFinite(u) || !Double.isFinite(v) || shares < 1 || substeps < 1) {
                throw new IllegalArgumentException("Invalid mouse input: " + u + " " + v + " " + shares + " "
                        + substeps);
            }
        }

        boolean sameRate(Mouse other) {
            return u / shares == other.u / other.shares && v / shares == other.v / other.shares;
        }

        @Override
        public void play(PotPhysicsState s, CollisionWorld terrain, Consumer<PotPhysicsState> everySubstep) {
            for (int i = 0; i < substeps; i++) {
                HammerPhysics.substep(s, terrain.slice(s), u / shares, v / shares, PhysicsParams.DEFAULT);
                everySubstep.accept(s);
            }
        }
    }

    record Stroke(int u, int v, int moving, int hold) implements Move {
        static Stroke draw(Random random) {
            if (random.nextInt(5) == 0) {
                return new Stroke(0, 0, 0, 4 + random.nextInt(12));
            }
            int counts = 200 * (1 + random.nextInt(4));
            double angle = (random.nextBoolean() ? random.nextInt(16) : -random.nextInt(9)) * PI / 8;
            return new Stroke((int) round(counts * cos(angle)),
                              (int) round(counts * sin(angle)),
                              2 + random.nextInt(3),
                              random.nextInt(7));
        }

        @Override
        public void play(PotPhysicsState s, CollisionWorld terrain, Consumer<PotPhysicsState> everySubstep) {
            for (var part : parts()) {
                part.play(s, terrain, everySubstep);
            }
        }

        List<Mouse> parts() {
            int steps = moving * HammerPhysics.STEPS, still = hold * HammerPhysics.STEPS;
            var parts = new ArrayList<Mouse>();
            if (steps > 0) {
                parts.add(new Mouse(u, v, steps, steps));
            }
            if (still > 0) {
                parts.add(new Mouse(0, 0, 1, still));
            }
            return parts;
        }
    }

    private final Supplier<PotPhysicsState> start;
    private final List<Stage.Turn> turns;
    private final int ground;
    private final long seed;
    // Where the leg being searched ends: {x, y, z}.
    private int[] goal;
    private final int reach;

    // start makes the pot's first state in the numbers its terrain is given in: the game measures u from where
    // the pot starts and v as the world's height, and a route found in other numbers drifts away from the game's
    // within seconds. The route is a leg to each of turns in order, at rest in whose block column the plane
    // turns, and one more to goal. A column is {x, y, z} by the state's x() and z() and a height above ground,
    // which is the v of the course's lowest floor.
    StageClimber(Supplier<PotPhysicsState> start, List<Stage.Turn> turns, int[] goal, int ground, long seed) {
        this(start, turns, goal, ground, seed, 0);
    }

    private StageClimber(Supplier<PotPhysicsState> start,
                         List<Stage.Turn> turns,
                         int[] goal,
                         int ground,
                         long seed,
                         int reach) {
        this.goal = goal;
        this.reach = reach;
        this.start = start;
        this.turns = new ArrayList<>(turns);
        // The last leg's end is no turn: its yaw is never read.
        this.turns.add(new Stage.Turn(goal[0], goal[1], goal[2], 0));
        this.ground = ground;
        this.seed = seed;
    }

    boolean atGoal(PotPhysicsState s) {
        return abs(floor(s.x()) - goal[0]) <= reach && abs(floor(s.z()) - goal[2]) <= reach
                && abs(s.v - ground - goal[1]) < .001 && s.load > 0 && hypot(s.vu, s.vv) < .05;
    }

    // The same course, with goal checks that look for a player on its summit.
    StageClimber forPlayer() {
        var end = turns.getLast();
        return new StageClimber(start,
                                turns.subList(0, turns.size() - 1),
                                new int[]{end.x(), end.y(), end.z()},
                                ground,
                                seed,
                                SUMMIT_REACH);
    }

    boolean staysAtGoal(PotPhysicsState s, CollisionWorld terrain) {
        if (!atGoal(s)) {
            return false;
        }
        var next = s.copy();
        for (int i = 0; i < SETTLE.hold * HammerPhysics.STEPS; i++) {
            HammerPhysics.substep(next, terrain.slice(next), 0, 0, PhysicsParams.DEFAULT);
            if (!atGoal(next)) {
                return false;
            }
        }
        return true;
    }

    private record Cell(int x, int z, int y, boolean airborne) {
        static Cell of(PotPhysicsState s) {
            return new Cell((int) floor(s.x()), (int) floor(s.z()), (int) round(s.v), s.load == 0);
        }
    }

    private record Pose(int along, int y, int angle, int vx, int vy) {
        static Pose of(PotPhysicsState s) {
            return new Pose((int) floor(s.plane.project(s.x(), s.z()) * 3),
                            (int) round(s.v * 2),
                            (int) round(s.angle * 4 / PI),
                            (int) signum(rint(s.vu / 3)),
                            (int) signum(rint(s.vv / 3)));
        }
    }

    private record Node(PotPhysicsState state, Node parent, Stroke stroke, int depth) {
        Node extend(Stroke move, CollisionWorld terrain) {
            var next = state.copy();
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
            if (i == poses.size()) {
                poses.add(node);
            } else if (node.depth <= poses.get(i).depth) {
                poses.set(i, node);
            }
        }
    }

    private final HashMap<Cell, Bucket> archive = new HashMap<>();
    private final PriorityQueue<Bucket> frontier = new PriorityQueue<>(Comparator.comparingDouble(b -> b.priority));

    // A long traverse may run away from the goal. Only favour its column strongly near the end.
    private double distance(Cell cell) {
        int dx = abs(cell.x - goal[0]) + abs(cell.z - goal[2]), dy = abs(cell.y - ground - goal[1]);
        return dy + .04 * dx + min(6, dx + dy) + (cell.airborne ? 2 : 0);
    }

    private void save(Node node, int trial) {
        archive.computeIfAbsent(Cell.of(node.state), cell -> {
            var bucket = new Bucket(trial, distance(cell));
            frontier.add(bucket);
            return bucket;
        })
               .add(node);
    }

    private Node pick(Random random) {
        var bucket = frontier.remove();
        bucket.priority += .025;
        frontier.add(bucket);
        return bucket.poses.get(random.nextInt(bucket.poses.size()));
    }

    record Result(boolean reached, List<Move> route, int trials) {
    }

    // limit is the trials a leg may take, and SECONDS is for all of them.
    Result search(CollisionWorld terrain, int limit) throws Exception {
        return search(() -> terrain, 1, limit);
    }

    private Result search(Supplier<CollisionWorld> terrain, int threads, int limit) throws Exception {
        var random = new Random(seed);
        var worlds = ThreadLocal.withInitial(terrain);
        var route = new ArrayList<Move>();
        var from = start.get();
        int tried = 0;
        long begin = System.nanoTime();
        try (var pool = Executors.newFixedThreadPool(threads)) {
            for (int leg = 0; leg < turns.size(); leg++) {
                var end = turns.get(leg);
                goal = new int[]{end.x(), end.y(), end.z()};
                var found = leg(from, random, worlds, pool, limit, begin);
                report(found, leg);
                tried += found.trials;
                for (var node : path(found.last).reversed()) {
                    if (node.stroke != null) {
                        route.add(node.stroke);
                    }
                }
                if (!found.reached) {
                    return new Result(false, route, tried);
                }
                if (leg == turns.size() - 1) {
                    break;
                }
                var turn = new Turn(end.yaw());
                from = found.last.state.copy();
                turn.play(from, worlds.get());
                route.add(turn);
            }
        }
        return new Result(true, route, tried);
    }

    // last came to rest at the leg's end, or is the best foothold when the trials or the time ran out.
    private record Found(Node last, boolean reached, int trials) {
    }

    private Found leg(PotPhysicsState from,
                      Random random,
                      ThreadLocal<CollisionWorld> worlds,
                      ExecutorService pool,
                      int limit,
                      long begin) throws Exception {
        archive.clear();
        frontier.clear();
        var best = new Node(from, null, null, 0);
        int tried = 0;
        save(best, tried);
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
                    if (staysAtGoal(rested.state, worlds.get())) {
                        return new Found(rested, true, tried);
                    }
                }
                if (node.state.load > 0
                        && (best.state.load == 0 || distance(Cell.of(node.state)) < distance(Cell.of(best.state)))) {
                    best = node;
                }
            }
        }
        return new Found(best, false, tried);
    }

    private static List<Node> path(Node last) {
        var path = new ArrayList<Node>();
        for (Node node = last; node != null; node = node.parent) {
            path.add(node);
        }
        return path;
    }

    private void report(Found found, int leg) {
        var last = found.last;
        boolean reached = found.reached;
        int tried = found.trials;
        var path = path(last);
        var from = path.getLast().state;
        int previous = 0, most = 0;
        String hardest = "";
        System.out.printf("Leg %d to (%d, %d, %d). Trials between first visits to route cells (x, z, height), ending at rest for a finished leg:%n",
                          leg + 1,
                          goal[0],
                          goal[2],
                          goal[1]);
        for (var node : path.reversed()) {
            var s = node.state;
            double span = hypot(hypot(s.x() - from.x(), s.z() - from.z()), s.v - from.v);
            if (node != last && span < 5) {
                continue;
            }
            if (!reached && span < .5) {
                continue;
            }
            int first = node == last && reached ? tried : archive.get(Cell.of(s)).first;
            if (first <= previous) {
                continue;
            }
            String stretch = String.format(Locale.ROOT,
                                           "(%6.2f, %5.2f, %5.2f) -> (%6.2f, %5.2f, %5.2f) %7d",
                                           from.x(),
                                           from.z(),
                                           from.v - ground,
                                           s.x(),
                                           s.z(),
                                           s.v - ground,
                                           first - previous);
            System.out.printf("  %s%n", stretch);
            if (first - previous > most) {
                most = first - previous;
                hardest = stretch;
            }
            previous = first;
            from = s;
        }
        if (most > 0) {
            System.out.println("Most trials: " + hardest);
        }
        if (!reached) {
            System.out.printf("%d trials since the last milestone%n", tried - previous);
            var highest = archive.keySet()
                                 .stream()
                                 .filter(c -> !c.airborne)
                                 .mapToInt(Cell::y)
                                 .max();
            highest.ifPresent(y -> {
                var columns = archive.keySet()
                                     .stream()
                                     .filter(c -> !c.airborne && c.y == y)
                                     .toList();
                System.out.printf("Highest supported cells at height %d, x from %d to %d, z from %d to %d%n",
                                  y - ground,
                                  columns.stream()
                                         .mapToInt(Cell::x)
                                         .min()
                                         .orElse(0),
                                  columns.stream()
                                         .mapToInt(Cell::x)
                                         .max()
                                         .orElse(0),
                                  columns.stream()
                                         .mapToInt(Cell::z)
                                         .min()
                                         .orElse(0),
                                  columns.stream()
                                         .mapToInt(Cell::z)
                                         .max()
                                         .orElse(0));
            });
        }
        System.out.printf(Locale.ROOT,
                          "%s at (%.2f, %.2f, %.2f) after %d trials%n",
                          reached ? "Reached the leg's end" : "Leg's end not reached. Best foothold",
                          last.state.x(),
                          last.state.z(),
                          last.state.v - ground,
                          tried);
    }

    void prove(List<Move> route, Path file, CollisionWorld terrain) throws IOException {
        var lines = new ArrayList<String>();
        lines.add(recorded(route)
                ? "# A player's climb: mouse <countsRight> <countsUp> <shares> <substeps> (320 substeps/s, a share each), or yaw <the plane's yaw>"
                : "# countsRight countsUp movingTicks idleTicks (20 ticks/s, counts spread evenly), or turn <the plane's yaw>");
        route.forEach(move -> lines.add(line(move)));
        Files.write(file, lines);
        if (!replay(file, terrain, null)) {
            throw new IllegalStateException("Replay missed a turn or the goal: " + file);
        }
        System.out.println("Replay passed: " + file);
    }

    static String line(Move move) {
        return switch (move) {
            case Stroke m -> m.u + " " + m.v + " " + m.moving + " " + m.hold;
            case Turn turn -> "turn " + turn.yaw;
            case Mouse m -> "mouse " + number(m.u) + " " + number(m.v) + " " + m.shares + " " + m.substeps;
            case Yaw yaw -> "yaw " + number(yaw.degrees);
        };
    }

    private static String number(double value) {
        return value == (int) value ? Integer.toString((int) value) : Double.toString(value);
    }

    static boolean recorded(List<Move> route) {
        return route.stream()
                    .anyMatch(move -> move instanceof Mouse || move instanceof Yaw);
    }

    private static final class RouteDuration {
        private double yaw;
        private long substeps;

        RouteDuration(double yaw) {
            this.yaw = yaw;
        }

        void add(Move move) {
            switch (move) {
                case Turn turn -> {
                    substeps += (long) turn.ticks(yaw) * HammerPhysics.STEPS;
                    yaw = turn.yaw();
                }
                case Stroke stroke -> substeps += ((long) stroke.moving() + stroke.hold()) * HammerPhysics.STEPS;
                case Mouse mouse -> substeps += mouse.substeps();
                case Yaw turned -> yaw = turned.degrees();
            }
        }
    }

    static @Nullable List<Move> loadRoute(Path file) throws IOException {
        return loadRoute(file, 0);
    }

    private static @Nullable List<Move> loadRoute(Path file, double yaw) throws IOException {
        if (Files.size(file) > MAX_ROUTE_BYTES) {
            return null;
        }
        var moves = new ArrayList<Move>();
        var duration = new RouteDuration(yaw);
        try (var reader = Files.newBufferedReader(file)) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                var move = Move.parse(line);
                if (move == null) {
                    return null;
                }
                duration.add(move);
                if (duration.substeps > MAX_ROUTE_SUBSTEPS) {
                    return null;
                }
                moves.add(move);
            }
        } catch (CharacterCodingException invalid) {
            return null;
        }
        return moves.isEmpty() ? null : moves;
    }

    // A player's climb may turn anywhere and any number of times: only where it ends is checked.
    boolean replay(Path file, CollisionWorld terrain, Consumer<PotPhysicsState> sample) throws IOException {
        var s = start.get();
        var moves = loadRoute(file, s.plane.yawDeg());
        if (moves == null) {
            return false;
        }
        int[] substeps = {0};
        Consumer<PotPhysicsState> everySubstep = stepped -> {
            if (++substeps[0] % (HammerPhysics.STEPS / 2) == 0 && sample != null) {
                sample.accept(stepped);
            }
        };
        if (recorded(moves)) {
            for (var move : moves) {
                move.play(s, terrain, everySubstep);
            }
            return forPlayer().staysAtGoal(s, terrain);
        }
        var ends = turns.iterator();
        var end = ends.next();
        for (var move : moves) {
            if (move instanceof Turn turn) {
                goal = new int[]{end.x(), end.y(), end.z()};
                if (!ends.hasNext() || turn.yaw() != end.yaw() || !staysAtGoal(s, terrain)) {
                    return false;
                }
                end = ends.next();
            }
            move.play(s, terrain, everySubstep);
        }
        goal = new int[]{end.x(), end.y(), end.z()};
        return !ends.hasNext() && staysAtGoal(s, terrain);
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(System.getProperty("stage.root", "."));
        var stage = Stage.parse(Files.readAllLines(root.resolve(args[0])));
        long seed = args.length > 1 ? Long.parseLong(args[1]) : 1;
        int limit = args.length > 2 ? Integer.parseInt(args[2]) : DEFAULT_TRIALS;
        int first = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        solve(stage, StageTerrain.of(stage), seed, limit, first, root.resolve("build/climb.txt"));
    }

    static StageClimber forStage(Stage stage, StageTerrain terrain, long seed, int first) {
        Supplier<PotPhysicsState> start = terrain::start;
        if (first > 0) {
            // As if the pot had come to rest in the middle of that turn's block and turned.
            var turn = stage.turns()
                            .get(first - 1);
            start = () -> new PotPhysicsState(turn.x() + .5, Stage.GROUND + turn.y(), turn.z() + .5, turn.yaw());
            System.out.printf("From turn %d, at rest at (%d, %d, %d)%n", first, turn.x(), turn.z(), turn.y());
        }
        var goal = stage.goal();
        var turns = stage.turns();
        return new StageClimber(start,
                                turns.subList(first, turns.size()),
                                new int[]{goal.x(), goal.y(), Stage.LANE / 2},
                                Stage.GROUND,
                                seed);
    }

    static void solve(Stage stage, StageTerrain terrain, long seed, int limit, int first, Path file) throws Exception {
        System.out.printf("Seed %d, up to %d trials a leg and %d s in all%n", seed, limit, SECONDS);
        var climber = forStage(stage, terrain, seed, first);
        long begin = System.nanoTime();
        var result = climber.search(terrain::again,
                                    min(16,
                                        Runtime.getRuntime()
                                               .availableProcessors()),
                                    limit);
        var duration = new RouteDuration(climber.start.get().plane.yawDeg());
        result.route.forEach(duration::add);
        System.out.printf(Locale.ROOT,
                          "Search %.2f s, play %.2f s, %d strokes%n",
                          (System.nanoTime() - begin) * 1e-9,
                          duration.substeps * HammerPhysics.STEP_DT,
                          result.route.stream()
                                      .filter(m -> m instanceof Stroke stroke && stroke.moving > 0)
                                      .count());
        if (!result.reached) {
            Files.deleteIfExists(file);
            throw new IllegalStateException("No route found within the search budget");
        }
        climber.prove(result.route, file, terrain);
    }
}
