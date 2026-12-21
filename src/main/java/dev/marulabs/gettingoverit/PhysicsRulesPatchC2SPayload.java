package dev.marulabs.gettingoverit;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

// patch is the JSON that PhysicsRules.patched takes. An empty one changes nothing and only asks for the rules.
public record PhysicsRulesPatchC2SPayload(String patch) implements CustomPacketPayload {
    public static final Type<PhysicsRulesPatchC2SPayload> TYPE = new Type<>(GettingOverIt.id("rules_patch"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PhysicsRulesPatchC2SPayload> CODEC =
            ByteBufCodecs.STRING_UTF8.<RegistryFriendlyByteBuf>cast()
                    .map(PhysicsRulesPatchC2SPayload::new, PhysicsRulesPatchC2SPayload::patch);

    @Override public Type<PhysicsRulesPatchC2SPayload> type() { return TYPE; }
}
