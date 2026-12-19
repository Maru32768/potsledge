package dev.marulabs.gettingoverit;

import dev.marulabs.gettingoverit.physics.PacketValidation.State;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

// TYPE keeps the layout without the block and the pot's speed, which is all an older copy of the mod reads,
// so the two sides stay connected whichever is older: a client sends EFFECTS_TYPE only to a server that
// registered it, and corrections never carry effects.
public record PotStateSyncC2SPayload(int entityId, int generation, State state, boolean effects)
        implements CustomPacketPayload {
    public static final Type<PotStateSyncC2SPayload> TYPE = new Type<>(GettingOverIt.id("state"));
    public static final Type<PotStateSyncC2SPayload> EFFECTS_TYPE = new Type<>(GettingOverIt.id("state_effects"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PotStateSyncC2SPayload> CODEC = codec(false);
    public static final StreamCodec<RegistryFriendlyByteBuf, PotStateSyncC2SPayload> EFFECTS_CODEC = codec(true);

    private static StreamCodec<RegistryFriendlyByteBuf, PotStateSyncC2SPayload> codec(boolean effects) {
        return StreamCodec.of((b, payload) -> payload.write(b, effects), b -> read(b, effects));
    }

    private static PotStateSyncC2SPayload read(RegistryFriendlyByteBuf b, boolean effects) {
        int entityId = b.readVarInt(), generation = b.readVarInt();
        double x = b.readDouble(), y = b.readDouble(), z = b.readDouble();
        float yaw = b.readFloat(), angle = b.readFloat(), length = b.readFloat();
        float targetU = b.readFloat(), targetV = b.readFloat(), impact = b.readFloat(), scrape = b.readFloat();
        int block = effects ? b.readVarInt() : 0;
        float potSpeed = effects ? b.readFloat() : 0;
        return new PotStateSyncC2SPayload(entityId, generation,
                new State(x, y, z, yaw, angle, length, targetU, targetV, impact, scrape, block, potSpeed), effects);
    }

    private void write(RegistryFriendlyByteBuf b, boolean effects) {
        b.writeVarInt(entityId).writeVarInt(generation);
        b.writeDouble(state.x()).writeDouble(state.y()).writeDouble(state.z());
        b.writeFloat(state.yaw()).writeFloat(state.angle()).writeFloat(state.length());
        b.writeFloat(state.targetU()).writeFloat(state.targetV()).writeFloat(state.impact()).writeFloat(state.scrape());
        if (effects) b.writeVarInt(state.block()).writeFloat(state.potSpeed());
    }

    @Override public Type<PotStateSyncC2SPayload> type() { return effects ? EFFECTS_TYPE : TYPE; }
}
