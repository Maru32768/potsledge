package dev.marulabs.potsledge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.marulabs.potsledge.CourseMotion.Travel;
import dev.marulabs.potsledge.CourseMotionEntity;
import dev.marulabs.potsledge.physics.PotDrive;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

final class CourseMotionRenderer implements BlockEntityRenderer<CourseMotionEntity> {
    private final BlockRenderDispatcher blocks;

    CourseMotionRenderer(BlockEntityRendererProvider.Context context) {
        blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public boolean shouldRenderOffScreen(CourseMotionEntity entity) {
        // The deck can leave the anchor's chunk section and enter the camera independently.
        return entity.motion() instanceof Travel;
    }

    @Override
    public boolean shouldRender(CourseMotionEntity entity, Vec3 camera) {
        return true;
    }

    @Override
    public void render(CourseMotionEntity entity,
                       float partialTick,
                       PoseStack pose,
                       MultiBufferSource buffers,
                       int light,
                       int overlay) {
        var level = entity.getLevel();
        if (level == null) {
            return;
        }
        double delay = ClientPotController.mounted() == null ? 0 : PotDrive.POSE_DELAY_TICKS;
        entity.sample(level.getGameTime(), partialTick - delay, part -> {
            var box = part.box();
            pose.pushPose();
            pose.translate(box.minX, box.minY, box.minZ);
            if (part.slopeX() != 0 || part.slopeZ() != 0) {
                pose.mulPose(new Matrix4f().m01((float) part.slopeX())
                                           .m21((float) part.slopeZ()));
            }
            pose.scale((float) box.getXsize(), (float) box.getYsize(), (float) box.getZsize());
            if (entity.motion() instanceof Travel) {
                var deck = new Deck(blocks, pose, buffers, light, overlay);
                deck.piece(Blocks.POLISHED_DEEPSLATE, 0, 0, 0, 16, 1, 16);
                deck.piece(Blocks.GOLD_BLOCK, 0, 1, 0, 16, 2, 2);
                deck.piece(Blocks.GOLD_BLOCK, 0, 1, 14, 16, 2, 2);
                deck.piece(Blocks.GOLD_BLOCK, 0, 1, 2, 2, 2, 12);
                deck.piece(Blocks.GOLD_BLOCK, 14, 1, 2, 2, 2, 12);
                deck.piece(Blocks.IRON_BLOCK, 2, 1, 2, 12, 2, 12);
            } else {
                blocks.renderSingleBlock(Blocks.GOLD_BLOCK.defaultBlockState(), pose, buffers, light, overlay);
            }
            pose.popPose();
        });
    }

    private record Deck(BlockRenderDispatcher blocks, PoseStack pose, MultiBufferSource buffers, int light,
            int overlay) {
        void piece(Block block, int x, int y, int z, int width, int height, int depth) {
            pose.pushPose();
            pose.translate(x / 16f, y / 3f, z / 16f);
            pose.scale(width / 16f, height / 3f, depth / 16f);
            blocks.renderSingleBlock(block.defaultBlockState(), pose, buffers, light, overlay);
            pose.popPose();
        }
    }
}
