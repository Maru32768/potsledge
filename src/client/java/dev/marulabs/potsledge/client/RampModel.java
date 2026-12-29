package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.CleatedBelt;
import dev.marulabs.potsledge.ConveyorBlock;
import dev.marulabs.potsledge.CourseBlocks;
import dev.marulabs.potsledge.RampBlock;
import dev.marulabs.potsledge.RampProfile;
import net.fabricmc.fabric.api.client.model.loading.v1.DelegatingUnbakedModel;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FastColor;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

final class RampModel extends ForwardingBakedModel {
    private final @Nullable Mesh mesh;
    private final List<BakedQuad> quads;

    private record Model(RampProfile profile, boolean wall, int speed, boolean cleated) {
        static Model of(BlockState state) {
            boolean cleated = state.getBlock() instanceof CleatedBelt;
            if (state.getBlock() instanceof RampBlock ramp) {
                return new Model(ramp.profile(state), false, ramp.conveyor() ? ConveyorBlock.speed(state) : 0, cleated);
            }
            var belt = (ConveyorBlock) state.getBlock();
            var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            return new Model(new RampProfile(facing, false, ConveyorBlock.THICKNESS, 0),
                             belt.wall(),
                             ConveyorBlock.speed(state),
                             cleated);
        }
    }

    static void register() {
        ModelLoadingPlugin.register(context -> {
            var profiles = new HashMap<ModelResourceLocation, Model>();
            CourseBlocks.STONE_RAMPS.values()
                                    .forEach(block -> register(context, profiles, block, "stone"));
            CourseBlocks.ICE_RAMPS.values()
                                  .forEach(block -> register(context, profiles, block, "packed_ice"));
            CourseBlocks.CONVEYOR_RAMPS.values()
                                       .forEach(block -> register(context, profiles, block, "iron_block"));
            register(context, profiles, CourseBlocks.CONVEYOR, "iron_block");
            register(context, profiles, CourseBlocks.WALL_CONVEYOR, "iron_block");
            CourseBlocks.CLEATED_RAMPS.values()
                                      .forEach(block -> register(context, profiles, block, "iron_block"));
            register(context, profiles, CourseBlocks.CLEATED_CONVEYOR, "iron_block");
            register(context, profiles, CourseBlocks.CLEATED_WALL_CONVEYOR, "iron_block");
            context.modifyModelAfterBake()
                   .register(ModelModifier.WRAP_PHASE, (model, bake) -> {
                       var key = bake.topLevelId();
                       if (key == null || model == null) {
                           return model;
                       }
                       var profile = profiles.get(key);
                       return profile == null ? model : new RampModel(model,
                                                                      profile,
                                                                      key.variant()
                                                                         .equals(ModelResourceLocation.INVENTORY_VARIANT));
                   });
        });
    }

    private static void register(ModelLoadingPlugin.Context context,
                                 Map<ModelResourceLocation, Model> profiles,
                                 Block block,
                                 String texture) {
        var model = ResourceLocation.withDefaultNamespace("block/" + texture);
        for (var state : block.getStateDefinition()
                              .getPossibleStates()) {
            profiles.put(BlockModelShaper.stateToModelLocation(state), Model.of(state));
        }
        var id = BuiltInRegistries.BLOCK.getKey(block);
        var direction = block instanceof ConveyorBlock belt && belt.wall() ? Direction.SOUTH : Direction.EAST;
        profiles.put(ModelResourceLocation.inventory(id),
                     Model.of(block.defaultBlockState()
                                   .setValue(BlockStateProperties.HORIZONTAL_FACING, direction)));
        context.registerBlockStateResolver(block, resolver -> {
            // Distinct unbaked models make changing a section invalidate the chunk mesh.
            for (var state : block.getStateDefinition()
                                  .getPossibleStates()) {
                resolver.setModel(state, new DelegatingUnbakedModel(model));
            }
        });
    }

