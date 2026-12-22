package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.client.ClientPotController;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class ActionMixin {
    @Unique
    private static void potsledge$release(KeyMapping key) {
        key.setDown(false);
        while (key.consumeClick()) {
        }
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void lockActions(CallbackInfo ci) {
        if (ClientPotController.mounted() == null) {
            return;
        }
        var options = Minecraft.getInstance().options;
        potsledge$release(options.keyDrop);
        potsledge$release(options.keySwapOffhand);
        potsledge$release(options.keyUse);
        potsledge$release(options.keyAttack);
        potsledge$release(options.keyPickItem);
        potsledge$release(options.keyTogglePerspective);
        for (var key : options.keyHotbarSlots) {
            potsledge$release(key);
        }
    }
}
