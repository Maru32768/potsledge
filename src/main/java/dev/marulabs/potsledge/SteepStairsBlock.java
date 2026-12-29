package dev.marulabs.potsledge;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;
import java.util.Objects;

public final class SteepStairsBlock extends HorizontalDirectionalBlock {
    private static final MapCodec<SteepStairsBlock> CODEC = simpleCodec(SteepStairsBlock::new);
    public static final IntegerProperty RUN = IntegerProperty.create("run", 1, 3);
    private final Map<BlockState, VoxelShape> shapes = getShapeForEachState(SteepStairsBlock::treads);

    SteepStairsBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
                                                .setValue(RUN, 3));
    }

    @Override
    protected MapCodec<SteepStairsBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, RUN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Objects.requireNonNull(shapes.get(state));
    }

    private static VoxelShape treads(BlockState state) {
        Direction facing = state.getValue(FACING);
        int run = 2 * state.getValue(RUN);
        var shape = Shapes.empty();
        for (int step = -1; step <= 1; step++) {
            int x = step * run * facing.getStepX(), z = step * run * facing.getStepZ(), y = 8 + step * 7;
            var tread = facing.getAxis() == Direction.Axis.X ? box(6 + x, y, 0, 10 + x, y + 1, 16)
                    : box(0, y, 6 + z, 16, y + 1, 10 + z);
            shape = Shapes.or(shape, tread);
        }
        return shape;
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
        if (player instanceof ServerPlayer server && CourseBlocks.canEdit(server, pos)) {
            var next = state.cycle(RUN);
            if (level.isUnobstructed(next, pos, CollisionContext.empty())) {
                level.setBlockAndUpdate(pos, next);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
