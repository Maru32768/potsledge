package dev.marulabs.potsledge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public final class CrumblingPlatformEntity extends BlockEntity {
    public static final int RECOVERY_TICKS = 60;
    private long restoreAt;
    private long predictedUntil;

    public CrumblingPlatformEntity(BlockPos pos, BlockState state) {
        super(CourseBlocks.CRUMBLING_PLATFORM_ENTITY, pos, state);
    }

    public boolean collapsed() {
        return restoreAt > 0 || predicted();
    }

    public boolean predicted() {
        return level != null && level.isClientSide && level.getGameTime() < predictedUntil;
    }

    void predict() {
        if (level != null && level.isClientSide) {
            // A server that rejects an interaction can leave the block untouched without sending an update.
            predictedUntil = level.getGameTime() + 20;
        }
    }

    public void cancelPrediction() {
        predictedUntil = 0;
    }

    void collapse(ServerLevel server) {
        if (restoreAt == 0) {
            setRestoreTime(server, server.getGameTime() + RECOVERY_TICKS);
        }
    }

    static void tick(Level level, BlockPos pos, BlockState state, CrumblingPlatformEntity platform) {
        if (platform.restoreAt == 0 || !(level instanceof ServerLevel server)) {
            return;
        }
        long now = server.getGameTime();
        // Structures can carry an absolute deadline from a much older world.
        if (platform.restoreAt > now + RECOVERY_TICKS) {
            platform.restoreAt = now + RECOVERY_TICKS;
            platform.setChanged();
        } else if (now >= platform.restoreAt && server.getEntities(null, new AABB(pos))
                                                      .isEmpty()) {
            platform.setRestoreTime(server, 0);
        }
    }

    private void setRestoreTime(ServerLevel server, long time) {
        restoreAt = time;
        setChanged();
        var state = getBlockState();
        server.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
        state.updateNeighbourShapes(server, worldPosition, Block.UPDATE_ALL);
        server.updateNeighborsAt(worldPosition, state.getBlock());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putLong("RestoreAt", restoreAt);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        restoreAt = Math.max(0, tag.getLong("RestoreAt"));
        predictedUntil = 0;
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
