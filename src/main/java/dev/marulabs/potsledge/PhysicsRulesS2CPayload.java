package dev.marulabs.potsledge;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;

// rules is PhysicsRules' JSON; canEdit says whether this player's patches are taken. answered is the id of the
// patch from this player that the packet answers, or 0 when it answers none.
public record PhysicsRulesS2CPayload(int answered, boolean canEdit, String rules) implements CustomPacketPayload {
    // Below the 1 MiB that a payload to the client may hold.
    public static final int MAX_LENGTH = 1_000_000;
    // Calling PotSledge.id here would also initialize the mod's entities when fits runs outside Fabric.
    public static final Type<PhysicsRulesS2CPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PotSledge.NAMESPACE,
                                                                                                             "rules"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PhysicsRulesS2CPayload> CODEC = StreamCodec.of((b,
                                                                                                             packet) -> {
        b.writeVarInt(packet.answered);
        b.writeBoolean(packet.canEdit);
        b.writeUtf(packet.rules, MAX_LENGTH);
    }, b -> new PhysicsRulesS2CPayload(b.readVarInt(), b.readBoolean(), b.readUtf(MAX_LENGTH)));

    public static boolean fits(String json) {
        return json.getBytes(StandardCharsets.UTF_8).length <= MAX_LENGTH;
    }

    @Override
    public Type<PhysicsRulesS2CPayload> type() {
        return TYPE;
    }
}
