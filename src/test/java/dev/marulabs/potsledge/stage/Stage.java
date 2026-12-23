package dev.marulabs.potsledge.stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

// The demo course of demo/stage.txt, which explains the format: side views drawn in characters.
public record Stage(Map<Character, String> legend, List<View> views, Point start, Point goal, List<Turn> turns) {
    // The first row of air above a default flat world, and how many blocks deep the lane the pot climbs in is.
    public static final int GROUND = -60, LANE = 3;
    private static final int FILL_LIMIT = 32768;

    // rows run from the bottom up. The bottom-left block is at the world's x and y blocks above the ground, and
    // each character fills the blocks from z0 to z1: the lane is 0 to LANE - 1, north of it is below 0. In a
    // view that looks east, x and z change places: a row runs south from z, and a character fills x0 to x1.
    public record View(boolean east, int along, int y, int across0, int across1, List<String> rows) {
        // {x0, z0, x1, z1} of a row's columns from one to another.
        int[] box(int from, int to) {
            return east ? new int[]{across0, along + from, across1, along + to}
                    : new int[]{along + from, across0, along + to, across1};
        }

        int width() {
            return rows.stream()
                       .mapToInt(String::length)
                       .max()
                       .orElse(0);
        }
    }

    // The block column the pot comes to rest in, y blocks above the ground, and the yaw its plane takes there.
    public record Turn(int x, int y, int z, int yaw) {
    }

    public record Point(int x, int y) {
    }

