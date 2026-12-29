package dev.marulabs.potsledge;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

final class PlatformBlock extends BaseEntityBlock {
    private static final MapCodec<PlatformBlock> CODEC = simpleCodec(PlatformBlock::new);
    private static final VoxelShape DEFAULT = PlatformBox.DEFAULT.shape();

    PlatformBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<PlatformBlock> codec() {
        return CODEC;
    }

    @Override
    public PlatformEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PlatformEntity(pos, state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return level.getBlockEntity(pos) instanceof PlatformEntity platform ? platform.shape() : DEFAULT;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state,
                                               Level level,
                                               BlockPos pos,
                                               Player player,
                                               BlockHitResult hit) {
        if (!player.isCreative() || !player.getMainHandItem()
                                           .isEmpty()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer server && CourseBlocks.canEdit(server, pos)
                && level.getBlockEntity(pos) instanceof PlatformEntity platform
                && ServerPlayNetworking.canSend(server, PlatformEdit.TYPE)) {
            ServerPlayNetworking.send(server, new PlatformEdit(pos, platform.box()));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