    private RampModel(BakedModel parent, Model model, boolean item) {
        super(parent);
        var renderer = RendererAccess.INSTANCE.getRenderer();
        var builder = renderer == null ? null : renderer.meshBuilder();
        var faces = new ArrayList<BakedQuad>();
        var sprite = parent.getParticleIcon();
        new Geometry(model.profile,
                     model.wall,
                     model.speed,
                     sprite,
                     builder == null ? null : builder.getEmitter(),
                     faces,
                     item && model.profile.rise() > 1,
                     item && model.cleated).build();
        mesh = builder == null ? null : builder.build();
        if (mesh != null) {
            mesh.forEach(quad -> faces.add(quad.toBakedQuad(sprite)));
        }
        quads = List.copyOf(faces);
    }

    @Override
    public boolean isVanillaAdapter() {
        return mesh == null;
    }

    @Override
    public void emitBlockQuads(BlockAndTintGetter view,
                               BlockState state,
                               BlockPos pos,
                               Supplier<RandomSource> random,
                               RenderContext context) {
        if (mesh != null) {
            mesh.outputTo(context.getEmitter());
        }
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<RandomSource> random, RenderContext context) {
        if (mesh != null) {
            mesh.outputTo(context.getEmitter());
        }
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction face, RandomSource random) {
        return face == null ? quads : List.of();
    }

    private record Point(double along, double y, double across) {
    }

