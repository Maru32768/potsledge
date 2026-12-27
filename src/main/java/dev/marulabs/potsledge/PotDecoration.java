package dev.marulabs.potsledge;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

public record PotDecoration(Material material, int level) {
    public static final int MAX_LEVEL = 50;
    public static final PotDecoration UNDECORATED = new PotDecoration(Material.NONE, 0);
    private static final String KEY = "potsledge:decoration";

    public enum Surface {
        DYE,
        METAL,
        GEM
    }

    public enum Material {
        NONE(0, Items.AIR, 0x262832),
        WHITE(1, Items.WHITE_DYE, 0xf9fffe),
        ORANGE(2, Items.ORANGE_DYE, 0xf9801d),
        MAGENTA(3, Items.MAGENTA_DYE, 0xc74ebd),
        LIGHT_BLUE(4, Items.LIGHT_BLUE_DYE, 0x3ab3da),
        YELLOW(5, Items.YELLOW_DYE, 0xfed83d),
        LIME(6, Items.LIME_DYE, 0x80c71f),
        PINK(7, Items.PINK_DYE, 0xf38baa),
        GRAY(8, Items.GRAY_DYE, 0x474f52),
        LIGHT_GRAY(9, Items.LIGHT_GRAY_DYE, 0x9d9d97),
        CYAN(10, Items.CYAN_DYE, 0x169c9c),
        PURPLE(11, Items.PURPLE_DYE, 0x8932b8),
        BLUE(12, Items.BLUE_DYE, 0x3c44aa),
        BROWN(13, Items.BROWN_DYE, 0x835432),
        GREEN(14, Items.GREEN_DYE, 0x5e7c16),
        RED(15, Items.RED_DYE, 0xb02e26),
        BLACK(16, Items.BLACK_DYE, 0x0c0d11),
        IRON(17, Items.IRON_INGOT, 0xd6e1ec, Surface.METAL),
        COPPER(18, Items.COPPER_INGOT, 0xef8756, Surface.METAL),
        GOLD(19, Items.GOLD_INGOT, 0xffc323, Surface.METAL),
        DIAMOND(20, Items.DIAMOND, 0x39e6e0, Surface.GEM),
        EMERALD(21, Items.EMERALD, 0x1fd77e, Surface.GEM),
        AMETHYST(22, Items.AMETHYST_SHARD, 0xb184ff, Surface.GEM);

        private static final Material[] ALL = values();
        private final int id;
        public final Item item;
        public final int rgb;
        public final Surface surface;

        Material(int id, Item item, int rgb) {
            this(id, item, rgb, Surface.DYE);
        }

        Material(int id, Item item, int rgb, Surface surface) {
            this.id = id;
            this.item = item;
            this.rgb = rgb;
            this.surface = surface;
        }

        static Material of(Item item) {
            for (var material : ALL) {
                if (material.item == item) {
                    return material;
                }
            }
            return NONE;
        }
    }

    public PotDecoration {
        if (material == null || level < 0 || level > MAX_LEVEL || (level == 0) != (material == Material.NONE)) {
            throw new IllegalArgumentException("Invalid pot decoration");
        }
    }

    public float coverage() {
        return (float) level / MAX_LEVEL;
    }

    int packed() {
        return material.id << 8 | level;
    }

    static PotDecoration unpack(int packed) {
        int level = packed & 255;
        if (level == 0 || level > MAX_LEVEL) {
            return UNDECORATED;
        }
        for (var material : Material.ALL) {
            if (material != Material.NONE && material.id == packed >>> 8) {
                return new PotDecoration(material, level);
            }
        }
        return UNDECORATED;
    }

    static PotDecoration read(CompoundTag tag) {
        return tag.contains(KEY, Tag.TAG_INT) ? unpack(tag.getInt(KEY)) : UNDECORATED;
    }

    void write(CompoundTag tag) {
        if (level == 0) {
            tag.remove(KEY);
        } else {
            tag.putInt(KEY, packed());
        }
    }

    public static PotDecoration of(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? UNDECORATED : read(data.copyTag());
    }

    ItemStack applyTo(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, this::write);
        return stack;
    }
}
