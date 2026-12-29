package dev.marulabs.potsledge;

import dev.marulabs.potsledge.physics.Surface;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import static java.util.Map.entry;

// The default grip of every block that Surface.DEFAULTS has no row for, by what the block is made of. The
// sound a block makes tells its material, for modded blocks too; NAMES splits the sounds that several
// materials share. The values are those at the default sliders, around Surface.BASE, and scale with them.
public final class BlockMaterials {
    private static final Surface SNOW = new Surface(.07, 3), GLASS = new Surface(.1, 4), METAL = new Surface(.12, 5),
            POLISHED = new Surface(.125, 5), SHELL = new Surface(.14, 5.5), STONE = new Surface(.15, 6),
            BRICKS = new Surface(.16, 6.5), ROUGH_STONE = new Surface(.18, 7), WOOD = new Surface(.19, 7),
            BARK = new Surface(.205, 7.5), FOLIAGE = new Surface(.2, 7.5), GRAVEL = new Surface(.21, 7.5),
            GRASS = new Surface(.22, 8), DIRT = new Surface(.23, 8), STRAW = new Surface(.24, 8.5),
            SAND = new Surface(.25, 8.5), CLOTH = new Surface(.27, 9), MUD = new Surface(.27, 9),
            CLINGING = new Surface(.3, 10), SLIME = new Surface(.17, 6.5), STICKY = new Surface(.4, 12),
            BELT = new Surface(.6, 12);

    private record Name(Pattern path, Surface surface) {
        Name(String regex, Surface surface) {
            this(Pattern.compile(regex), surface);
        }
    }

    // The first pattern found in the block's path wins, over its sound.
    private static final List<Name> NAMES = List.of(new Name("brick", BRICKS),
                                                    new Name("glazed_terracotta|obsidian|^(beacon|conduit|end_portal_frame)$",
                                                             GLASS),
                                                    new Name("^(glowstone|redstone_lamp)$", STONE),
                                                    new Name("polished_|^smooth_|^(chiseled_)?quartz_|^purpur_|^cut_(red_)?sandstone|^dark_prismarine|_concrete$"
                                                            + "|^(lapis_block|enchanting_table)$", POLISHED),
                                                    new Name("shulker_box$|skull$|^(turtle|sniffer|dragon)_egg$"
                                                            + "|^(pumpkin|carved_pumpkin|jack_o_lantern|melon|cocoa|end_rod)$",
                                                             SHELL),
                                                    new Name("cauldron$|^(blast_furnace|brewing_stand|stonecutter|crafter)$",
                                                             METAL),
                                                    new Name("^(creeper|zombie|player|dragon|piglin)_(wall_)?head$|_bed$|cake$",
                                                             CLOTH),
                                                    new Name("cobblestone|cobbled_|sandstone|terracotta|^(flower_pot|potted_|granite|end_stone|blackstone|bedrock"
                                                            + "|coal_block|magma_block|raw_\\w+_block)|coral_block$",
                                                             ROUGH_STONE),
                                                    new Name("^(sticky_)?piston(_head)?$|^(tnt|dried_kelp_block)$",
                                                             WOOD),
                                                    new Name("mushroom|leaves$|^sea_pickle$", FOLIAGE),
                                                    new Name("^(?!stripped_)\\w+_(log|wood|stem|hyphae)$|^chorus_",
                                                             BARK),
                                                    new Name("^(hay_block|target|composter|bee_nest)$", STRAW),
                                                    new Name("^clay$", MUD),
                                                    new Name("^dirt_path$", DIRT),
                                                    new Name("^gravel$", GRAVEL),
                                                    new Name("^cactus$", CLINGING));

