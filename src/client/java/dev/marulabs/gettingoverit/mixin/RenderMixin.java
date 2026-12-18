package dev.marulabs.gettingoverit.mixin;

import dev.marulabs.gettingoverit.client.ClientPotController;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class RenderMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void stepFramePhysics(DeltaTracker tracker, boolean renderLevel, CallbackInfo ci) {
        if (renderLevel) ClientPotController.onRenderFrame();
    }
}
