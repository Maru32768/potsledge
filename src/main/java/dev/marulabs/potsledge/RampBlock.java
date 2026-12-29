package dev.marulabs.potsledge;

import com.mojang.serialization.MapCodec;
import dev.marulabs.potsledge.physics.CollisionWorld.Belt;
import dev.marulabs.potsledge.physics.PlaneBasis;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HALF;

public class RampBlock extends HorizontalDirectionalBlock {
    public enum Grade {
        QUARTER("1_4", .25, 4),
        HALF("1_2", .5, 2),
        FULL("1", 1, 1),
        DOUBLE("2", 2, 2);

        final String suffix;
        public final double rise;
        public final int sections;

        Grade(String suffix, double rise, int sections) {
            this.suffix = suffix;
            this.rise = rise;
            this.sections = sections;
        }

        private @Nullable IntegerProperty sectionProperty() {
            return switch (this) {
                case QUARTER -> FOUR;
                case HALF, DOUBLE -> TWO;
                case FULL -> null;
            };
        }
    }

    private static final IntegerProperty TWO = IntegerProperty.create("section", 0, 1);
    private static final IntegerProperty FOUR = IntegerProperty.create("section", 0, 3);

    enum Drive {
        NONE,
        BELT,
        CLEATED
    }

    private final Grade grade;
    private final Drive drive;
    private final Map<BlockState, VoxelShape> stairs;

