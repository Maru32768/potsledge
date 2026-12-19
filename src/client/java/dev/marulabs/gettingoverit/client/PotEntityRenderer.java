package dev.marulabs.gettingoverit.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.marulabs.gettingoverit.GettingOverIt;
import dev.marulabs.gettingoverit.PotEntity;
import dev.marulabs.gettingoverit.physics.PotPhysicsState;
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

public final class PotEntityRenderer extends EntityRenderer<PotEntity> {
    private static final ResourceLocation TEXTURE = GettingOverIt.id("textures/entity/pot.png");
    private static final int SEGMENTS = 20;
    private static final float[] PROFILE_Y = {
            0.000f, 0.000f, 0.045f, 0.130f, 0.260f, 0.400f, 0.540f, 0.650f,
            0.720f, 0.770f, 0.815f, 0.842f, 0.830f, 0.710f, 0.360f, 0.360f
    };
    private static final float[] PROFILE_R = {
            0.000f, 0.175f, 0.275f, 0.355f, 0.405f, 0.415f, 0.380f, 0.328f,
            0.302f, 0.348f, 0.368f, 0.340f, 0.295f, 0.275f, 0.280f, 0.000f
    };
    private static final float[] PROFILE_V = {
            19f / 64f, 19f / 64f, 17f / 64f, 15f / 64f, 12f / 64f, 9f / 64f, 6.5f / 64f, 4.5f / 64f,
            3.2f / 64f, 2f / 64f, 1f / 64f, .4f / 64f, 21f / 64f, 25f / 64f, 30f / 64f, 31f / 64f
    };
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
        root.addOrReplaceChild("grip", CubeListBuilder.create()
                .texOffs(0, 56).addBox(-1.4f, -.72f, -.72f, 5.2f, 1.44f, 1.44f), PartPose.ZERO);
        root.addOrReplaceChild("shaft", CubeListBuilder.create()
                .texOffs(0, 44).addBox(0f, -.54f, -.54f, 16f, 1.08f, 1.08f), PartPose.ZERO);
        root.addOrReplaceChild("head", CubeListBuilder.create()
                .texOffs(0, 32).addBox(-1.35f, -1.25f, -1.25f, 2.7f, 2.5f, 2.5f)
                .texOffs(0, 32).addBox(-1.15f, -3.25f, -1.15f, 2.3f, 2.0f, 2.3f)
                .texOffs(16, 32).addBox(-1.4f, -3.95f, -1.4f, 2.8f, .75f, 2.8f)
                .texOffs(0, 32).addBox(-.85f, 1.2f, -.75f, 1.8f, 1.7f, 1.5f)
                .texOffs(16, 32).addBox(-1.3f, 2.75f, -.55f, 1.55f, 1.65f, 1.1f)
                .texOffs(32, 32).addBox(-1.75f, 4.25f, -.4f, 1.15f, 1.25f, .8f), PartPose.ZERO);
        var baked = LayerDefinition.create(mesh, 64, 64).bakeRoot();
        grip = baked.getChild("grip");
        shaft = baked.getChild("shaft");
        head = baked.getChild("head");
    }

    @Override public ResourceLocation getTextureLocation(PotEntity pot) { return TEXTURE; }

    @Override public void render(PotEntity pot, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(pot, yaw, partial, pose, buffers, light);
        var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-pot.planeYaw()));
        if (pot.shake() > 0)
            pose.mulPose(Axis.ZP.rotation((float) Math.sin(pot.shake() - partial) * pot.shake() * .008f));
        float tilt = pot.tilt(partial);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotation(-tilt));
        renderLathedCauldron(pose.last(), vertices, light);
        pose.popPose();
        if (pot.isVehicle()) {
            float len = pot.length(partial);
            // Where the physics has the shoulder: to the side by the lean, at its upright height.
            pose.translate(PotPhysicsState.SHOULDER * Math.sin(tilt), PotPhysicsState.SHOULDER, 0);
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

    private static void renderLathedCauldron(PoseStack.Pose entry, VertexConsumer vc, int light) {
        for (int i = 0; i < PROFILE_Y.length - 1; i++) {
            float y0 = PROFILE_Y[i], r0 = PROFILE_R[i], v0 = PROFILE_V[i], nr0 = RING_NR[i], ny0 = RING_NY[i];
            float y1 = PROFILE_Y[i + 1], r1 = PROFILE_R[i + 1], v1 = PROFILE_V[i + 1], nr1 = RING_NR[i + 1], ny1 = RING_NY[i + 1];
            for (int s = 0; s < SEGMENTS; s++) {
                float u0 = (float) s / SEGMENTS;
                float u1 = (float) (s + 1) / SEGMENTS;
                emitPotVertex(entry, vc, r0 * COS[s], y0, r0 * SIN[s], u0, v0, nr0 * COS[s], ny0, nr0 * SIN[s], light);
                emitPotVertex(entry, vc, r0 * COS[s + 1], y0, r0 * SIN[s + 1], u1, v0, nr0 * COS[s + 1], ny0, nr0 * SIN[s + 1], light);
                emitPotVertex(entry, vc, r1 * COS[s + 1], y1, r1 * SIN[s + 1], u1, v1, nr1 * COS[s + 1], ny1, nr1 * SIN[s + 1], light);
                emitPotVertex(entry, vc, r1 * COS[s], y1, r1 * SIN[s], u0, v1, nr1 * COS[s], ny1, nr1 * SIN[s], light);
            }
        }
    }

    private static void emitPotVertex(PoseStack.Pose pose, VertexConsumer vc,
                                      float x, float y, float z, float u, float v,
                                      float nx, float ny, float nz, int light) {
        vc.addVertex(pose, x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx, ny, nz);
    }
}
