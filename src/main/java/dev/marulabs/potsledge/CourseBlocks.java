package dev.marulabs.potsledge;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

public final class CourseBlocks {
    public static final Block PLATFORM = new PlatformBlock(Properties.ofFullCopy(Blocks.POLISHED_ANDESITE)
                                                                     .dynamicShape()
                                                                     .forceSolidOn()
                                                                     .noOcclusion());
    public static final Block STEEP_STAIRS = new SteepStairsBlock(Properties.ofFullCopy(Blocks.SPRUCE_PLANKS)
                                                                            .noOcclusion());
    public static final Block CRUMBLING_PLATFORM = new CrumblingPlatformBlock(Properties.ofFullCopy(Blocks.CRACKED_STONE_BRICKS)
                                                                                        .dynamicShape()
                                                                                        .forceSolidOn()
                                                                                        .noOcclusion());
    public static final BlockEntityType<CrumblingPlatformEntity> CRUMBLING_PLATFORM_ENTITY = BlockEntityType.Builder.of(CrumblingPlatformEntity::new,
                                                                                                                        CRUMBLING_PLATFORM)
                                                                                                                    .build(null);
    public static final BlockEntityType<PlatformEntity> PLATFORM_ENTITY = BlockEntityType.Builder.of(PlatformEntity::new,
                                                                                                     PLATFORM)
                                                                                                 .build(null);

    public static final ConveyorBlock CONVEYOR = new ConveyorBlock(beltProperties(), false);
    public static final ConveyorBlock WALL_CONVEYOR = new ConveyorBlock(beltProperties(), true);

    private static Properties beltProperties() {
        return Properties.ofFullCopy(Blocks.IRON_BLOCK)
                         .forceSolidOn()
                         .noOcclusion();
    }

    public static final Map<RampBlock.Grade, RampBlock> STONE_RAMPS = ramps(Blocks.STONE, false);
    public static final Map<RampBlock.Grade, RampBlock> ICE_RAMPS = ramps(Blocks.PACKED_ICE, false);
    public static final Map<RampBlock.Grade, RampBlock> CONVEYOR_RAMPS = ramps(Blocks.IRON_BLOCK, true);

    private static Map<RampBlock.Grade, RampBlock> ramps(Block material, boolean conveyor) {
        var blocks = new EnumMap<RampBlock.Grade, RampBlock>(RampBlock.Grade.class);
        for (var grade : RampBlock.Grade.values()) {
            blocks.put(grade,
                       RampBlock.create(grade,
                                        Properties.ofFullCopy(material)
                                                  .forceSolidOn()
                                                  .noOcclusion(),
                                        conveyor));
        }
        return Collections.unmodifiableMap(blocks);
    }

    private CourseBlocks() {
    }

    static void register() {
        register("adjustable_platform", PLATFORM);
        register("steep_stairs", STEEP_STAIRS);
        register("crumbling_platform", CRUMBLING_PLATFORM);
        STONE_RAMPS.forEach((grade, block) -> register("stone_ramp_" + grade.suffix, block));
        ICE_RAMPS.forEach((grade, block) -> register("ice_ramp_" + grade.suffix, block));
        register("conveyor", CONVEYOR);
        register("wall_conveyor", WALL_CONVEYOR);
        CONVEYOR_RAMPS.forEach((grade, block) -> register("conveyor_ramp_" + grade.suffix, block));
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
                          PotSledge.id("crumbling_platform"),
                          CRUMBLING_PLATFORM_ENTITY);
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, PotSledge.id("adjustable_platform"), PLATFORM_ENTITY);
        PayloadTypeRegistry.playC2S()
                           .register(PlatformEdit.TYPE, PlatformEdit.CODEC);
        PayloadTypeRegistry.playS2C()
                           .register(PlatformEdit.TYPE, PlatformEdit.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(PlatformEdit.TYPE, (edit, context) -> edit.apply(context.player()));
    }

    private static void register(String name, Block block) {
        var id = PotSledge.id(name);
        Registry.register(BuiltInRegistries.BLOCK, id, block);
        var item = Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties()));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.BUILDING_BLOCKS)
                       .register(entries -> entries.accept(item));
    }

    static boolean canEdit(ServerPlayer player, BlockPos pos) {
        return player.isAlive() && player.isCreative() && player.mayBuild() && player.canInteractWithBlock(pos, 0)
                && mayInteract(player, pos);
    }

    static boolean mayInteract(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        return level.isLoaded(pos) && level.mayInteract(player, pos) && player.mayInteract(level, pos);
    }
}
