package dev.marulabs.potsledge;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record PotDismountC2SPayload(int entityId) implements CustomPacketPayload {
    public static final Type<PotDismountC2SPayload> TYPE = new Type<>(PotSledge.id("dismount"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PotDismountC2SPayload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT,
                                                                                                                  PotDismountC2SPayload::entityId,
                                                                                                                  PotDismountC2SPayload::new);

    @Override
    public Type<PotDismountC2SPayload> type() {
        return TYPE;
    }
}
