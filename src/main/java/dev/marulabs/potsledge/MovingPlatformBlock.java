package dev.marulabs.potsledge;

import com.mojang.serialization.MapCodec;
import dev.marulabs.potsledge.CourseMotion.Travel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

final class MovingPlatformBlock extends RotatedPillarBlock implements EntityBlock {
    private static final MapCodec<MovingPlatformBlock> CODEC = simpleCodec(MovingPlatformBlock::new);
    private static final VoxelShape HUB = Block.box(4, 2, 4, 12, 8, 12);

    MovingPlatformBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<MovingPlatformBlock> codec() {
        return CODEC;
    }

    @Override
    public CourseMotionEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CourseMotionEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level,
                            BlockPos pos,
                            BlockState state,
                            @Nullable LivingEntity placer,
                            ItemStack stack) {
        if (level.getBlockEntity(pos) instanceof CourseMotionEntity entity) {
            entity.update(entity.motion());
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return HUB;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state,
                                           BlockGetter blocks,
                                           BlockPos pos,
                                           CollisionContext context) {
        if (blocks instanceof Level level && blocks.getBlockEntity(pos) instanceof CourseMotionEntity entity
                && entity.motion() instanceof Travel travel) {
            return Shapes.create(travel.plate(state.getValue(AXIS), entity.startTick(), level.getGameTime(), 0)
                                       .box());
        }
        return Shapes.empty();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state,
                                               Level level,
                                               BlockPos pos,
                                               Player player,
                                               BlockHitResult hit) {
        return player.getMainHandItem()
                     .isEmpty() ? MotionEdit.open(player, level, pos) : InteractionResult.PASS;
    }
}
