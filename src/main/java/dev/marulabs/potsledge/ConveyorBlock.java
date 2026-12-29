package dev.marulabs.potsledge;

import com.mojang.serialization.MapCodec;
import dev.marulabs.potsledge.physics.CollisionWorld.Belt;
import dev.marulabs.potsledge.physics.CollisionWorld.Belt.Face;
import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public class ConveyorBlock extends HorizontalDirectionalBlock {
    static final class Cleated extends ConveyorBlock implements CleatedBelt {
        Cleated(Properties properties, boolean wall) {
            super(properties, wall);
        }
    }

    public static final IntegerProperty SPEED = IntegerProperty.create("speed", 1, 4);
    public static final BooleanProperty REVERSED = BooleanProperty.create("reversed");
    public static final double THICKNESS = .25;
    private static final VoxelShape FLOOR = Shapes.box(0, 0, 0, 1, THICKNESS, 1);
    private static final VoxelShape EAST = Shapes.box(0, 0, 0, THICKNESS, 1, 1);
    private static final VoxelShape WEST = Shapes.box(1 - THICKNESS, 0, 0, 1, 1, 1);
    private static final VoxelShape NORTH = Shapes.box(0, 0, 1 - THICKNESS, 1, 1, 1);
    private static final VoxelShape SOUTH = Shapes.box(0, 0, 0, 1, 1, THICKNESS);
    private final boolean wall;

    ConveyorBlock(Properties properties, boolean wall) {
        super(properties);
        this.wall = wall;
        registerDefaultState(defaults(defaultBlockState().setValue(FACING, Direction.NORTH)));
    }

    @Override
    protected MapCodec<ConveyorBlock> codec() {
        return simpleCodec(properties -> this instanceof CleatedBelt ? new Cleated(properties, wall)
                : new ConveyorBlock(properties, wall));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SPEED, REVERSED);
    }

    static BlockState defaults(BlockState state) {
        return state.setValue(SPEED, 2)
                    .setValue(REVERSED, false);
    }

    public boolean wall() {
        return wall;
    }

    public static int speed(BlockState state) {
        int speed = state.getValue(SPEED);
        return state.getValue(REVERSED) ? -speed : speed;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        var direction = context.getHorizontalDirection();
        var face = context.getClickedFace();
        if (wall) {
            direction = face.getAxis()
                            .isHorizontal() ? face : direction.getOpposite();
        }
        return defaultBlockState().setValue(FACING, direction);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!wall) {
            return FLOOR;
        }
        return switch (state.getValue(FACING)) {
            case EAST -> EAST;
            case WEST -> WEST;
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case UP, DOWN -> throw new IllegalStateException("Vertical conveyor facing");
        };
    }

    Box surface(BlockState state, BlockPos pos, PlaneBasis plane, double originX, double originZ, Box cut) {
        var facing = state.getValue(FACING);
        int sx = facing.getStepX(), sz = facing.getStepZ();
        double cosine = plane.project(sx, sz);
        if (Math.abs(cosine) < 1e-12) {
            return cut;
        }
        if (!wall) {
            return cut.withBelt(new Belt(Face.TOP, speed(state) * cosine));
        }
        // An oblique slice can enter and leave through the end caps without ever reaching the belt.
        double half = PotPhysicsState.WIDTH / 2;
        double x = originX - pos.getX() - .5, z = originZ - pos.getZ() - .5;
        double u = (THICKNESS - .5 + half - sx * x - sz * z) / cosine;
        double across = sx * (z + u * plane.uz()) - sz * (x + u * plane.ux());
        return Math.abs(across) <= .5 + half ? cut.withBelt(new Belt(cosine > 0 ? Face.RIGHT : Face.LEFT, speed(state)))
                : cut;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state,
                                               Level level,
                                               BlockPos pos,
                                               Player player,
                                               BlockHitResult hit) {
        return configure(state, level, pos, player, null);
    }

    static InteractionResult configure(BlockState state,
                                       Level level,
                                       BlockPos pos,
                                       Player player,
                                       @Nullable BlockPos partner) {
        if (state.getBlock() instanceof CleatedBelt && player.getMainHandItem()
                                                             .is(Items.STICK)) {
            return MotionEdit.open(player, level, pos);
        }
        if (!player.isCreative() || !player.getMainHandItem()
                                           .isEmpty()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer server && CourseBlocks.canEdit(server, pos)
                && (partner == null || CourseBlocks.mayInteract(server, partner))) {
            var next = player.isShiftKeyDown() ? state.cycle(REVERSED) : state.cycle(SPEED);
            if (level.setBlockAndUpdate(pos, next)) {
                int speed = next.getValue(SPEED);
                player.displayClientMessage(next.getValue(REVERSED)
                        ? Component.translatable("message.potsledge.conveyor.reverse", speed)
                        : Component.translatable("message.potsledge.conveyor.forward", speed), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
