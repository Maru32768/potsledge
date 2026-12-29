package dev.marulabs.potsledge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.marulabs.potsledge.PlatformEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.Blocks;

final class PlatformRenderer implements BlockEntityRenderer<PlatformEntity> {
    private final BlockRenderDispatcher blocks;

    PlatformRenderer(BlockEntityRendererProvider.Context context) {
        blocks = context.getBlockRenderDispatcher();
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
