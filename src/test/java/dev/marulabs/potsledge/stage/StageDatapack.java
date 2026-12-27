package dev.marulabs.potsledge.stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static dev.marulabs.potsledge.stage.Stage.GROUND;
import static dev.marulabs.potsledge.stage.Stage.LANE;

// The datapack that puts a Stage into a flat world and compares the world with the drawing.
final class StageDatapack {
    private static final int FILL_LIMIT = 32768;

    private StageDatapack() {
    }

    // The commands that put the course into the world: a fill for each run of a block along a row.
    static List<String> fills(Stage stage) {
        var fills = new ArrayList<String>();
        for (var view : stage.views()) {
            for (int r = 0; r < view.rows()
                                    .size(); r++) {
                String row = view.rows()
                                 .get(r)
                        + ".";
                for (int c = 0, from = 0; c < row.length(); c++) {
                    if (row.charAt(c) == row.charAt(from)) {
                        continue;
                    }
                    String block = stage.legend()
                                        .get(row.charAt(from));
                    int[] b = view.box(from, c - 1);
                    if (block != null) {
                        fill(fills, b[0], GROUND + view.y() + r, b[1], b[2], GROUND + view.y() + r, b[3], block);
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

    // The datapack's functions by name. build is the one to call, and join runs every tick.
    static Map<String, String> functions(Stage stage) {
        int[] b = stage.bounds();
        var place = new ArrayList<String>();
        // shortcut: what a view dug below the ground stays dug after the view is gone; refill the flat-world layers under the previous build's bounds once demo/stage.txt has a view with y < 0.
        fill(place, b[0], Math.max(b[1], GROUND), b[2], b[3], b[4], b[5], "air");
        // Twice, so that whatever hangs from a block placed after it is there the second time.
        place.addAll(fills(stage));
        place.addAll(fills(stage));
        // Only inside the course: a pot or a dropped item anywhere else is not this function's to remove.
        String inside = "x=%d,y=%d,z=%d,dx=%d,dy=%d,dz=%d".formatted(b[0],
                                                                     b[1],
                                                                     b[2],
                                                                     b[3] - b[0],
                                                                     b[4] - b[1],
                                                                     b[5] - b[2]);
        place.add("kill @e[type=item," + inside + "]");
        place.add("kill @e[type=potsledge:pot," + inside + "]");
        place.add("summon potsledge:pot %s %d %s {PlaneYaw:0f}".formatted(stage.start()
                                                                               .x()
                + .5,
                                                                          GROUND + stage.start()
                                                                                        .y(),
                                                                          LANE * .5));
        place.add("tellraw @a \"The course is built.\"");
        // On the flat ground south of the lane, where the camera stands, looking north at the pot.
        String spawn = "%d %d %d 180".formatted(stage.start()
                                                     .x(),
                                                GROUND,
                                                LANE + 5);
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
    static String check(Stage stage, UnaryOperator<String> spelled) {
        var drawn = stage.blocks();
        var cells = new LinkedHashSet<List<Integer>>();
        for (var view : stage.views()) {
            if (view.across1() - view.across0() != LANE - 1) {
                continue;
            }
            for (int r = 0; r < view.rows()
                                    .size(); r++) {
                for (int c = 0; c < view.width(); c++) {
                    int[] b = view.box(c, c);
                    var cell = List.of((b[0] + b[2]) / 2, view.y() + r, (b[1] + b[3]) / 2);
                    // Below the ground an empty place of a view is the ground itself.
                    if (view.y() + r >= 0 || drawn.containsKey(cell)) {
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
        var stage = Stage.parse(Files.readAllLines(root.resolve(args[0])));
        var terrain = StageTerrain.of(stage);
        Path pack = root.resolve(args[1]), functions = pack.resolve("data/stage/function");
        Files.createDirectories(functions);
        Files.writeString(pack.resolve("pack.mcmeta"),
                          "{\"pack\": {\"pack_format\": 48, \"description\": \"Pot & Sledge demo course\"}}\n");
        for (var function : functions(stage).entrySet()) {
            Files.writeString(functions.resolve(function.getKey() + ".mcfunction"), function.getValue());
        }
        Files.writeString(functions.resolve("check.mcfunction"), check(stage, terrain::spelled));
        Path tick = pack.resolve("data/minecraft/tags/function/tick.json");
        Files.createDirectories(tick.getParent());
        Files.writeString(tick, "{\"values\": [\"stage:join\"]}\n");
        int[] b = stage.bounds();
        System.out.printf("%d fills from x %d..%d, y %d..%d into %s%n",
                          fills(stage).size(),
                          b[0],
                          b[3],
                          b[1],
                          b[4],
                          pack.toAbsolutePath());
    }
}