    private static final Map<SoundType, Surface> SOUNDS = Map.ofEntries(entry(SoundType.SNOW, SNOW),
                                                                        entry(SoundType.POWDER_SNOW, SNOW),
                                                                        entry(SoundType.GLASS, GLASS),
                                                                        entry(SoundType.AMETHYST, GLASS),
                                                                        entry(SoundType.AMETHYST_CLUSTER, GLASS),
                                                                        entry(SoundType.SMALL_AMETHYST_BUD, GLASS),
                                                                        entry(SoundType.MEDIUM_AMETHYST_BUD, GLASS),
                                                                        entry(SoundType.LARGE_AMETHYST_BUD, GLASS),
                                                                        entry(SoundType.FROGLIGHT, SHELL),
                                                                        entry(SoundType.METAL, METAL),
                                                                        entry(SoundType.COPPER, METAL),
                                                                        entry(SoundType.COPPER_BULB, METAL),
                                                                        entry(SoundType.ANVIL, METAL),
                                                                        entry(SoundType.CHAIN, METAL),
                                                                        entry(SoundType.LANTERN, METAL),
                                                                        entry(SoundType.NETHERITE_BLOCK, METAL),
                                                                        entry(SoundType.LODESTONE, METAL),
                                                                        entry(SoundType.HEAVY_CORE, METAL),
                                                                        entry(SoundType.TRIAL_SPAWNER, METAL),
                                                                        entry(SoundType.VAULT, METAL),
                                                                        // The holes of a grate catch what its metal lets slip.
                                                                        entry(SoundType.COPPER_GRATE, BRICKS),
                                                                        entry(SoundType.POLISHED_DEEPSLATE, POLISHED),
                                                                        entry(SoundType.POLISHED_TUFF, POLISHED),
                                                                        entry(SoundType.CANDLE, SHELL),
                                                                        entry(SoundType.BONE_BLOCK, SHELL),
                                                                        entry(SoundType.DECORATED_POT, ROUGH_STONE),
                                                                        entry(SoundType.STONE, STONE),
                                                                        entry(SoundType.DEEPSLATE, STONE),
                                                                        entry(SoundType.BASALT, STONE),
                                                                        entry(SoundType.TUFF, STONE),
                                                                        entry(SoundType.CALCITE, STONE),
                                                                        entry(SoundType.ANCIENT_DEBRIS, STONE),
                                                                        entry(SoundType.DEEPSLATE_BRICKS, BRICKS),
                                                                        entry(SoundType.DEEPSLATE_TILES, BRICKS),
                                                                        entry(SoundType.TUFF_BRICKS, BRICKS),
                                                                        entry(SoundType.NETHER_BRICKS, BRICKS),
                                                                        entry(SoundType.MUD_BRICKS, BRICKS),
                                                                        entry(SoundType.GILDED_BLACKSTONE, ROUGH_STONE),
                                                                        entry(SoundType.DRIPSTONE_BLOCK, ROUGH_STONE),
                                                                        entry(SoundType.POINTED_DRIPSTONE, ROUGH_STONE),
                                                                        entry(SoundType.NETHERRACK, ROUGH_STONE),
                                                                        entry(SoundType.NETHER_ORE, ROUGH_STONE),
                                                                        entry(SoundType.NETHER_GOLD_ORE, ROUGH_STONE),
                                                                        entry(SoundType.PACKED_MUD, ROUGH_STONE),
                                                                        entry(SoundType.CORAL_BLOCK, ROUGH_STONE),
                                                                        entry(SoundType.WOOD, WOOD),
                                                                        entry(SoundType.BAMBOO_WOOD, WOOD),
                                                                        entry(SoundType.CHERRY_WOOD, WOOD),
                                                                        entry(SoundType.NETHER_WOOD, WOOD),
                                                                        entry(SoundType.STEM, WOOD),
                                                                        entry(SoundType.LADDER, WOOD),
                                                                        entry(SoundType.HANGING_SIGN, WOOD),
                                                                        entry(SoundType.BAMBOO_WOOD_HANGING_SIGN, WOOD),
                                                                        entry(SoundType.CHERRY_WOOD_HANGING_SIGN, WOOD),
                                                                        entry(SoundType.NETHER_WOOD_HANGING_SIGN, WOOD),
                                                                        entry(SoundType.CHISELED_BOOKSHELF, WOOD),
                                                                        entry(SoundType.SCAFFOLDING, WOOD),
                                                                        entry(SoundType.BAMBOO, WOOD),
                                                                        entry(SoundType.MANGROVE_ROOTS, BARK),
                                                                        entry(SoundType.AZALEA, FOLIAGE),
                                                                        entry(SoundType.FLOWERING_AZALEA, FOLIAGE),
                                                                        entry(SoundType.AZALEA_LEAVES, FOLIAGE),
                                                                        entry(SoundType.CHERRY_LEAVES, FOLIAGE),
                                                                        entry(SoundType.BIG_DRIPLEAF, FOLIAGE),
                                                                        entry(SoundType.LILY_PAD, FOLIAGE),
                                                                        entry(SoundType.CROP, FOLIAGE),
                                                                        entry(SoundType.WART_BLOCK, FOLIAGE),
                                                                        entry(SoundType.SHROOMLIGHT, FOLIAGE),
                                                                        entry(SoundType.SCULK, FOLIAGE),
                                                                        entry(SoundType.SCULK_CATALYST, FOLIAGE),
                                                                        entry(SoundType.SCULK_SENSOR, FOLIAGE),
                                                                        entry(SoundType.SCULK_SHRIEKER, FOLIAGE),
                                                                        entry(SoundType.SUSPICIOUS_GRAVEL, GRAVEL),
                                                                        entry(SoundType.GRASS, GRASS),
                                                                        entry(SoundType.NYLIUM, GRASS),
                                                                        entry(SoundType.MOSS, GRASS),
                                                                        entry(SoundType.MOSS_CARPET, GRASS),
                                                                        // Dirt sounds like gravel.
                                                                        entry(SoundType.GRAVEL, DIRT),
                                                                        entry(SoundType.ROOTED_DIRT, DIRT),
                                                                        entry(SoundType.SOUL_SOIL, DIRT),
                                                                        entry(SoundType.SAND, SAND),
                                                                        entry(SoundType.SUSPICIOUS_SAND, SAND),
                                                                        entry(SoundType.MUD, MUD),
                                                                        entry(SoundType.MUDDY_MANGROVE_ROOTS, MUD),
                                                                        entry(SoundType.WOOL, CLOTH),
                                                                        entry(SoundType.SPONGE, CLOTH),
                                                                        entry(SoundType.WET_SPONGE, CLOTH),
                                                                        entry(SoundType.SOUL_SAND, CLINGING),
                                                                        entry(SoundType.SLIME_BLOCK, STICKY),
                                                                        entry(SoundType.HONEY_BLOCK, STICKY));

    private static final Map<Block, Surface> KNOWN = new ConcurrentHashMap<>();

    private BlockMaterials() {
    }

    public static Surface of(Block block) {
        return KNOWN.computeIfAbsent(block, BlockMaterials::classify);
    }

    static boolean springy(Block block) {
        return block == Blocks.SLIME_BLOCK;
    }

    private static Surface classify(Block block) {
        if (block instanceof MovingPlatformBlock || block instanceof ConveyorBlock
                || (block instanceof RampBlock ramp && ramp.conveyor())) {
            return BELT;
        }
        if (springy(block)) {
            return SLIME;
        }
        String path = BuiltInRegistries.BLOCK.getKey(block)
                                             .getPath();
        for (var name : NAMES) {
            if (name.path.matcher(path)
                         .find()) {
                return name.surface;
            }
        }
        return SOUNDS.getOrDefault(block.defaultBlockState()
                                        .getSoundType(),
                                   Surface.BASE);
    }
}
