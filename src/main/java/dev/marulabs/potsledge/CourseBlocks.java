package dev.marulabs.potsledge;

import dev.marulabs.potsledge.RampBlock.Drive;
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
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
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

    public static final ConveyorBlock CLEATED_CONVEYOR = new ConveyorBlock.Cleated(beltProperties(), false);
    public static final ConveyorBlock CLEATED_WALL_CONVEYOR = new ConveyorBlock.Cleated(beltProperties(), true);
    public static final Block MOVING_PLATFORM = new MovingPlatformBlock(beltProperties().dynamicShape()
                                                                                        .pushReaction(PushReaction.BLOCK));

    private static Properties beltProperties() {
        return Properties.ofFullCopy(Blocks.IRON_BLOCK)
                         .forceSolidOn()
                         .noOcclusion();
    }

    public static final Map<RampBlock.Grade, RampBlock> STONE_RAMPS = ramps(Blocks.STONE, Drive.NONE);
    public static final Map<RampBlock.Grade, RampBlock> ICE_RAMPS = ramps(Blocks.PACKED_ICE, Drive.NONE);
    public static final Map<RampBlock.Grade, RampBlock> CONVEYOR_RAMPS = ramps(Blocks.IRON_BLOCK, Drive.BELT);
    public static final Map<RampBlock.Grade, RampBlock> CLEATED_RAMPS = ramps(Blocks.IRON_BLOCK, Drive.CLEATED);
    public static final BlockEntityType<CourseMotionEntity> COURSE_MOTION_ENTITY = motionType();

    private static BlockEntityType<CourseMotionEntity> motionType() {
        var blocks = new ArrayList<Block>(CLEATED_RAMPS.values());
        blocks.add(CLEATED_CONVEYOR);
        blocks.add(CLEATED_WALL_CONVEYOR);
        blocks.add(MOVING_PLATFORM);
        return BlockEntityType.Builder.of(CourseMotionEntity::new, blocks.toArray(Block[]::new))
                                      .build(null);
    }

    private static Map<RampBlock.Grade, RampBlock> ramps(Block material, Drive drive) {
        var blocks = new EnumMap<RampBlock.Grade, RampBlock>(RampBlock.Grade.class);
        for (var grade : RampBlock.Grade.values()) {
            blocks.put(grade,
                       RampBlock.create(grade,
                                        Properties.ofFullCopy(material)
                                                  .forceSolidOn()
                                                  .noOcclusion(),
                                        drive));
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
        register("cleated_conveyor", CLEATED_CONVEYOR);
        register("cleated_wall_conveyor", CLEATED_WALL_CONVEYOR);
        CLEATED_RAMPS.forEach((grade, block) -> register("cleated_conveyor_ramp_" + grade.suffix, block));
        register("moving_platform", MOVING_PLATFORM);
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
                          PotSledge.id("crumbling_platform"),
                          CRUMBLING_PLATFORM_ENTITY);
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, PotSledge.id("adjustable_platform"), PLATFORM_ENTITY);
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, PotSledge.id("course_motion"), COURSE_MOTION_ENTITY);
        PayloadTypeRegistry.playC2S()
                           .register(MotionEdit.TYPE, MotionEdit.CODEC);
        PayloadTypeRegistry.playS2C()
                           .register(MotionEdit.TYPE, MotionEdit.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(MotionEdit.TYPE, (edit, context) -> edit.apply(context.player()));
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
