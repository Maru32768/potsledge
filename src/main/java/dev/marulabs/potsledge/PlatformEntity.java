package dev.marulabs.potsledge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class PlatformEntity extends BlockEntity {
    private PlatformBox box = PlatformBox.DEFAULT;
    private VoxelShape shape = box.shape();

    public PlatformEntity(BlockPos pos, BlockState state) {
        super(CourseBlocks.PLATFORM_ENTITY, pos, state);
    }

    public PlatformBox box() {
        return box;
    }

    public VoxelShape shape() {
        return shape;
    }

    void update(PlatformBox next) {
        if (box.equals(next) || !next.valid()) {
            return;
        }
        setBox(next);
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
            getBlockState().updateNeighbourShapes(level, worldPosition, Block.UPDATE_ALL);
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putIntArray("Box", box.values());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        int[] values = tag.getIntArray("Box");
        var next = values.length == 6 ? PlatformBox.from(values) : PlatformBox.DEFAULT;
        setBox(next.valid() ? next : PlatformBox.DEFAULT);
    }

    private void setBox(PlatformBox next) {
        box = next;
        shape = next.shape();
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
