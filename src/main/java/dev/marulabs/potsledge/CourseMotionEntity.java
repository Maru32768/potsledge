package dev.marulabs.potsledge;

import dev.marulabs.potsledge.CourseMotion.Cleats;
import dev.marulabs.potsledge.CourseMotion.Travel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class CourseMotionEntity extends BlockEntity {
    private CourseMotion motion;
    private long startTick;

    public CourseMotionEntity(BlockPos pos, BlockState state) {
        super(CourseBlocks.COURSE_MOTION_ENTITY, pos, state);
        motion = state.getBlock() instanceof MovingPlatformBlock ? Travel.DEFAULT : Cleats.DEFAULT;
    }

    static List<CourseMotionEntity> nearby(Level level, AABB bounds) {
        var result = new ArrayList<CourseMotionEntity>();
        // An origin may be outside the regular collision scan, including across a chunk seam.
        // Query only already loaded chunks, never generate a neighbor to look for a platform.
        var scan = bounds.inflate(Travel.MAX_AMPLITUDE / 100.0);
        for (int x = SectionPos.blockToSectionCoord(scan.minX); x <= SectionPos.blockToSectionCoord(scan.maxX); x++) {
            for (int z = SectionPos.blockToSectionCoord(scan.minZ); z <= SectionPos.blockToSectionCoord(scan.maxZ); z++) {
                var chunk = level.getChunkSource()
                                 .getChunkNow(x, z);
                if (chunk == null) {
                    continue;
                }
                for (var block : chunk.getBlockEntities()
                                      .values()) {
                    if (block instanceof CourseMotionEntity entity && !entity.isRemoved() && entity.envelope()
                                                                                                   .intersects(bounds)) {
                        result.add(entity);
                    }
                }
            }
        }
        return result;
    }

    double maximumTickTravel() {
        return switch (motion) {
            case Cleats c -> Math.abs(ConveyorBlock.speed(getBlockState())) / 20.0;
            case Travel t -> 2 * (t.amplitude() / 100.0) * Math.sin(Math.PI / t.period());
        };
    }

    private AABB envelope() {
        var cell = new AABB(worldPosition);
        return switch (motion) {
            case Cleats c -> cell.inflate(0, Cleats.HEIGHT, 0);
            case Travel travel -> {
                double extent = travel.amplitude() / 100.0;
                yield switch (getBlockState().getValue(RotatedPillarBlock.AXIS)) {
                    case X -> cell.inflate(extent, 0, 0);
                    case Y -> cell.inflate(0, extent, 0);
                    case Z -> cell.inflate(0, 0, extent);
                };
            }
        };
    }

    public CourseMotion motion() {
        return motion;
    }

    public long startTick() {
        return startTick;
    }

    public void sample(long tick, double fraction, Consumer<MovingPart> parts) {
        sweep(tick, fraction, MovingPart.visible(parts));
    }

    void sweep(long tick, double fraction, Consumer<MovingPart> parts) {
        motion.sweep(getBlockState(), worldPosition, startTick, tick, fraction, parts);
    }

    void update(CourseMotion next) {
        if (level == null || level.isClientSide || !next.valid() || next.getClass() != motion.getClass()) {
            return;
        }
        motion = next;
        if (next instanceof Travel) {
            startTick = level.getGameTime();
        }
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        switch (motion) {
            case Cleats c -> tag.putInt("Spacing", c.spacing());
            case Travel t -> {
                tag.putInt("Amplitude", t.amplitude());
                tag.putInt("Period", t.period());
                tag.putLong("StartTick", startTick);
            }
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (getBlockState().getBlock() instanceof MovingPlatformBlock) {
            var travel = new Travel(tag.getInt("Amplitude"), tag.getInt("Period"));
            motion = travel.valid() ? travel : Travel.DEFAULT;
            startTick = tag.getLong("StartTick");
        } else {
            var cleats = new Cleats(tag.getInt("Spacing"));
            motion = cleats.valid() ? cleats : Cleats.DEFAULT;
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
