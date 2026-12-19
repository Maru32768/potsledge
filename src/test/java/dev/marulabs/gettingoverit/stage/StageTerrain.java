package dev.marulabs.gettingoverit.stage;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.marulabs.gettingoverit.physics.CollisionWorld;
import dev.marulabs.gettingoverit.physics.PhysicsParams;
import dev.marulabs.gettingoverit.physics.PlaneBasis;
import dev.marulabs.gettingoverit.physics.PotPhysicsState;
import dev.marulabs.gettingoverit.physics.Surface;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

// What the physics is given for the pot a Stage's datapack summons, as LevelCollisionAdapter gives it to the
// client: u is measured from where that pot starts and v is the world's height, so a state from start() runs
// in the very numbers the game uses. The boxes are the game's own collision shapes, cut by the same plane and
// given the friction the adapter picks. Two kinds of block do not keep the shape measured here: one that takes
// it from its neighbours (a fence, a wall, a pane) keeps that of the state the legend spells out, and one that
// takes it from whoever touches it (scaffolding, powder snow) is measured with nobody there.
public final class StageTerrain implements CollisionWorld {
    private static final String[] FLAT_WORLD = {"minecraft:grass_block", "minecraft:dirt", "minecraft:dirt", "minecraft:bedrock"};
    private static final PlaneBasis EAST = new PlaneBasis(0);
    private static final double HALF = PotPhysicsState.WIDTH * .5, MIDDLE = Stage.LANE * .5;
    private static final int REACH = (int) Math.ceil(4.1 + HALF + 1);

    private final Map<List<Integer>, String> lane;
    private final int[] start;
    private final Map<String, BlockState> states = new HashMap<>();
    private final Map<List<Integer>, List<Box>> cells = new HashMap<>();
    private int windowX = Integer.MIN_VALUE, windowY;
    private List<Box> window;

    private StageTerrain(Stage stage) {
        lane = stage.lane();
        start = stage.start();
    }

    // Fails on a legend block the game does not know.
    public static StageTerrain of(Stage stage) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var terrain = new StageTerrain(stage);
        for (String block : FLAT_WORLD) terrain.state(block);
        stage.legend().values().forEach(terrain::state);
        return terrain;
    }

    // The state the client makes for the summoned pot before anyone has moved it.
    public PotPhysicsState start() {
        return new PotPhysicsState(start[0] + .5, Stage.GROUND + start[1], MIDDLE, 0);
    }

    private BlockState state(String block) {
        return states.computeIfAbsent(block, b -> {
            try {
                return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), b, false).blockState();
            } catch (CommandSyntaxException e) {
                throw new IllegalArgumentException(b + ": " + e.getMessage(), e);
            }
        });
    }

    // The block with every property spelled out, so that a comparison in the game leaves none open.
    public String spelled(String block) { return BlockStateParser.serialize(state(block)); }

    // Every box within the reach LevelCollisionAdapter looks through, and a block more, for a state that
    // start() made.
    @Override public List<Box> slice(PotPhysicsState state) {
        int x = (int) Math.floor(state.x() + state.shoulderU()), y = (int) Math.floor(state.v + PotPhysicsState.SHOULDER);
        if (x != windowX || y != windowY) {
            window = new ArrayList<>();
            // Rows from the bottom, each from the west: the order the adapter walks the blocks in.
            for (int cy = y - REACH; cy <= y + REACH; cy++)
                for (int cx = x - REACH; cx <= x + REACH; cx++) window.addAll(boxes(cx, cy));
            windowX = x;
            windowY = y;
        }
        return window;
    }

    // The boxes of the lane's block at the world's x and y.
    private List<Box> boxes(int x, int y) {
        return cells.computeIfAbsent(List.of(x, y), cell -> {
            int above = y - Stage.GROUND;
            String name = lane.get(List.of(x, above));
            if (name == null && above < 0 && above >= -FLAT_WORLD.length) name = FLAT_WORLD[-1 - above];
            if (name == null) return List.of();
            var block = state(name);
            var params = PhysicsParams.DEFAULT;
            // As LevelCollisionAdapter picks it.
            var surface = Surface.DEFAULTS.get(BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString());
            if (surface == null) surface = block.getBlock().getFriction() >= .95f
                    ? Surface.DEFAULTS.get("minecraft:ice") : new Surface(params.stoneFriction(), params.gripSpeed());
            var boxes = new ArrayList<Box>();
            var pos = new BlockPos(x, y, Stage.LANE / 2);
            double originX = start[0] + .5;
            for (var local : block.getCollisionShape(EmptyBlockGetter.INSTANCE, pos).toAabbs()) {
                var box = local.move(pos);
                // The adapter's bounds drop a box that only touches the plane's slab before it is cut.
                if (box.minZ >= MIDDLE + HALF || box.maxZ <= MIDDLE - HALF) continue;
                var cut = EAST.sliceAabb(box.minX - originX, box.maxX - originX, box.minZ - MIDDLE, box.maxZ - MIDDLE,
                        box.minY, box.maxY, HALF, surface.friction(), surface.gripSpeed(), Block.getId(block));
                if (cut != null) boxes.add(cut);
            }
            return boxes;
        });
    }
}
