package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.PotDecorationRecipe;
import dev.marulabs.potsledge.PotSledge;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.ArmorDyeRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(RecipeHolder.class)
abstract class RecipeHolderMixin {
    // A new serializer would disconnect older clients during registry sync. The vanilla dye recipe
    // carries just the category. The holder supplies the same ID on datapack load and network decode.
    @ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true)
    private static Recipe<?> potDecoration(Recipe<?> recipe, ResourceLocation id, Recipe<?> original) {
        if (recipe instanceof ArmorDyeRecipe dye && id.equals(PotSledge.id("pot_decoration"))) {
            return new PotDecorationRecipe(dye.category(), PotSledge.POT_ITEM);
        }
        return recipe;
    }
}
