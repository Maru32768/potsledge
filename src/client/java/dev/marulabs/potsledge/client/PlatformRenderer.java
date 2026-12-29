package dev.marulabs.potsledge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.marulabs.potsledge.PlatformEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

final class PlatformRenderer implements BlockEntityRenderer<PlatformEntity> {
    private final BlockRenderDispatcher blocks;

    PlatformRenderer(BlockEntityRendererProvider.Context context) {
        blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public boolean shouldRender(PlatformEntity platform, Vec3 camera) {
        // Course geometry must remain visible throughout each rendered chunk, even beyond the usual 64 blocks.
        return true;
    }

    @Override
    public void render(PlatformEntity platform,
                       float partialTick,
                       PoseStack pose,
                       MultiBufferSource buffers,
                       int light,
                       int overlay) {
        var box = platform.shape()
                          .bounds();
        pose.pushPose();
        pose.translate(box.minX, box.minY, box.minZ);
        pose.scale((float) box.getXsize(), (float) box.getYsize(), (float) box.getZsize());
        blocks.renderSingleBlock(Blocks.POLISHED_ANDESITE.defaultBlockState(), pose, buffers, light, overlay);
        pose.popPose();
    }
}
