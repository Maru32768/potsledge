package dev.marulabs.potsledge;

import com.mojang.serialization.MapCodec;
import dev.marulabs.potsledge.physics.HammerPhysics.Impact;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

public final class CrumblingPlatformBlock extends BaseEntityBlock {
    private static final MapCodec<CrumblingPlatformBlock> CODEC = simpleCodec(CrumblingPlatformBlock::new);
    public static final IntegerProperty THRESHOLD = IntegerProperty.create("threshold", 1, 15);

    CrumblingPlatformBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(THRESHOLD, 8));
    }

    @Override
    protected MapCodec<CrumblingPlatformBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(THRESHOLD);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public CrumblingPlatformEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CrumblingPlatformEntity(pos, state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return level.getBlockEntity(pos) instanceof CrumblingPlatformEntity platform && platform.collapsed()
                ? Shapes.empty() : Shapes.block();
    }

    static boolean breaks(BlockState state, float impact) {
        return state.getBlock() instanceof CrumblingPlatformBlock && impact >= PotEntity.STRIKE
                && HammerStrike.power(impact) >= state.getValue(THRESHOLD);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level,
                                                                            BlockState state,
                                                                            BlockEntityType<T> type) {
        return level.isClientSide ? null
                : createTickerHelper(type, CourseBlocks.CRUMBLING_PLATFORM_ENTITY, CrumblingPlatformEntity::tick);
    }

    static @Nullable CrumblingPlatformEntity predict(PotEntity pot,
                                                     PotPhysicsState pose,
                                                     Impact impact,
                                                     Strike strike) {
        var level = pot.level();
        if (!level.isClientSide || impact.speed() < PotEntity.STRIKE
                || !(pot.getFirstPassenger() instanceof Player driver) || driver.isSpectator()) {
            return null;
        }
        var head = new Vec3(strike.x(), strike.y(), strike.z());
        var context = CollisionContext.of(pot);
        var hit = HammerStrike.find(level, level::isLoaded, context, pose.plane, head, impact.strikeBlock());
        if (hit == null || !breaks(hit.block(), impact.speed())) {
            return null;
        }
        var shoulder = new Vec3(pose.x() + pose.shoulderU() * pose.plane.ux(),
                                pose.v + PotPhysicsState.SHOULDER,
                                pose.z() + pose.shoulderU() * pose.plane.uz());
        var eye = new Vec3(pose.x(), pose.v + PotEntity.SEAT_Y + driver.getEyeHeight(), pose.z());
        if (!level.getWorldBorder()
                  .isWithinBounds(hit.pos())
                || !new HammerStrike.Origin(shoulder, eye).inRange(hit.pos(), driver.blockInteractionRange())
                || !driver.mayInteract(level, hit.pos())
                || !HammerStrike.unobstructed(level, shoulder, head, context)) {
            return null;
        }
        if (level.getBlockEntity(hit.pos()) instanceof CrumblingPlatformEntity platform) {
            platform.predict();
            return platform;
        }
        return null;
    }
}
