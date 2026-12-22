package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockMaterialsTest {
    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Surface of(String path) {
        return BlockMaterials.of(BuiltInRegistries.BLOCK.getOptional(ResourceLocation.withDefaultNamespace(path))
                                                        .orElseThrow());
    }

    private static void same(String... paths) {
        for (String path : paths) {
            assertEquals(of(paths[0]), of(path), path);
        }
    }

    @Test
    void everyVanillaBlockThePotCanTouchHasAMaterial() {
        var unknown = new ArrayList<String>();
        for (var block : BuiltInRegistries.BLOCK) {
            var state = block.defaultBlockState();
            if (state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                     .isEmpty()) {
                continue;
            }
            var surface = BlockMaterials.of(block);
            assertEquals(surface, surface.sanitized());
            if (surface.equals(Surface.BASE)) {
                unknown.add(BuiltInRegistries.BLOCK.getKey(block)
                                                   .getPath());
            }
        }
        assertEquals(List.of(), unknown);
    }

    @Test
    void slipperyMaterialsComeBeforeRoughOnes() {
        String[] order = {"snow_block", "glass", "iron_block", "polished_andesite", "stone", "stone_bricks", "cobblestone", "oak_planks", "oak_leaves", "gravel", "grass_block", "dirt", "sand", "white_wool", "soul_sand", "slime_block"};
        for (int i = 1; i < order.length; i++) {
            Surface before = of(order[i - 1]), after = of(order[i]);
            assertTrue(before.friction() < after.friction(), order[i - 1] + " < " + order[i]);
            assertTrue(before.gripSpeed() <= after.gripSpeed(), order[i - 1] + " <= " + order[i]);
        }
        assertTrue(Surface.DEFAULTS.get("minecraft:ice")
                                   .friction() < of("snow_block").friction());
        assertTrue(of("stone").friction() < Surface.BASE.friction());
        assertTrue(of("dirt").friction() > Surface.BASE.friction());
    }

    @Test
    void blocksThatShareASoundAreSplitByWhatTheyAreMadeOf() {
        same("stone", "stone_slab", "deepslate", "iron_ore", "deepslate_iron_ore");
        same("polished_andesite", "chiseled_polished_blackstone", "smooth_stone", "quartz_block", "white_concrete");
        same("stone_bricks", "polished_blackstone_bricks", "quartz_bricks", "deepslate_tiles", "end_stone_brick_wall");
        same("cobblestone",
             "cobbled_deepslate",
             "sandstone_stairs",
             "terracotta",
             "nether_quartz_ore",
             "potted_cactus");
        same("glass", "white_glazed_terracotta", "obsidian");
        same("oak_log", "crimson_stem", "warped_hyphae");
        same("oak_planks", "stripped_oak_log", "piston", "piston_head", "crimson_planks");
        same("oak_leaves", "cherry_leaves", "mushroom_stem", "sea_pickle");
        same("dirt", "farmland", "dirt_path");
        same("sand", "white_concrete_powder");
        same("white_wool", "white_bed", "cake", "creeper_head");
        same("iron_block", "copper_block", "cauldron");
    }
}
