package dev.marulabs.gettingoverit;

import dev.marulabs.gettingoverit.physics.PacketValidation.State;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record PotStateSyncC2SPayload(int entityId, int generation, State state) implements CustomPacketPayload {
    public static final Type<PotStateSyncC2SPayload> TYPE = new Type<>(GettingOverIt.id("state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PotStateSyncC2SPayload> CODEC =
            StreamCodec.ofMember(PotStateSyncC2SPayload::write, PotStateSyncC2SPayload::read);

    private static PotStateSyncC2SPayload read(RegistryFriendlyByteBuf b) {
        return new PotStateSyncC2SPayload(b.readVarInt(), b.readVarInt(),
                new State(b.readDouble(), b.readDouble(), b.readDouble(),
                        b.readFloat(), b.readFloat(), b.readFloat(),
                        b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(), b.readVarInt(), b.readFloat()));
    }

    private void write(RegistryFriendlyByteBuf b) {
        b.writeVarInt(entityId).writeVarInt(generation);
        b.writeDouble(state.x()).writeDouble(state.y()).writeDouble(state.z());
        b.writeFloat(state.yaw()).writeFloat(state.angle()).writeFloat(state.length());
        b.writeFloat(state.targetU()).writeFloat(state.targetV()).writeFloat(state.impact()).writeFloat(state.scrape());
        b.writeVarInt(state.block()).writeFloat(state.potSpeed());
    }

    @Override public Type<PotStateSyncC2SPayload> type() { return TYPE; }
}
