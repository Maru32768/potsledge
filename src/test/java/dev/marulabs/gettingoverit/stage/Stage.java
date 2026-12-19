package dev.marulabs.gettingoverit.stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// The demo course of demo/stage.txt, which explains the format: side views drawn in characters.
public record Stage(Map<Character, String> legend, List<View> views, int[] start, int[] goal) {
    // The first row of air above a default flat world, and how many blocks deep the lane the pot climbs in is.
    public static final int GROUND = -60, LANE = 3;
    private static final int FILL_LIMIT = 32768;

    // rows run from the bottom up. The bottom-left block is x east of the course's west end and y above the
    // ground, and each character fills the blocks from z0 to z1: the lane is 0 to LANE - 1, north of it is below 0.
    public record View(int x, int y, int z0, int z1, List<String> rows) {}

    public static Stage parse(List<String> lines) {
        var legend = new LinkedHashMap<Character, String>();
        var views = new ArrayList<View>();
        int[] start = null, goal = null;
        List<String> rows = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).stripTrailing();
            if (line.isEmpty() || line.startsWith(";")) continue;
            try {
                String[] word = line.trim().split("\\s+");
                if (line.startsWith("|")) {
                    if (rows == null) throw new IllegalArgumentException("a row before its view");
                    String row = line.substring(1, line.lastIndexOf('|'));
                    for (char c : row.toCharArray())
                        if (c != '.' && c != ' ' && !legend.containsKey(c)) throw new IllegalArgumentException("no block for '" + c + "'");
                    // The file reads top down.
                    rows.addFirst(row);
                } else if (word[0].equals("@")) {
                    rows = new ArrayList<>();
                    boolean lane = word.length == 3;
                    views.add(new View(Integer.parseInt(word[1]), Integer.parseInt(word[2]),
                            lane ? 0 : Integer.parseInt(word[3]), lane ? LANE - 1 : Integer.parseInt(word[4]), rows));
                } else if (word[0].equals("start")) start = new int[] {Integer.parseInt(word[1]), Integer.parseInt(word[2])};
                else if (word[0].equals("goal")) goal = new int[] {Integer.parseInt(word[1]), Integer.parseInt(word[2])};
                else if (word[0].length() == 1 && word.length == 2 && !"|@;. ".contains(word[0])) legend.put(word[0].charAt(0), word[1]);
                else throw new IllegalArgumentException("not a block, a view or a row");
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("line " + (i + 1) + ": " + e.getMessage() + ": " + line, e);
            }
        }
        if (start == null || goal == null) throw new IllegalArgumentException("start and goal are both needed");
        return new Stage(legend, views, start, goal);
    }

    // The blocks by {x, y} in the lane's middle row, the only one a pot standing there touches, as they stand
    // once every view has been placed over the ones before it.
    public Map<List<Integer>, String> lane() {
        var blocks = new LinkedHashMap<List<Integer>, String>();
        for (var view : views) {
            if (view.z0 > LANE / 2 || view.z1 < LANE / 2) continue;
            for (int r = 0; r < view.rows.size(); r++) {
                String row = view.rows.get(r);
                for (int c = 0; c < row.length(); c++)
                    if (legend.containsKey(row.charAt(c))) blocks.put(List.of(view.x + c, view.y + r), legend.get(row.charAt(c)));
            }
        }
        blocks.values().removeIf(block -> block.equals("minecraft:air"));
        return blocks;
    }

    // The commands that put the course into the world: one fill for each run of a block along a row.
    public List<String> fills() {
        var fills = new ArrayList<String>();
        for (var view : views) {
            for (int r = 0; r < view.rows.size(); r++) {
                String row = view.rows.get(r) + ".";
                for (int c = 0, from = 0; c < row.length(); c++) {
                    if (row.charAt(c) == row.charAt(from)) continue;
                    String block = legend.get(row.charAt(from));
                    if (block != null) fills.add("fill %d %d %d %d %d %d %s".formatted(view.x + from, GROUND + view.y + r,
                            view.z0, view.x + c - 1, GROUND + view.y + r, view.z1, block));
                    from = c;
                }
            }
        }
        return fills;
    }

    // {x0, y0, z0, x1, y1, z1} around every view, in the world's coordinates.
    public int[] bounds() {
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (var view : views) {
            int width = view.rows.stream().mapToInt(String::length).max().orElse(0);
            int[] low = {view.x, GROUND + view.y, view.z0}, high = {view.x + width - 1, GROUND + view.y + view.rows.size() - 1, view.z1};
            for (int i = 0; i < 3; i++) {
                b[i] = Math.min(b[i], low[i]);
                b[i + 3] = Math.max(b[i + 3], high[i]);
            }
        }
        return b;
    }

    // The datapack's functions that need no knowledge of the game's blocks, by name. build is the one to call.
    public Map<String, String> functions() {
        int[] b = bounds();
        var place = new ArrayList<String>();
        // shortcut: what a view dug below the ground stays dug after the view is gone; fill it back by hand.
        int floor = Math.max(b[1], GROUND), slice = Math.max(1, FILL_LIMIT / ((b[4] - floor + 1) * (b[5] - b[2] + 1)));
        for (int x = b[0]; x <= b[3]; x += slice)
            place.add("fill %d %d %d %d %d %d air".formatted(x, floor, b[2], Math.min(x + slice - 1, b[3]), b[4], b[5]));
        // Twice, so that whatever hangs from a block placed after it is there the second time.
        place.addAll(fills());
        place.addAll(fills());
        place.add("kill @e[type=item]");
        place.add("kill @e[type=getting-over-it-with-minecraft:pot]");
        place.add("summon getting-over-it-with-minecraft:pot %s %d %s {PlaneYaw:0f}".formatted(start[0] + .5, GROUND + start[1], LANE * .5));
        place.add("tellraw @a \"The course is built.\"");
        var build = List.of(
                "gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false",
                "gamerule spawnRadius 0",
                "time set 4000", "weather clear",
                // The camera stands south of the lane, so the player starts there looking north at the pot.
                "setworldspawn %d %d %d 180".formatted(start[0], GROUND + start[1], LANE + 5),
                "forceload add %d %d %d %d".formatted(b[0], b[2], b[3], b[5]),
                // Blocks cannot go into the chunks this just asked for until they are loaded.
                "schedule function stage:place 2s");
        // A first spawn ignores the angle of the world's spawn point, so the tick turns each player north once.
        String spawn = "%s %d %s 180 0".formatted(start[0] + .5, GROUND + start[1], LANE + 5.5);
        var join = List.of("tp @a[tag=!stage] " + spawn, "tag @a[tag=!stage] add stage");
        return Map.of("build", String.join("\n", build) + "\n", "place", String.join("\n", place) + "\n",
                "join", String.join("\n", join) + "\n");
    }

    // Writes the datapack: demo/stage.txt and the datapack's folder are the usual arguments.
    public static void main(String[] args) throws IOException {
        var stage = parse(Files.readAllLines(Path.of(args[0])));
        var terrain = StageTerrain.of(stage);
        Path pack = Path.of(args[1]), functions = pack.resolve("data/stage/function");
        Files.createDirectories(functions);
        Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\": {\"pack_format\": 48, \"description\": \"Pot & Sledge demo course\"}}\n");
        for (var function : stage.functions().entrySet())
            Files.writeString(functions.resolve(function.getKey() + ".mcfunction"), function.getValue());
        Path tick = pack.resolve("data/minecraft/tags/function/tick.json");
        Files.createDirectories(tick.getParent());
        Files.writeString(tick, "{\"values\": [\"stage:join\"]}\n");
        // A block that took another shape from its neighbours is not the one StageTerrain measured.
        var check = new StringBuilder();
        stage.lane().forEach((at, block) -> check.append("execute unless block %d %d %d %s run say the course differs from its drawing at %d %d\n"
                .formatted(at.get(0), GROUND + at.get(1), LANE / 2, terrain.spelled(block), at.get(0), at.get(1))));
        Files.writeString(functions.resolve("check.mcfunction"), check + "tellraw @a \"The course was checked against its drawing.\"\n");
        int[] b = stage.bounds();
        System.out.printf("%d fills from x %d..%d, y %d..%d into %s%n", stage.fills().size(), b[0], b[3], b[1], b[4], pack.toAbsolutePath());
    }
}
