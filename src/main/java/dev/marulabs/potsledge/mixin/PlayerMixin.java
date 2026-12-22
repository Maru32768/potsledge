package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.PotEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class PlayerMixin {
    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void requireHold(CallbackInfoReturnable<Boolean> result) {
        if (((Player) (Object) this).getVehicle() instanceof PotEntity) {
            result.setReturnValue(false);
        }
    }
}
