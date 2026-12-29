package dev.marulabs.potsledge;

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

public final class PotSledge implements ModInitializer {
    static final String NAMESPACE = "potsledge";

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
    }

    public static final EntityType<PotEntity> POT = EntityType.Builder.<PotEntity>of(PotEntity::new, MobCategory.MISC)
                                                                      .sized(.75f, .85f)
                                                                      .clientTrackingRange(10)
                                                                      .updateInterval(1)
                                                                      .build(null);
    public static final Item POT_ITEM = new PotItem();
    public static final Item HAMMER = new SledgehammerItem();

    @Override
    public void onInitialize() {
        CourseBlocks.register();
        Registry.register(BuiltInRegistries.ENTITY_TYPE, id("pot"), POT);
        Registry.register(BuiltInRegistries.ITEM, id("pot"), POT_ITEM);
        Registry.register(BuiltInRegistries.ITEM, id("sledgehammer"), HAMMER);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES)
                       .register(entries -> {
                           entries.accept(POT_ITEM);
                           entries.accept(HAMMER);
                       });
        for (var layout : PotStateSyncC2SPayload.Layout.values()) {
            PayloadTypeRegistry.playC2S()
                               .register(layout.type, layout.codec);
        }
        PayloadTypeRegistry.playC2S()
                           .register(PotDismountC2SPayload.TYPE, PotDismountC2SPayload.CODEC);
        PayloadTypeRegistry.playS2C()
                           .register(PotCorrection.TYPE, PotCorrection.CODEC);
        WorldRules.register();
        ServerPlayNetworking.PlayPayloadHandler<PotStateSyncC2SPayload> sync = (packet, context) -> {
            if (context.player()
                       .getVehicle() instanceof PotEntity pot
                    && pot.getId() == packet.entityId()) {
                pot.accept(context.player(), packet.generation(), packet.state());
            }
        };
        for (var layout : PotStateSyncC2SPayload.Layout.values()) {
            ServerPlayNetworking.registerGlobalReceiver(layout.type, sync);
        }
        ServerPlayNetworking.registerGlobalReceiver(PotDismountC2SPayload.TYPE, (packet, context) -> {
            if (context.player()
                       .getVehicle() instanceof PotEntity pot
                    && pot.getId() == packet.entityId() && pot.getFirstPassenger() == context.player()) {
                context.player()
                       .stopRiding();
            }
        });
    }
}
