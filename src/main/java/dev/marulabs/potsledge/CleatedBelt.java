package dev.marulabs.potsledge;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;

public interface CleatedBelt extends EntityBlock {
    @Override
    default CourseMotionEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CourseMotionEntity(pos, state);
    }
}
