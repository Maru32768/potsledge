package dev.marulabs.potsledge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.marulabs.potsledge.PotDecoration;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

public final class PotEntityRenderer extends EntityRenderer<PotEntity> {
    private static final ResourceLocation TEXTURE = PotSledge.id("textures/entity/pot.png");
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final int SEGMENTS = 20;
    private static final float[] PROFILE_Y = {0.000f, 0.000f, 0.045f, 0.130f, 0.260f, 0.400f, 0.540f, 0.650f, 0.720f, 0.770f, 0.815f, 0.842f, 0.830f, 0.710f, 0.360f, 0.360f};
    private static final float[] PROFILE_R = {0.000f, 0.175f, 0.275f, 0.355f, 0.405f, 0.415f, 0.380f, 0.328f, 0.302f, 0.348f, 0.368f, 0.340f, 0.295f, 0.275f, 0.280f, 0.000f};
    private static final float[] PROFILE_V = {19f / 64f, 19f / 64f, 17f / 64f, 15f / 64f, 12f / 64f, 9f / 64f, 6.5f / 64f, 4.5f / 64f, 3.2f / 64f, 2f / 64f, 1f / 64f, .4f / 64f, 21f / 64f, 25f / 64f, 30f / 64f, 31f / 64f};
    private static final float[] RING_NR = new float[PROFILE_Y.length];
    private static final float[] RING_NY = new float[PROFILE_Y.length];
    private static final float[] COS = new float[SEGMENTS + 1];
    private static final float[] SIN = new float[SEGMENTS + 1];

    static {
        for (int s = 0; s <= SEGMENTS; s++) {
            double phi = (s * 2.0 * Math.PI) / SEGMENTS;
            COS[s] = (float) Math.cos(phi);
            SIN[s] = (float) Math.sin(phi);
        }
        int n = PROFILE_Y.length;
        for (int i = 0; i < n; i++) {
            if (i == 0) {
                RING_NR[i] = 0f;
                RING_NY[i] = -1f;
            } else if (i == n - 1) {
                RING_NR[i] = 0f;
                RING_NY[i] = 1f;
            } else {
                int prev = Math.max(0, i - 1);
                int next = Math.min(n - 1, i + 1);
                float dr = PROFILE_R[next] - PROFILE_R[prev];
                float dy = PROFILE_Y[next] - PROFILE_Y[prev];
                float nx = dy, ny = -dr;
                float len = (float) Math.hypot(nx, ny);
                RING_NR[i] = len < 1e-6f ? 1f : nx / len;
                RING_NY[i] = len < 1e-6f ? 0f : ny / len;
            }
        }
    }

    private final ModelPart grip, shaft, head;

