package dev.marulabs.gettingoverit.mixin;

import dev.marulabs.gettingoverit.client.ClientPotController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;

@Mixin(KeyboardInput.class)
abstract class KeyboardMixin extends Input {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void lockMovement(boolean slow, float speed, CallbackInfo ci) {
        if (ClientPotController.mounted() != null) {
            up = down = left = right = jumping = shiftKeyDown = false;
            leftImpulse = forwardImpulse = 0;
            ci.cancel();
        }
    }
}