    private record Geometry(RampProfile profile, boolean wall, int speed, TextureAtlasSprite sprite,
            @Nullable QuadEmitter emitter, List<BakedQuad> fallback, boolean tallItem, boolean cleatedItem) {
        private static final int RUBBER = 0xFF343F4D;
        private static final int HOUSING = 0xFF7F909E;
        private static final int RAIL = 0xFFBACDD8;
        private static final int ARROW = 0xFFF5FAFF;
        private static final int BAR = 0xFFFFB526;

        void build() {
            if (profile.rise() == 0) {
                double height = wall ? 1 : ConveyorBlock.THICKNESS;
                strip(0, wall ? ConveyorBlock.THICKNESS : 1, 0, 0, height, height, false);
                markings();
                return;
            }
            double start = profile.start(), end = profile.end();
            if (profile.ceiling() && start > 0) {
                strip(0, start, 0, 0, 1, 1, false);
            }
            double a = profile.height(start), b = profile.height(end);
            if (profile.ceiling()) {
                strip(start, end, a, b, 1, 1, false);
            } else {
                strip(start, end, 0, 0, a, b, false);
                if (!tallItem && end < 1) {
                    strip(end, 1, 0, 0, 1, 1, false);
                }
            }
            if (speed != 0) {
                markings();
            }
        }

        private void strip(double left,
                           double right,
                           double lowLeft,
                           double lowRight,
                           double highLeft,
                           double highRight,
                           boolean cleat) {
            int edge = cleat ? BAR : speed == 0 ? -1 : HOUSING;
            int tread = cleat ? BAR : RUBBER;
            var a = new Point(left, lowLeft, 0);
            var b = new Point(left, highLeft, 0);
            var c = new Point(right, highRight, 0);
            var d = new Point(right, lowRight, 0);
            var e = new Point(left, lowLeft, 1);
            var f = new Point(left, highLeft, 1);
            var g = new Point(right, highRight, 1);
            var h = new Point(right, lowRight, 1);
            var forward = profile.facing();
            face(Direction.UP,
                 speed != 0 && !wall && (highRight > highLeft || profile.rise() == 0) ? tread : edge,
                 b,
                 f,
                 g,
                 c);
            face(Direction.DOWN, speed != 0 && lowRight > lowLeft ? tread : edge, a, d, h, e);
            face(forward.getCounterClockWise(), edge, a, b, c, d);
            face(forward.getClockWise(), edge, h, g, f, e);
            if ((cleat || left == 0) && highLeft > lowLeft) {
                face(forward.getOpposite(), edge, a, e, f, b);
            }
            if ((cleat || right == 1 || tallItem || wall) && highRight > lowRight) {
                face(forward, wall ? tread : edge, h, d, c, g);
            }
        }

        private void markings() {
            paint(RAIL, 0, 1, 0, .085, 0);
            paint(RAIL, 0, 1, .915, 1, 0);
            for (double tail : new double[]{.28, .56}) {
                paint(ARROW, tail, tail + .13, .20, .50, .23);
                paint(ARROW, tail + .23, tail + .36, .50, .80, -.23);
            }
            int count = Math.abs(speed);
            for (int i = 0; i < count; i++) {
                double across = .5 + .15 * (i - (count - 1) * .5);
                paint(BAR, .07, .20, across - .055, across + .055, 0);
            }
            if (cleatedItem) {
                for (double start : new double[]{.20, .64}) {
                    if (wall) {
                        strip(ConveyorBlock.THICKNESS,
                              ConveyorBlock.THICKNESS + .25,
                              start,
                              start,
                              start + .125,
                              start + .125,
                              true);
                    } else {
                        double length = profile.rise() == 0 ? 1 : profile.end();
                        double a = start * length, b = (start + .125) * length;
                        double low = profile.height(a), high = profile.height(b);
                        strip(a, b, low, high, low + .22, high + .22, true);
                    }
                }
            }
        }

        private void paint(int color, double start, double end, double left, double right, double skew) {
            var normal = wall ? profile.facing() : profile.ceiling() ? Direction.DOWN : Direction.UP;
            face(normal, color, mark(start, left), mark(start + skew, right), mark(end + skew, right), mark(end, left));
        }

        private Point mark(double travel, double across) {
            if (speed < 0) {
                travel = 1 - travel;
                across = 1 - across;
            }
            // Lift the printed pattern just above the rubber to keep both depths distinct.
            double lift = .001;
            if (wall) {
                return new Point(ConveyorBlock.THICKNESS + lift, travel, 1 - across);
            }
            double along = profile.rise() == 0 ? travel : profile.start() + (profile.end() - profile.start()) * travel;
            double y = profile.height(along);
            return profile.ceiling() ? new Point(along, y - lift, 1 - across) : new Point(along, y + lift, across);
        }

        private void face(Direction normal, int color, Point... corners) {
            var forward = profile.facing();
            var side = forward.getClockWise();
            int[] data = emitter == null ? new int[32] : null;
            for (int i = 0; i < 4; i++) {
                var point = corners[i];
                double along = point.along - (tallItem ? .25 : .5);
                double across = (point.across - .5) * (tallItem ? .5 : 1);
                float x = (float) (.5 + along * forward.getStepX() + across * side.getStepX());
                float z = (float) (.5 + along * forward.getStepZ() + across * side.getStepZ());
                float y = (float) point.y;
                float u = sprite.getU((float) (normal.getAxis() == forward.getAxis() ? point.across : point.along));
                float v = sprite.getV((float) (normal.getAxis()
                                                     .isVertical() ? point.across : 1 - point.y));
                if (emitter != null) {
                    emitter.pos(i, x, y, z)
                           .uv(i, u, v)
                           .color(i, color);
                } else if (data != null) {
                    // Some chunk renderers disable the Fabric renderer. The vanilla path needs BLOCK vertices.
                    int offset = i * 8;
                    data[offset] = Float.floatToRawIntBits(x);
                    data[offset + 1] = Float.floatToRawIntBits(y);
                    data[offset + 2] = Float.floatToRawIntBits(z);
                    data[offset + 3] = FastColor.ABGR32.fromArgb32(color);
                    data[offset + 4] = Float.floatToRawIntBits(u);
                    data[offset + 5] = Float.floatToRawIntBits(v);
                }
            }
            if (emitter != null) {
                emitter.nominalFace(normal)
                       .emit();
            } else if (data != null) {
                fallback.add(new BakedQuad(data, -1, normal, sprite, true));
            }
        }
    }
}