    public static Stage parse(List<String> lines) {
        var legend = new LinkedHashMap<Character, String>();
        var views = new ArrayList<View>();
        var turns = new ArrayList<Turn>();
        Point start = null, goal = null;
        List<String> rows = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i)
                               .stripTrailing();
            if (line.isEmpty() || line.startsWith(";")) {
                continue;
            }
            try {
                String[] word = line.trim()
                                    .split("\\s+", -1);
                if (line.startsWith("|")) {
                    if (rows == null) {
                        throw new IllegalArgumentException("a row before its view");
                    }
                    String row = line.substring(1, line.lastIndexOf('|'));
                    for (int column = 0; column < row.length(); column++) {
                        char c = row.charAt(column);
                        if (c != '.' && c != ' ' && !legend.containsKey(c)) {
                            throw new IllegalArgumentException("no block for '" + c + "'");
                        }
                    }
                    // The file reads top down.
                    rows.addFirst(row);
                } else if (word[0].equals("@") || word[0].equals("@z")) {
                    rows = new ArrayList<>();
                    boolean lane = word.length == 3;
                    int a0 = lane ? 0 : Integer.parseInt(word[3]), a1 = lane ? LANE - 1 : Integer.parseInt(word[4]);
                    views.add(new View(word[0].equals("@z"),
                                       Integer.parseInt(word[1]),
                                       Integer.parseInt(word[2]),
                                       Math.min(a0, a1),
                                       Math.max(a0, a1),
                                       rows));
                } else if (word[0].equals("turn")) {
                    turns.add(new Turn(Integer.parseInt(word[1]),
                                       Integer.parseInt(word[2]),
                                       Integer.parseInt(word[3]),
                                       Integer.parseInt(word[4])));
                } else if (word[0].equals("start")) {
                    start = new Point(Integer.parseInt(word[1]), Integer.parseInt(word[2]));
                } else if (word[0].equals("goal")) {
                    goal = new Point(Integer.parseInt(word[1]), Integer.parseInt(word[2]));
                } else if (word[0].length() == 1 && word.length == 2 && !"|@;. ".contains(word[0])) {
                    legend.put(word[0].charAt(0), word[1]);
                } else {
                    throw new IllegalArgumentException("not a block, a view or a row");
                }
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("line " + (i + 1) + ": " + e.getMessage() + ": " + line, e);
            }
        }
        if (start == null || goal == null) {
            throw new IllegalArgumentException("start and goal are both needed");
        }
        return new Stage(legend, views, start, goal, turns);
    }

    // The blocks by {x, y, z}, y above the ground, as they stand once every view has been placed over the ones
    // before it. Air that a view draws stays in: below the ground it is a hole.
    public Map<List<Integer>, String> blocks() {
        var blocks = new HashMap<List<Integer>, String>();
        for (var view : views) {
            for (int r = 0; r < view.rows.size(); r++) {
                String row = view.rows.get(r);
                for (int c = 0; c < row.length(); c++) {
                    String block = legend.get(row.charAt(c));
                    if (block == null) {
                        continue;
                    }
                    int[] b = view.box(c, c);
                    for (int x = b[0]; x <= b[2]; x++) {
                        for (int z = b[1]; z <= b[3]; z++) {
                            blocks.put(List.of(x, view.y + r, z), block);
                        }
                    }
                }
            }
        }
        return blocks;
    }

    // The commands that put the course into the world: a fill for each run of a block along a row.
    public List<String> fills() {
        var fills = new ArrayList<String>();
        for (var view : views) {
            for (int r = 0; r < view.rows.size(); r++) {
                String row = view.rows.get(r) + ".";
                for (int c = 0, from = 0; c < row.length(); c++) {
                    if (row.charAt(c) == row.charAt(from)) {
                        continue;
                    }
                    String block = legend.get(row.charAt(from));
                    int[] b = view.box(from, c - 1);
                    if (block != null) {
                        fill(fills, b[0], GROUND + view.y + r, b[1], b[2], GROUND + view.y + r, b[3], block);
                    }
                    from = c;
                }
            }
        }
        return fills;
    }

    // The game refuses a fill of more than FILL_LIMIT blocks, so a larger box goes in as the halves of its
    // longest side.
    private static void fill(List<String> fills, int x0, int y0, int z0, int x1, int y1, int z1, String block) {
        int dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        if (dx < 0 || dy < 0 || dz < 0) {
            return;
        }
        if ((dx + 1L) * (dy + 1) * (dz + 1) <= FILL_LIMIT) {
            fills.add("fill %d %d %d %d %d %d %s".formatted(x0, y0, z0, x1, y1, z1, block));
        } else if (dx >= dy && dx >= dz) {
            fill(fills, x0, y0, z0, x0 + dx / 2, y1, z1, block);
            fill(fills, x0 + dx / 2 + 1, y0, z0, x1, y1, z1, block);
        } else if (dy >= dz) {
            fill(fills, x0, y0, z0, x1, y0 + dy / 2, z1, block);
            fill(fills, x0, y0 + dy / 2 + 1, z0, x1, y1, z1, block);
        } else {
            fill(fills, x0, y0, z0, x1, y1, z0 + dz / 2, block);
            fill(fills, x0, y0, z0 + dz / 2 + 1, x1, y1, z1, block);
        }
    }

    // {x0, y0, z0, x1, y1, z1} around every view, in the world's coordinates.
    public int[] bounds() {
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (var view : views) {
            int[] box = view.box(0, view.width() - 1);
            int[] low = {box[0], GROUND + view.y, box[1]},
                    high = {box[2], GROUND + view.y + view.rows.size() - 1, box[3]};
            for (int i = 0; i < 3; i++) {
                b[i] = Math.min(b[i], low[i]);
                b[i + 3] = Math.max(b[i + 3], high[i]);
            }
        }
        return b;
    }

    // The datapack's functions by name. build is the one to call, and join runs every tick.
    public Map<String, String> functions() {
        int[] b = bounds();
        var place = new ArrayList<String>();
        // shortcut: what a view dug below the ground stays dug after the view is gone; refill the flat-world layers under the previous build's bounds once demo/stage.txt has a view with y < 0.
        fill(place, b[0], Math.max(b[1], GROUND), b[2], b[3], b[4], b[5], "air");
        // Twice, so that whatever hangs from a block placed after it is there the second time.
        place.addAll(fills());
        place.addAll(fills());
        // Only inside the course: a pot or a dropped item anywhere else is not this function's to remove.
        String inside = "x=%d,y=%d,z=%d,dx=%d,dy=%d,dz=%d".formatted(b[0],
                                                                     b[1],
                                                                     b[2],
                                                                     b[3] - b[0],
                                                                     b[4] - b[1],
                                                                     b[5] - b[2]);
        place.add("kill @e[type=item," + inside + "]");
        place.add("kill @e[type=potsledge:pot," + inside + "]");
        place.add("summon potsledge:pot %s %d %s {PlaneYaw:0f}".formatted(start.x() + .5,
                                                                          GROUND + start.y(),
                                                                          LANE * .5));
        place.add("tellraw @a \"The course is built.\"");
        // On the flat ground south of the lane, where the camera stands, looking north at the pot.
        String spawn = "%d %d %d 180".formatted(start.x(), GROUND, LANE + 5);
        var build = List.of("gamerule doDaylightCycle false",
                            "gamerule doWeatherCycle false",
                            "gamerule doMobSpawning false",
                            "gamerule spawnRadius 0",
                            "time set 4000",
                            "weather clear",
                            "setworldspawn " + spawn,
                            "forceload add %d %d %d %d".formatted(b[0], b[2], b[3], b[5]),
                            // Blocks cannot go into the chunks this just asked for until they are loaded.
                            "schedule function stage:place 2s");
        // A first spawn ignores the angle of the world's spawn point, so each player is turned north once.
        var join = List.of("tp @a[tag=!stage] " + spawn + " 0", "tag @a[tag=!stage] add stage");
        return Map.of("build",
                      String.join("\n", build) + "\n",
                      "place",
                      String.join("\n", place) + "\n",
                      "join",
                      String.join("\n", join) + "\n");
    }

    // The function that names every block that is not the drawing's in the middle row of each lane, which is a
    // view LANE blocks deep and the only row a pot in it touches. An empty place that has a block is named too:
    // such a block is not what StageTerrain measured. spelled gives a block with all its properties, so that
    // one which took another shape from its neighbours is caught as well.
    public String check(UnaryOperator<String> spelled) {
        var drawn = blocks();
        var cells = new LinkedHashSet<List<Integer>>();
        for (var view : views) {
            if (view.across1 - view.across0 != LANE - 1) {
                continue;
            }
            for (int r = 0; r < view.rows.size(); r++) {
                for (int c = 0; c < view.width(); c++) {
                    int[] b = view.box(c, c);
                    var cell = List.of((b[0] + b[2]) / 2, view.y + r, (b[1] + b[3]) / 2);
                    // Below the ground an empty place of a view is the ground itself.
                    if (view.y + r >= 0 || drawn.containsKey(cell)) {
                        cells.add(cell);
                    }
                }
            }
        }
        var check = new StringBuilder();
        for (var at : cells) {
            check.append("execute unless block %d %d %d %s run say the course differs from its drawing at %d %d %d\n".formatted(at.get(0),
                                                                                                                                GROUND + at.get(1),
                                                                                                                                at.get(2),
                                                                                                                                spelled.apply(drawn.getOrDefault(at,
                                                                                                                                                                 "minecraft:air")),
                                                                                                                                at.get(0),
                                                                                                                                at.get(1),
                                                                                                                                at.get(2)));
        }
        return check + "tellraw @a \"The course was checked against its drawing.\"\n";
    }

    // Writes the datapack: the drawing and the datapack's folder, both from the project's folder.
    public static void main(String[] args) throws IOException {
        // The game's registries open a log file wherever they start, so Gradle starts this away from the project.
        Path root = Path.of(System.getProperty("stage.root", "."));
        var stage = parse(Files.readAllLines(root.resolve(args[0])));
        var terrain = StageTerrain.of(stage);
        Path pack = root.resolve(args[1]), functions = pack.resolve("data/stage/function");
        Files.createDirectories(functions);
        Files.writeString(pack.resolve("pack.mcmeta"),
                          "{\"pack\": {\"pack_format\": 48, \"description\": \"Pot & Sledge demo course\"}}\n");
        for (var function : stage.functions()
                                 .entrySet()) {
            Files.writeString(functions.resolve(function.getKey() + ".mcfunction"), function.getValue());
        }
        Files.writeString(functions.resolve("check.mcfunction"), stage.check(terrain::spelled));
        Path tick = pack.resolve("data/minecraft/tags/function/tick.json");
        Files.createDirectories(tick.getParent());
        Files.writeString(tick, "{\"values\": [\"stage:join\"]}\n");
        int[] b = stage.bounds();
        System.out.printf("%d fills from x %d..%d, y %d..%d into %s%n",
                          stage.fills()
                               .size(),
                          b[0],
                          b[3],
                          b[1],
                          b[4],
                          pack.toAbsolutePath());
    }
}
