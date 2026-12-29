package dev.marulabs.potsledge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

final class PlatformRenderer<T extends BlockEntity> implements BlockEntityRenderer<T> {
    private final BlockRenderDispatcher blocks;
    private final BlockState material;

    PlatformRenderer(BlockEntityRendererProvider.Context context, Block block) {
        blocks = context.getBlockRenderDispatcher();
        material = block.defaultBlockState();
    }

    @Override
    public boolean shouldRender(T platform, Vec3 camera) {
        // Course geometry must remain visible throughout each rendered chunk, even beyond the usual 64 blocks.
        return true;
    }

    @Override
    public void render(T platform,
                       float partialTick,
                       PoseStack pose,
                       MultiBufferSource buffers,
                       int light,
                       int overlay) {
        var level = platform.getLevel();
        if (level == null) {
            return;
        }
        var shape = platform.getBlockState()
                            .getCollisionShape(level, platform.getBlockPos());
        if (shape.isEmpty()) {
            return;
        }
        var box = shape.bounds();
        pose.pushPose();
        pose.translate(box.minX, box.minY, box.minZ);
        pose.scale((float) box.getXsize(), (float) box.getYsize(), (float) box.getZsize());
        blocks.renderSingleBlock(material, pose, buffers, light, overlay);
        pose.popPose();
    }
}
