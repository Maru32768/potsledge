package dev.marulabs.gettingoverit;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public final class GettingOverIt implements ModInitializer {
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("getting-over-it-with-minecraft", path);
    }

    public static final EntityType<PotEntity> POT = EntityType.Builder.<PotEntity>of(PotEntity::new, MobCategory.MISC)
            .sized(.75f, .85f).clientTrackingRange(10).updateInterval(1).build(null);
    public static final Item POT_ITEM = new PotItem();
    public static final Item HAMMER = new SledgehammerItem();

    @Override public void onInitialize() {
        Registry.register(BuiltInRegistries.ENTITY_TYPE, id("pot"), POT);
        Registry.register(BuiltInRegistries.ITEM, id("pot"), POT_ITEM);
        Registry.register(BuiltInRegistries.ITEM, id("sledgehammer"), HAMMER);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(entries -> {
            entries.accept(POT_ITEM);
            entries.accept(HAMMER);
        });
        PayloadTypeRegistry.playC2S().register(PotStateSyncC2SPayload.TYPE, PotStateSyncC2SPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(PotStateSyncC2SPayload.EFFECTS_TYPE, PotStateSyncC2SPayload.EFFECTS_CODEC);
        PayloadTypeRegistry.playC2S().register(PotDismountC2SPayload.TYPE, PotDismountC2SPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(PotCorrection.TYPE, PotCorrection.CODEC);
        ServerPlayNetworking.PlayPayloadHandler<PotStateSyncC2SPayload> sync = (packet, context) -> {
            if (context.player().getVehicle() instanceof PotEntity pot && pot.getId() == packet.entityId())
                pot.accept(context.player(), packet.generation(), packet.state());
        };
        ServerPlayNetworking.registerGlobalReceiver(PotStateSyncC2SPayload.TYPE, sync);
        ServerPlayNetworking.registerGlobalReceiver(PotStateSyncC2SPayload.EFFECTS_TYPE, sync);
        ServerPlayNetworking.registerGlobalReceiver(PotDismountC2SPayload.TYPE, (packet, context) -> {
            if (context.player().getVehicle() instanceof PotEntity pot && pot.getId() == packet.entityId()
                    && pot.getFirstPassenger() == context.player()) context.player().stopRiding();
        });
    }
}
