package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.PotEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class EntityMixin {
    @Inject(method = "isInWall", at = @At("HEAD"), cancellable = true)
    private void checkPotWallCollision(CallbackInfoReturnable<Boolean> result) {
        if (((Entity) (Object) this).getVehicle() instanceof PotEntity pot) {
            result.setReturnValue(pot.isInWall());
        }
    }
}
