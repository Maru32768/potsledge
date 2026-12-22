package dev.marulabs.potsledge;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record PotCorrection(PotStateSyncC2SPayload snapshot) implements CustomPacketPayload {
    public static final Type<PotCorrection> TYPE = new Type<>(PotSledge.id("correction"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PotCorrection> CODEC = PotStateSyncC2SPayload.Layout.PLAIN.codec.map(PotCorrection::new,
                                                                                                                                  PotCorrection::snapshot);

    @Override
    public Type<PotCorrection> type() {
        return TYPE;
    }
}
