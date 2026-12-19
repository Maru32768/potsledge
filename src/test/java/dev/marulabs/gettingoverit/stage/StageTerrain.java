package dev.marulabs.gettingoverit.stage;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.marulabs.gettingoverit.physics.CollisionWorld;
import dev.marulabs.gettingoverit.physics.PhysicsParams;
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

// What a pot in the middle of a Stage's lane meets, in the course's own coordinates: u is blocks east of its
// west end and v is blocks above the ground, so the pot starts at (start[0] + .5, start[1]). The boxes are the
// game's own collision shapes with the friction LevelCollisionAdapter gives them. A block whose shape depends
// on its neighbours (a fence, a wall, a pane) keeps the shape of the state the legend spells out.
public final class StageTerrain implements CollisionWorld {
    private static final String[] GROUND = {"minecraft:grass_block", "minecraft:dirt", "minecraft:dirt", "minecraft:bedrock"};
    private static final double REACH = 4.1 + PotPhysicsState.WIDTH * .5 + 1;

    private final Map<List<Integer>, String> lane;
    private final Map<String, BlockState> states = new HashMap<>();
    private final Map<List<Integer>, List<Box>> cells = new HashMap<>();
    private int windowX = Integer.MIN_VALUE, windowY;
    private List<Box> window;

    private StageTerrain(Map<List<Integer>, String> lane) { this.lane = lane; }

    // Fails on a legend block the game does not know.
    public static StageTerrain of(Stage stage) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var terrain = new StageTerrain(stage.lane());
        for (String block : GROUND) terrain.state(block);
        stage.legend().values().forEach(terrain::state);
        return terrain;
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

    // Every box within the reach LevelCollisionAdapter looks through, and a block more.
    @Override public List<Box> slice(PotPhysicsState state) {
        int x = (int) Math.floor(state.u + state.shoulderU()), y = (int) Math.floor(state.v + PotPhysicsState.SHOULDER);
        if (x != windowX || y != windowY) {
            window = new ArrayList<>();
            int reach = (int) Math.ceil(REACH);
            for (int cx = x - reach; cx <= x + reach; cx++)
                for (int cy = y - reach; cy <= y + reach; cy++) window.addAll(boxes(cx, cy));
            windowX = x;
            windowY = y;
        }
        return window;
    }

    // The boxes of the block at x east and y up, where y = 0 is the first row above the ground.
    public List<Box> boxes(int x, int y) {
        return cells.computeIfAbsent(List.of(x, y), cell -> {
            String name = lane.get(cell);
            if (name == null && y < 0 && y >= -GROUND.length) name = GROUND[-1 - y];
            if (name == null) return List.of();
            var block = state(name);
            var params = PhysicsParams.DEFAULT;
            // As LevelCollisionAdapter picks it.
            var surface = Surface.DEFAULTS.get(BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString());
            if (surface == null) surface = block.getBlock().getFriction() >= .95f
                    ? Surface.DEFAULTS.get("minecraft:ice") : new Surface(params.stoneFriction(), params.gripSpeed());
            var boxes = new ArrayList<Box>();
            // The plane's slab is the pot's width, in the middle of a block.
            double near = .5 - PotPhysicsState.WIDTH * .5, far = .5 + PotPhysicsState.WIDTH * .5;
            for (var box : block.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs())
                if (box.minZ <= far && box.maxZ >= near) boxes.add(new Box(x + box.minX, y + box.minY, x + box.maxX,
                        y + box.maxY, surface.friction(), surface.gripSpeed(), Block.getId(block)));
            return boxes;
        });
    }
}
