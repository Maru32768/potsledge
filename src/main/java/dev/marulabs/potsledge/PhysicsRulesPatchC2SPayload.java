package dev.marulabs.potsledge;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

// patch is the JSON that PhysicsRules.patched takes. An empty one changes nothing and only asks for the rules.
// The answer carries id back.
public record PhysicsRulesPatchC2SPayload(int id, String patch) implements CustomPacketPayload {
    public static final Type<PhysicsRulesPatchC2SPayload> TYPE = new Type<>(PotSledge.id("rules_patch"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PhysicsRulesPatchC2SPayload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT,
                                                                                                                        PhysicsRulesPatchC2SPayload::id,
                                                                                                                        ByteBufCodecs.STRING_UTF8,
                                                                                                                        PhysicsRulesPatchC2SPayload::patch,
                                                                                                                        PhysicsRulesPatchC2SPayload::new);

    @Override
    public Type<PhysicsRulesPatchC2SPayload> type() {
        return TYPE;
    }
}
