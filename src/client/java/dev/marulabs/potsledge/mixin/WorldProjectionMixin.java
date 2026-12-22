package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.client.ClientPotController;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class WorldProjectionMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void keepProjection(DeltaTracker tracker,
                                boolean outline,
                                Camera camera,
                                GameRenderer renderer,
                                LightTexture light,
                                Matrix4f view,
                                Matrix4f projection,
                                CallbackInfo ci) {
        ClientPotController.worldDrawn(camera.getPosition(), projection, view);
    }
}
