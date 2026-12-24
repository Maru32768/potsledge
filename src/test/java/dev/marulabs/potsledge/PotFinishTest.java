package dev.marulabs.potsledge;

import dev.marulabs.potsledge.PotFinish.Material;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PotFinishTest {
    private static PotFinishRecipe recipe;

    @BeforeAll
    static void startRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // Vanilla bootstrap freezes the item registry before a mod item can be registered.
        recipe = new PotFinishRecipe(CraftingBookCategory.MISC, Items.CAULDRON);
    }

    private static ItemStack pot() {
        return new ItemStack(Items.CAULDRON);
    }

    private static CraftingInput grid(ItemStack... slots) {
        int width = slots.length > 4 ? 3 : 2;
        var items = new ArrayList<>(List.of(slots));
        while (items.size() < width * width) {
            items.add(ItemStack.EMPTY);
        }
        return CraftingInput.of(width, width, items);
    }

    private static ItemStack craft(ItemStack... slots) {
        var input = grid(slots);
        assertTrue(recipe.matches(input, null));
        var result = recipe.assemble(input, null);
        assertTrue(result.is(Items.CAULDRON));
        assertEquals(1, result.getCount());
        return result;
    }

    private static void rejected(ItemStack... slots) {
        var input = grid(slots);
        assertFalse(recipe.matches(input, null));
        assertTrue(recipe.assemble(input, null)
                         .isEmpty());
    }

    @Test
    void eachCoatSurvivesCraftingSavingAndSpawningForEveryMaterial() {
        var tested = new ArrayList<Item>();
        for (var material : Material.values()) {
            if (material == Material.NONE) {
                continue;
            }
            var item = material.item;
            tested.add(item);
            var pot = pot();
            for (int i = 1; i <= PotFinish.MAX_COATS; i++) {
                var result = craft(new ItemStack(item), ItemStack.EMPTY, ItemStack.EMPTY, pot);
                var finish = PotFinish.of(result);
                assertSame(item, finish.material().item);
                assertEquals(material, finish.material());
                assertEquals(i, finish.coats());
                assertEquals(i - 1,
                             PotFinish.of(pot)
                                      .coats());
                assertTrue(finish.coverage() > PotFinish.of(pot)
                                                        .coverage());
                var tag = new CompoundTag();
                finish.write(tag);
                assertEquals(finish, PotFinish.read(tag));
                assertEquals(finish, PotFinish.unpack(finish.packed()));
                pot = PotFinish.read(tag)
                               .applyTo(pot());
            }
            assertEquals(1,
                         PotFinish.of(pot)
                                  .coverage());
            rejected(pot, new ItemStack(item));
        }
        var expected = new HashSet<>(Set.of(Items.IRON_INGOT,
                                            Items.COPPER_INGOT,
                                            Items.GOLD_INGOT,
                                            Items.DIAMOND,
                                            Items.EMERALD,
                                            Items.AMETHYST_SHARD));
        for (var color : DyeColor.values()) {
            expected.add(DyeItem.byColor(color));
        }
        assertEquals(expected, Set.copyOf(tested), "PotFinish.Material items diverged from expected recipe inputs");
    }

    @Test
    void onePerOccupiedSlotAndNoWastedMaterialsAtTheCap() {
        var gold = new ItemStack(Items.GOLD_INGOT, 64);
        var pot = craft(gold, gold, gold, gold, pot(), gold, gold, gold, gold);
        assertEquals(new PotFinish(Material.GOLD, 8), PotFinish.of(pot));
        assertEquals(64, gold.getCount());
        pot = new PotFinish(Material.GOLD, 49).applyTo(pot);
        rejected(pot, gold, gold);
        assertEquals(50,
                     PotFinish.of(craft(pot, gold))
                              .coats());
    }

    @Test
    void refinishingStartsOverAndPreservesOtherComponents() {
        var pot = new PotFinish(Material.AMETHYST, 50).applyTo(pot());
        pot.set(DataComponents.CUSTOM_NAME, Component.literal("Summit"));
        CustomData.update(DataComponents.CUSTOM_DATA, pot, tag -> tag.putInt("other", 17));
        var result = craft(pot, new ItemStack(Items.BLACK_DYE));
        assertEquals(new PotFinish(Material.BLACK, 1), PotFinish.of(result));
        assertEquals(pot.getHoverName(), result.getHoverName());
        assertEquals(17,
                     result.get(DataComponents.CUSTOM_DATA)
                           .copyTag()
                           .getInt("other"));
        assertEquals(50,
                     PotFinish.of(pot)
                              .coats());
    }

    @Test
    void requiresExactlyOnePotAndOneKindOfMaterial() {
        var red = new ItemStack(Items.RED_DYE);
        rejected();
        rejected(pot());
        rejected(red, red);
        rejected(pot(), pot(), red);
        rejected(pot(), new ItemStack(Items.STICK));
        rejected(pot(), red, new ItemStack(Items.BLUE_DYE));
        rejected(pot(), red, new ItemStack(Items.DIAMOND));
    }

    @Test
    void missingAndInvalidFinishesAreBare() {
        assertEquals(PotFinish.BARE, PotFinish.of(pot()));
        assertEquals(PotFinish.BARE, PotFinish.read(new CompoundTag()));
        for (int packed : new int[]{0, -1, 1, 19 << 8, 19 << 8 | 51, 23 << 8 | 1, Integer.MAX_VALUE}) {
            assertEquals(PotFinish.BARE, PotFinish.unpack(packed));
        }
        assertEquals(new PotFinish(Material.GOLD, 50), PotFinish.unpack(19 << 8 | 50));
    }

    @Test
    void onlyAnIntTagCanStoreAFinish() {
        var tag = new CompoundTag();
        tag.putByte("potsledge:finish", (byte) 50);
        assertEquals(PotFinish.BARE, PotFinish.read(tag));
        tag.putShort("potsledge:finish", (short) 4914);
        assertEquals(PotFinish.BARE, PotFinish.read(tag));
        tag.putString("potsledge:finish", "4914");
        assertEquals(PotFinish.BARE, PotFinish.read(tag));
        tag.putLong("potsledge:finish", (1L << 32) + 4914);
        assertEquals(PotFinish.BARE, PotFinish.read(tag));
        tag.putDouble("potsledge:finish", 4914.9);
        assertEquals(PotFinish.BARE, PotFinish.read(tag));
    }
}
