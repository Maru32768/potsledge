package dev.marulabs.gettingoverit.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import dev.marulabs.gettingoverit.PotEntity;

@Mixin(ItemInHandLayer.class)
abstract class HeldItemMixin {
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void hideHeld(LivingEntity player, ItemStack item, ItemDisplayContext context, HumanoidArm arm,
                          PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (player.getVehicle() instanceof PotEntity) ci.cancel();
    }
}
