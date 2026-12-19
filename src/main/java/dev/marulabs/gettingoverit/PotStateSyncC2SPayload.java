package dev.marulabs.gettingoverit;

import dev.marulabs.gettingoverit.physics.PacketValidation.State;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record PotStateSyncC2SPayload(int entityId, int generation, State state, Layout layout)
        implements CustomPacketPayload {
    // Each layout adds to the one before it and has an id of its own. PLAIN is all the oldest copy of the mod
    // reads, so the two sides stay connected whichever is older: a client sends the newest layout the server
    // registered, and corrections are always PLAIN.
    public enum Layout {
        PLAIN("state"), EFFECTS("state_effects"), TILT("state_tilt");

        public final Type<PotStateSyncC2SPayload> type;
        public final StreamCodec<RegistryFriendlyByteBuf, PotStateSyncC2SPayload> codec =
                StreamCodec.of((b, payload) -> payload.write(b, this), b -> read(b, this));

        Layout(String id) { type = new Type<>(GettingOverIt.id(id)); }
    }

    private static PotStateSyncC2SPayload read(RegistryFriendlyByteBuf b, Layout layout) {
        int entityId = b.readVarInt(), generation = b.readVarInt();
        double x = b.readDouble(), y = b.readDouble(), z = b.readDouble();
        float yaw = b.readFloat(), angle = b.readFloat(), length = b.readFloat();
        float targetU = b.readFloat(), targetV = b.readFloat(), impact = b.readFloat(), scrape = b.readFloat();
        boolean effects = layout.compareTo(Layout.EFFECTS) >= 0;
        int block = effects ? b.readVarInt() : 0;
        float potSpeed = effects ? b.readFloat() : 0;
        float tilt = layout.compareTo(Layout.TILT) >= 0 ? b.readFloat() : 0;
        return new PotStateSyncC2SPayload(entityId, generation,
                new State(x, y, z, yaw, angle, length, targetU, targetV, impact, scrape, block, potSpeed, tilt), layout);
    }

    private void write(RegistryFriendlyByteBuf b, Layout layout) {
        b.writeVarInt(entityId).writeVarInt(generation);
        b.writeDouble(state.x()).writeDouble(state.y()).writeDouble(state.z());
        b.writeFloat(state.yaw()).writeFloat(state.angle()).writeFloat(state.length());
        b.writeFloat(state.targetU()).writeFloat(state.targetV()).writeFloat(state.impact()).writeFloat(state.scrape());
        if (layout.compareTo(Layout.EFFECTS) >= 0) b.writeVarInt(state.block()).writeFloat(state.potSpeed());
        if (layout.compareTo(Layout.TILT) >= 0) b.writeFloat(state.tilt());
    }

    @Override public Type<PotStateSyncC2SPayload> type() { return layout.type; }
}
