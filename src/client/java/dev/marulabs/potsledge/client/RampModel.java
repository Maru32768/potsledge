package dev.marulabs.potsledge.client;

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
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

final class RampModel extends ForwardingBakedModel {
    private final @Nullable Mesh mesh;
    private final List<BakedQuad> quads;

    static void register() {
        ModelLoadingPlugin.register(context -> {
            var profiles = new HashMap<ModelResourceLocation, RampProfile>();
            CourseBlocks.STONE_RAMPS.values()
                                    .forEach(block -> register(context, profiles, block, "stone"));
            CourseBlocks.ICE_RAMPS.values()
                                  .forEach(block -> register(context, profiles, block, "packed_ice"));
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
                                 Map<ModelResourceLocation, RampProfile> profiles,
                                 RampBlock block,
                                 String texture) {
        var model = ResourceLocation.withDefaultNamespace("block/" + texture);
        for (var state : block.getStateDefinition()
                              .getPossibleStates()) {
            profiles.put(BlockModelShaper.stateToModelLocation(state), block.profile(state));
        }
        var id = BuiltInRegistries.BLOCK.getKey(block);
        profiles.put(ModelResourceLocation.inventory(id),
                     new RampProfile(Direction.EAST, false, 0, block.grade().rise));
        context.registerBlockStateResolver(block, resolver -> {
            // Distinct unbaked models make changing a section invalidate the chunk mesh.
            for (var state : block.getStateDefinition()
                                  .getPossibleStates()) {
                resolver.setModel(state, new DelegatingUnbakedModel(model));
            }
        });
    }

    private RampModel(BakedModel parent, RampProfile profile, boolean item) {
        super(parent);
        var renderer = RendererAccess.INSTANCE.getRenderer();
        var builder = renderer == null ? null : renderer.meshBuilder();
        var faces = new ArrayList<BakedQuad>();
        var sprite = parent.getParticleIcon();
        new Geometry(profile,
                     sprite,
                     builder == null ? null : builder.getEmitter(),
                     faces,
                     item && profile.rise() > 1).build();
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

    private record Geometry(RampProfile profile, TextureAtlasSprite sprite, @Nullable QuadEmitter emitter,
            List<BakedQuad> fallback, boolean tallItem) {
        void build() {
            double start = profile.start(), end = profile.end();
            if (profile.ceiling() && start > 0) {
                strip(0, start, 0, 0, 1, 1);
            }
            double a = profile.height(start), b = profile.height(end);
            if (profile.ceiling()) {
                strip(start, end, a, b, 1, 1);
            } else {
                strip(start, end, 0, 0, a, b);
                if (!tallItem && end < 1) {
                    strip(end, 1, 0, 0, 1, 1);
                }
            }
        }

        private void strip(double left,
                           double right,
                           double lowLeft,
                           double lowRight,
                           double highLeft,
                           double highRight) {
            var a = new Point(left, lowLeft, 0);
            var b = new Point(left, highLeft, 0);
            var c = new Point(right, highRight, 0);
            var d = new Point(right, lowRight, 0);
            var e = new Point(left, lowLeft, 1);
            var f = new Point(left, highLeft, 1);
            var g = new Point(right, highRight, 1);
            var h = new Point(right, lowRight, 1);
            var forward = profile.facing();
            face(Direction.UP, b, f, g, c);
            face(Direction.DOWN, a, d, h, e);
            face(forward.getCounterClockWise(), a, b, c, d);
            face(forward.getClockWise(), h, g, f, e);
            if (left == 0 && highLeft > lowLeft) {
                face(forward.getOpposite(), a, e, f, b);
            }
            if ((right == 1 || tallItem) && highRight > lowRight) {
                face(forward, h, d, c, g);
            }
        }

        private void face(Direction normal, Point... corners) {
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
                           .color(i, -1);
                } else if (data != null) {
                    // Some chunk renderers disable the Fabric renderer. The vanilla path needs BLOCK vertices.
                    int offset = i * 8;
                    data[offset] = Float.floatToRawIntBits(x);
                    data[offset + 1] = Float.floatToRawIntBits(y);
                    data[offset + 2] = Float.floatToRawIntBits(z);
                    data[offset + 3] = -1;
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
