package dev.marulabs.potsledge;

import dev.marulabs.potsledge.CourseMotion.Cleats;
import dev.marulabs.potsledge.CourseMotion.Travel;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

public record MotionEdit(BlockPos pos, CourseMotion motion) implements CustomPacketPayload {
    public static final Type<MotionEdit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PotSledge.NAMESPACE,
                                                                                                 "motion_edit"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MotionEdit> CODEC = StreamCodec.ofMember(MotionEdit::write,
                                                                                                      MotionEdit::read);

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos);
        buffer.writeBoolean(motion instanceof Travel);
        switch (motion) {
            case Travel t -> {
                buffer.writeShort(t.amplitude());
                buffer.writeShort(t.period());
            }
            case Cleats c -> buffer.writeShort(c.spacing());
        }
    }

    private static MotionEdit read(RegistryFriendlyByteBuf buffer) {
        var pos = buffer.readBlockPos();
        return new MotionEdit(pos,
                              buffer.readBoolean() ? new Travel(buffer.readShort(), buffer.readShort())
                                      : new Cleats(buffer.readShort()));
    }

    @Override
    public Type<MotionEdit> type() {
        return TYPE;
    }

    static InteractionResult open(Player player, Level level, BlockPos pos) {
        if (!player.isCreative()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer server && CourseBlocks.canEdit(server, pos)
                && level.getBlockEntity(pos) instanceof CourseMotionEntity entity
                && ServerPlayNetworking.canSend(server, TYPE)) {
            ServerPlayNetworking.send(server, new MotionEdit(pos, entity.motion()));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public void apply(ServerPlayer player) {
        if (!save(player)) {
            player.displayClientMessage(Component.translatable("message.potsledge.motion.rejected"), true);
        }
    }

    private boolean save(ServerPlayer player) {
        var level = player.serverLevel();
        if (!motion.valid() || !CourseBlocks.canEdit(player, pos)
                || !(level.getBlockEntity(pos) instanceof CourseMotionEntity entity)
                || motion.getClass() != entity.motion()
                                              .getClass()) {
            return false;
        }
        var state = entity.getBlockState();
        if (state.getBlock() instanceof RampBlock ramp && ramp.grade() == RampBlock.Grade.DOUBLE) {
            var other = pos.relative(ramp.partner(state));
            if (!CourseBlocks.mayInteract(player, other)
                    || level.getBlockState(other) != ramp.withSection(state, 1 - ramp.section(state))
                    || !(level.getBlockEntity(other) instanceof CourseMotionEntity second)) {
                return false;
            }
            second.update(motion);
        }
        entity.update(motion);
        return true;
    }
}