    public PotEntityRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .44f;
        var mesh = new MeshDefinition();
        var root = mesh.getRoot();
        root.addOrReplaceChild("grip",
                               CubeListBuilder.create()
                                              .texOffs(0, 56)
                                              .addBox(-1.4f, -.72f, -.72f, 5.2f, 1.44f, 1.44f),
                               PartPose.ZERO);
        root.addOrReplaceChild("shaft",
                               CubeListBuilder.create()
                                              .texOffs(0, 44)
                                              .addBox(0f, -.54f, -.54f, 16f, 1.08f, 1.08f),
                               PartPose.ZERO);
        root.addOrReplaceChild("head",
                               CubeListBuilder.create()
                                              .texOffs(0, 32)
                                              .addBox(-1.35f, -1.25f, -1.25f, 2.7f, 2.5f, 2.5f)
                                              .texOffs(0, 32)
                                              .addBox(-1.15f, -3.25f, -1.15f, 2.3f, 2.0f, 2.3f)
                                              .texOffs(16, 32)
                                              .addBox(-1.4f, -3.95f, -1.4f, 2.8f, .75f, 2.8f)
                                              .texOffs(0, 32)
                                              .addBox(-.85f, 1.2f, -.75f, 1.8f, 1.7f, 1.5f)
                                              .texOffs(16, 32)
                                              .addBox(-1.3f, 2.75f, -.55f, 1.55f, 1.65f, 1.1f)
                                              .texOffs(32, 32)
                                              .addBox(-1.75f, 4.25f, -.4f, 1.15f, 1.25f, .8f),
                               PartPose.ZERO);
        var baked = LayerDefinition.create(mesh, 64, 64)
                                   .bakeRoot();
        grip = baked.getChild("grip");
        shaft = baked.getChild("shaft");
        head = baked.getChild("head");
    }

    @Override
    public ResourceLocation getTextureLocation(PotEntity pot) {
        return TEXTURE;
    }

    static void registerItemRenderer() {
        BuiltinItemRendererRegistry.INSTANCE.register(PotSledge.POT_ITEM,
                                                      (stack, context, pose, buffers, light, overlay) -> {
                                                          pose.pushPose();
                                                          pose.translate(.5, .08, .5);
                                                          var decoration = PotDecoration.of(stack);
                                                          var shading = decoration.level() > 0
                                                                  || context == ItemDisplayContext.GUI
                                                                          ? new PotShading(decoration,
                                                                                           new Vector3f(0,
                                                                                                        .21f,
                                                                                                        1).normalize(),
                                                                                           0,
                                                                                           0)
                                                                          : null;
                                                          renderPot(pose.last(), buffers, light, shading);
                                                          pose.popPose();
                                                      });
    }

    @Override
    public void render(PotEntity pot, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(pot, yaw, partial, pose, buffers, light);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-pot.planeYaw()));
        if (pot.shake() > 0) {
            pose.mulPose(Axis.ZP.rotation((float) Math.sin(pot.shake() - partial) * pot.shake() * .008f));
        }
        float tilt = pot.tilt(partial);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotation(-tilt));
        PotShading shading = null;
        if (pot.decoration()
               .level() > 0) {
            var view = entityRenderDispatcher.camera.getPosition()
                                                    .subtract(pot.getPosition(partial)
                                                                 .add(0, .4, 0));
            shading = new PotShading(pot.decoration(),
                                     view.normalize()
                                         .toVector3f(),
                                     pot.planeYaw(),
                                     tilt);
        }
        renderPot(pose.last(), buffers, light, shading);
        pose.popPose();
        if (pot.isVehicle()) {
            var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
            float len = pot.length(partial);
            // Where the physics has the shoulder: to the side by the lean, at its upright height.
            pose.translate(PotPhysicsState.shoulderSide(tilt), PotPhysicsState.SHOULDER, 0);
            pose.mulPose(Axis.ZP.rotation(pot.angle(partial)));
            grip.render(pose, vertices, light, OverlayTexture.NO_OVERLAY);
            pose.pushPose();
            pose.scale(len, 1, 1);
            shaft.render(pose, vertices, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
            pose.translate(len, 0, 0);
            head.render(pose, vertices, light, OverlayTexture.NO_OVERLAY);
        }
        pose.popPose();
    }

    private static void renderPot(PoseStack.Pose entry,
                                  MultiBufferSource buffers,
                                  int light,
                                  @Nullable PotShading shading) {
        var vc = buffers.getBuffer(RenderType.entityCutoutNoCull(shading == null ? TEXTURE : WHITE));
        for (int band = 0; band < PROFILE_Y.length - 1; band++) {
            for (int sector = 0; sector < SEGMENTS; sector++) {
                emitPotVertex(entry, vc, light, shading, band, sector, band);
                emitPotVertex(entry, vc, light, shading, band, sector + 1, band);
                emitPotVertex(entry, vc, light, shading, band, sector + 1, band + 1);
                emitPotVertex(entry, vc, light, shading, band, sector, band + 1);
            }
        }
    }

    private static void emitPotVertex(PoseStack.Pose pose,
                                      VertexConsumer vc,
                                      int light,
                                      @Nullable PotShading shading,
                                      int band,
                                      int step,
                                      int ring) {
        float nx = RING_NR[ring] * COS[step], ny = RING_NY[ring], nz = RING_NR[ring] * SIN[step];
        vc.addVertex(pose, PROFILE_R[ring] * COS[step], PROFILE_Y[ring], PROFILE_R[ring] * SIN[step])
          .setColor(shading == null ? -1 : shading.color(nx, ny, nz, band))
          .setUv((float) step / SEGMENTS, PROFILE_V[ring])
          .setOverlay(OverlayTexture.NO_OVERLAY)
          .setLight(light)
          .setNormal(pose, nx, ny, nz);
    }
}
