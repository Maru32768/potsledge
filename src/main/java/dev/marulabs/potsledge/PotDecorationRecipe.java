package dev.marulabs.potsledge;

import dev.marulabs.potsledge.PotDecoration.Material;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.ArmorDyeRecipe;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public final class PotDecorationRecipe extends ArmorDyeRecipe {
    private final Item potItem;

    public PotDecorationRecipe(CraftingBookCategory category, Item potItem) {
        super(category);
        this.potItem = potItem;
    }

    private record Result(ItemStack pot, PotDecoration decoration) {
    }

    private @Nullable Result result(CraftingInput input) {
        if (input.ingredientCount() < 2) {
            return null;
        }
        ItemStack pot = ItemStack.EMPTY;
        Material material = Material.NONE;
        for (var stack : input.items()) {
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.is(potItem)) {
                if (!pot.isEmpty()) {
                    return null;
                }
                pot = stack;
            } else if (material == Material.NONE) {
                material = Material.of(stack.getItem());
                if (material == Material.NONE) {
                    return null;
                }
            } else if (!stack.is(material.item)) {
                return null;
            }
        }
        if (pot.isEmpty()) {
            return null;
        }
        var old = PotDecoration.of(pot);
        int level = input.ingredientCount() - 1 + (old.material() == material ? old.level() : 0);
        if (level > PotDecoration.MAX_LEVEL) {
            return null;
        }
        return new Result(pot, new PotDecoration(material, level));
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return result(input) != null;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        var result = result(input);
        return result == null ? ItemStack.EMPTY : result.decoration.applyTo(result.pot.copyWithCount(1));
    }
}
