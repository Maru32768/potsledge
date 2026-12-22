package dev.marulabs.potsledge.stage;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.marulabs.potsledge.BlockMaterials;
import dev.marulabs.potsledge.physics.CollisionWorld;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// What the physics is given for the pot a Stage's datapack summons, as LevelCollisionAdapter gives it to the
// client: u is measured from where that pot starts or last turned and v is the world's height, so a state from
// start() runs in the very numbers the game uses. The boxes are the game's own collision shapes, cut by the
// state's plane and given the friction the adapter picks. Two kinds of block do not keep the shape measured
// here: one that takes it from its neighbours (a fence, a wall, a pane) keeps that of the state the legend
// spells out, and one that takes it from whoever touches it (scaffolding, powder snow) is measured with nobody
// there.
public final class StageTerrain implements CollisionWorld {
    private static final String[] FLAT_WORLD = {"minecraft:grass_block", "minecraft:dirt", "minecraft:dirt", "minecraft:bedrock"};
    private static final double HALF = PotPhysicsState.WIDTH * .5, REACH = 4.1;

    private record Cut(AABB whole, Box cut) {
    }

    private final Map<Long, BlockState> blocks;
    private final BlockState[] ground;
    private final Stage.Point start;
    private final Map<String, BlockState> states;
    // Of one plane: a state on another one empties them.
    private final Map<Long, List<Cut>> cells = new HashMap<>();
    private PlaneBasis plane;
    private double originX, originZ;
    private int windowU, windowY;
    private List<Box> window;

    private StageTerrain(Map<Long, BlockState> blocks,
                         BlockState[] ground,
                         Stage.Point start,
                         Map<String, BlockState> states) {
        this.blocks = blocks;
        this.ground = ground;
        this.start = start;
        this.states = states;
    }

    // Fails on a legend block the game does not know.
    public static StageTerrain of(Stage stage) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var states = new HashMap<String, BlockState>();
        for (String block : stage.legend()
                                 .values()) {
            states.put(block, state(block));
        }
        var blocks = new HashMap<Long, BlockState>();
        stage.blocks()
             .forEach((at, block) -> blocks.put(BlockPos.asLong(at.get(0), Stage.GROUND + at.get(1), at.get(2)),
                                                states.get(block)));
        var ground = new BlockState[FLAT_WORLD.length];
        for (int i = 0; i < ground.length; i++) {
            ground[i] = state(FLAT_WORLD[i]);
        }
        return new StageTerrain(blocks, ground, stage.start(), states);
    }

    // The same course for another thread: slice() keeps what it last cut.
    public StageTerrain again() {
        return new StageTerrain(blocks, ground, start, states);
    }

    // The state the client makes for the summoned pot before anyone has moved it.
    public PotPhysicsState start() {
        return new PotPhysicsState(start.x() + .5, Stage.GROUND + start.y(), Stage.LANE * .5, 0);
    }

    private static BlockState state(String block) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), block, false)
                                   .blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException(block + ": " + e.getMessage(), e);
        }
    }

    // A block with every property spelled out, so that a comparison in the game leaves none open.
    public String spelled(String block) {
        var known = states.get(block);
        return BlockStateParser.serialize(known != null ? known : state(block));
    }

    // Every box the adapter would give for a shoulder anywhere in the block of the plane that the state's is in.
    @Override
    public List<Box> slice(PotPhysicsState state) {
        if (!state.plane.equals(plane) || state.originX != originX || state.originZ != originZ) {
            plane = state.plane;
            originX = state.originX;
            originZ = state.originZ;
            cells.clear();
            window = null;
        }
        int u = (int) Math.floor(state.u + state.shoulderU()), y = (int) Math.floor(state.v + PotPhysicsState.SHOULDER);
        if (window == null || u != windowU || y != windowY) {
            double ux = plane.ux(), uz = plane.uz();
            double ex = Math.abs(ux) * REACH + HALF, ez = Math.abs(uz) * REACH + HALF;
            var bounds = new AABB(originX + Math.min(u * ux, (u + 1) * ux) - ex,
                                  y - REACH,
                                  originZ + Math.min(u * uz, (u + 1) * uz) - ez,
                                  originX + Math.max(u * ux, (u + 1) * ux) + ex,
                                  y + 1 + REACH,
                                  originZ + Math.max(u * uz, (u + 1) * uz) + ez);
            window = new ArrayList<>();
            // In the order the adapter walks the blocks in, and with its strict test: a box that only touches
            // the plane's slab is not in it.
            for (var pos : BlockPos.betweenClosed(BlockPos.containing(bounds.minX - 1,
                                                                      bounds.minY - 1,
                                                                      bounds.minZ - 1),
                                                  BlockPos.containing(bounds.maxX + 1,
                                                                      bounds.maxY + 1,
                                                                      bounds.maxZ + 1))) {
                for (var cut : cuts(pos)) {
                    if (bounds.intersects(cut.whole)) {
                        window.add(cut.cut);
                    }
                }
            }
            windowU = u;
            windowY = y;
        }
        return window;
    }

    private List<Cut> cuts(BlockPos pos) {
        var known = cells.get(pos.asLong());
        if (known != null) {
            return known;
        }
        var block = blocks.get(pos.asLong());
        int below = Stage.GROUND - 1 - pos.getY();
        if (block == null && below >= 0 && below < ground.length) {
            block = ground[below];
        }
        List<Cut> cuts = List.of();
        if (block != null && !block.isAir()) {
            var params = PhysicsParams.DEFAULT;
            // As LevelCollisionAdapter picks it.
            var surface = Surface.resolve(BuiltInRegistries.BLOCK.getKey(block.getBlock())
                                                                 .toString(),
                                          block.getBlock()
                                               .getFriction() >= Surface.SLIPPERY_VANILLA_FRICTION,
                                          BlockMaterials.of(block.getBlock()),
                                          params,
                                          Surface.DEFAULTS)
                                 .surface();
            cuts = new ArrayList<>();
            for (var local : block.getCollisionShape(EmptyBlockGetter.INSTANCE, pos)
                                  .toAabbs()) {
                var box = local.move(pos);
                var cut = plane.sliceAabb(box.minX - originX,
                                          box.maxX - originX,
                                          box.minZ - originZ,
                                          box.maxZ - originZ,
                                          box.minY,
                                          box.maxY,
                                          HALF,
                                          surface.friction(),
                                          surface.gripSpeed(),
                                          Block.getId(block));
                if (cut != null) {
                    cuts.add(new Cut(box, cut));
                }
            }
        }
        cells.put(pos.asLong(), cuts);
        return cuts;
    }
}
