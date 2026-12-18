package dev.marulabs.gettingoverit.mixin;

import dev.marulabs.gettingoverit.client.ClientPotController;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LevelRenderer.class)
abstract class LevelCullMixin {
    // Vanilla only disables cave occlusion culling inside solid blocks when the spectator flag is true;
    // without this, placing the unclipped fixed camera inside a hillside culls visible chunks in survival/creative.
    @ModifyArg(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;setupRender(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;ZZ)V"
            ),
            index = 3
    )
    private boolean allowSolidBlockCameraOrigin(boolean spectator) {
        return spectator || ClientPotController.mounted() != null;
    }
}
