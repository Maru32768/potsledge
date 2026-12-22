package dev.marulabs.potsledge.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.marulabs.potsledge.client.ClientPotController;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyMapping.class)
abstract class KeyMappingMixin {
    // Vanilla also binds C to saving creative hotbars and dispatches each key to only one mapping.
    @Inject(method = "click", at = @At("HEAD"), cancellable = true)
    private static void turn(InputConstants.Key key, CallbackInfo ci) {
        if (ClientPotController.queueTurn(key)) {
            ci.cancel();
        }
    }
}
