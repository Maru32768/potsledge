package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.client.ClientPotController;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    private boolean detached;

    @Inject(method = "setup", at = @At("TAIL"))
    private void sideView(BlockGetter level,
                          Entity entity,
                          boolean third,
                          boolean reverse,
                          float partial,
                          CallbackInfo ci) {
        if (entity.getVehicle() instanceof PotEntity pot && pot == ClientPotController.mounted()) {
            // Error Prone cannot see vanilla's reads of this shadow and flags a write-only field as unused.
            if (!detached) {
                detached = true;
            }
            setRotation(ClientPotController.yaw(partial) + 180, 0);
            setPosition(ClientPotController.camera(pot, partial));
        }
    }

    @Inject(method = "getFluidInCamera", at = @At("HEAD"), cancellable = true)
    private void clearSideViewFluidFog(CallbackInfoReturnable<FogType> cir) {
        if (ClientPotController.mounted() != null) {
            cir.setReturnValue(FogType.NONE);
        }
    }
}