    // Block builds the state definition in its constructor, before this instance has a grade.
    static RampBlock create(Grade kind, Properties settings, Drive mode) {
        if (kind == Grade.DOUBLE) {
            settings.pushReaction(PushReaction.BLOCK);
        }
        var property = kind.sectionProperty();
        class Section extends RampBlock {
            Section() {
                super(kind, settings, mode);
            }

            @Override
            protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
                super.createBlockStateDefinition(builder);
                if (property != null) {
                    builder.add(property);
                }
                if (mode != Drive.NONE) {
                    builder.add(ConveyorBlock.SPEED, ConveyorBlock.REVERSED);
                }
            }
        }
        class CleatedSection extends Section implements CleatedBelt {
        }
        return mode == Drive.CLEATED ? new CleatedSection() : new Section();
    }

    private RampBlock(Grade grade, Properties properties, Drive drive) {
        super(properties);
        this.grade = grade;
        this.drive = drive;
        var initial = withSection(defaultBlockState().setValue(FACING, Direction.NORTH)
                                                     .setValue(HALF, Half.BOTTOM),
                                  0);
        registerDefaultState(conveyor() ? ConveyorBlock.defaults(initial) : initial);
        var shapes = new HashMap<RampProfile, VoxelShape>();
        stairs = getShapeForEachState(state -> shapes.computeIfAbsent(profile(state), RampProfile::stairs));
    }

    @Override
    protected MapCodec<? extends RampBlock> codec() {
        return simpleCodec(properties -> create(grade, properties, drive));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF);
    }

    public Grade grade() {
        return grade;
    }

    public int section(BlockState state) {
        var property = grade.sectionProperty();
        return property == null ? 0 : state.getValue(property);
    }

    public BlockState withSection(BlockState state, int part) {
        var property = grade.sectionProperty();
        return property == null ? state : state.setValue(property, part);
    }

    public final boolean conveyor() {
        return drive != Drive.NONE;
    }

    Belt belt(BlockState state, PlaneBasis plane) {
        var facing = state.getValue(FACING);
        double cosine = plane.project(facing.getStepX(), facing.getStepZ());
        // Project the unit belt vector onto the unit tangent of the cut, including the rise of both.
        double along = cosine * Math.hypot(1, grade.rise) / Math.hypot(1, cosine * grade.rise);
        var face = state.getValue(HALF) == Half.TOP ? Belt.Face.BOTTOM : Belt.Face.TOP;
        return new Belt(face, ConveyorBlock.speed(state) * along);
    }

    public RampProfile profile(BlockState state) {
        double base = section(state) * (grade == Grade.DOUBLE ? -1 : grade.rise);
        return new RampProfile(state.getValue(FACING), state.getValue(HALF) == Half.TOP, base, grade.rise);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Objects.requireNonNull(stairs.get(state));
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var face = context.getClickedFace();
        boolean ceiling = face == Direction.DOWN || (face.getAxis()
                                                         .isHorizontal()
                && context.getClickLocation().y - pos.getY() > .5);
        var facing = context.getHorizontalDirection();
        var half = ceiling ? Half.TOP : Half.BOTTOM;
        var state = defaultBlockState().setValue(FACING, facing)
                                       .setValue(HALF, half);
        int start = ceiling ? grade.sections - 1 : 0;
        if (grade == Grade.DOUBLE) {
            // BlockItem reapplies component overrides between placement and setPlacedBy.
            // Validate the final section now so it cannot redirect the second half into the support.
            state = context.getItemInHand()
                           .getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY)
                           .apply(withSection(state, start));
            if (section(state) != start) {
                return null;
            }
            var other = ceiling ? pos.below() : pos.above();
            var player = context.getPlayer();
            if (level.isOutsideBuildHeight(other) || !level.getWorldBorder()
                                                           .isWithinBounds(other)
                    || !level.getBlockState(other)
                             .isAir()
                    || (player != null && (!level.mayInteract(player, other) || !player.mayInteract(level, other)))
                    || !level.isUnobstructed(withSection(state, 1 - start), other, CollisionContext.empty())) {
                return null;
            }
        } else if (grade.sections > 1) {
            for (int step : new int[]{1, -1}) {
                var neighbor = level.getBlockState(pos.relative(facing, -step));
                if (neighbor.is(this) && neighbor.getValue(FACING) == facing && neighbor.getValue(HALF) == half) {
                    int next = section(neighbor) + step;
                    if (next >= 0 && next < grade.sections) {
                        return withSection(state, next);
                    }
                }
            }
        }
        return withSection(state, start);
    }

    Direction partner(BlockState state) {
        return section(state) == 0 ? Direction.UP : Direction.DOWN;
    }

    @Override
    public void setPlacedBy(Level level,
                            BlockPos pos,
                            BlockState state,
                            @Nullable LivingEntity placer,
                            ItemStack stack) {
        if (grade == Grade.DOUBLE) {
            var other = pos.relative(partner(state));
            if (!level.getBlockState(other)
                      .isAir()
                    || !level.setBlockAndUpdate(other, withSection(state, 1 - section(state)))) {
                level.removeBlock(pos, false);
            } else if (this instanceof CleatedBelt && level.getBlockEntity(pos) instanceof CourseMotionEntity first
                    && level.getBlockEntity(other) instanceof CourseMotionEntity second && !first.motion()
                                                                                                 .equals(second.motion())) {
                // BlockItem restores copied block entity data only on the cell the player clicked.
                second.update(first.motion());
            }
        }
    }

    @Override
    protected BlockState updateShape(BlockState state,
                                     Direction face,
                                     BlockState neighbor,
                                     LevelAccessor level,
                                     BlockPos pos,
                                     BlockPos neighborPos) {
        if (grade == Grade.DOUBLE && face == partner(state)) {
            if (!neighbor.is(this) || section(neighbor) == section(state)
                    || neighbor.getValue(HALF) != state.getValue(HALF)
                    || neighbor.getValue(FACING) != state.getValue(FACING)) {
                return Blocks.AIR.defaultBlockState();
            }
            if (conveyor()) {
                return withSection(neighbor, section(state));
            }
        }
        return super.updateShape(state, face, neighbor, level, pos, neighborPos);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state,
                                               Level level,
                                               BlockPos pos,
                                               Player player,
                                               BlockHitResult hit) {
        if (conveyor()) {
            var other = grade == Grade.DOUBLE ? pos.relative(partner(state)) : null;
            return ConveyorBlock.configure(state, level, pos, player, other);
        }
        if (grade.rise >= 1 || !player.isCreative() || !player.getMainHandItem()
                                                              .isEmpty()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer server && CourseBlocks.canEdit(server, pos)) {
            var next = withSection(state, (section(state) + 1) % grade.sections);
            if (level.isUnobstructed(next, pos, CollisionContext.empty())) {
                level.setBlockAndUpdate(pos, next);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
