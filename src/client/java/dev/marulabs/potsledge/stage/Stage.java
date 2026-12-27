package dev.marulabs.potsledge.stage;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// The demo course of demo/stage.txt, which explains the format: side views drawn in characters.
public record Stage(Map<Character, String> legend, List<View> views, Point start, Point goal, List<Turn> turns) {
    // The first row of air above a default flat world, and how many blocks deep the lane the pot climbs in is.
    public static final int GROUND = -60, LANE = 3;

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

    // A block as the legend spells it.
    public static BlockState state(String block) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), block, false)
                                   .blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException(block + ": " + e.getMessage(), e);
        }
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
}
