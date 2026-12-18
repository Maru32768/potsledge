package dev.marulabs.gettingoverit.mixin;

import dev.marulabs.gettingoverit.client.ClientPotController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(MouseHandler.class)
abstract class MouseMixin {
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void steer(double time, CallbackInfo ci) {
        if (ClientPotController.active()) {
            ClientPotController.aim(accumulatedDX, accumulatedDY);
            ci.cancel();
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void zoom(long window, double x, double y, CallbackInfo ci) {
        if (ClientPotController.active()) {
            ClientPotController.zoom(y);
            ci.cancel();
        }
    }
}
