package dev.marulabs.potsledge;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public record PlatformEdit(BlockPos pos, PlatformBox box) implements CustomPacketPayload {
    public static final Type<PlatformEdit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PotSledge.NAMESPACE,
                                                                                                   "platform_edit"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PlatformEdit> CODEC = StreamCodec.ofMember(PlatformEdit::write,
                                                                                                        PlatformEdit::read);

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos);
        for (int value : box.values()) {
            buffer.writeShort(value);
        }
    }

    private static PlatformEdit read(RegistryFriendlyByteBuf buffer) {
        var pos = buffer.readBlockPos();
        int[] values = new int[6];
        for (int i = 0; i < values.length; i++) {
            values[i] = buffer.readShort();
        }
        return new PlatformEdit(pos, PlatformBox.from(values));
    }

    @Override
    public Type<PlatformEdit> type() {
        return TYPE;
    }

    public void apply(ServerPlayer player) {
        var level = player.serverLevel();
        if (box.valid() && CourseBlocks.canEdit(player, pos)
                && level.getBlockEntity(pos) instanceof PlatformEntity platform
                && level.isUnobstructed(null,
                                        box.shape()
                                           .move(pos.getX(), pos.getY(), pos.getZ()))) {
            platform.update(box);
        } else {
            player.displayClientMessage(Component.translatable("message.potsledge.platform.rejected"), true);
        }
    }
}
