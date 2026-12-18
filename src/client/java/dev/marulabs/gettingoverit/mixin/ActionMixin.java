package dev.marulabs.gettingoverit.mixin;

import dev.marulabs.gettingoverit.client.ClientPotController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Minecraft.class)
abstract class ActionMixin {
    @Unique private static void gettingoverit$release(KeyMapping key) {
        key.setDown(false);
        while (key.consumeClick()) {}
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void lockActions(CallbackInfo ci) {
        if (ClientPotController.mounted() == null) return;
        var options = Minecraft.getInstance().options;
        gettingoverit$release(options.keyDrop);
        gettingoverit$release(options.keySwapOffhand);
        gettingoverit$release(options.keyUse);
        gettingoverit$release(options.keyAttack);
        gettingoverit$release(options.keyPickItem);
        gettingoverit$release(options.keyTogglePerspective);
        for (var key : options.keyHotbarSlots) gettingoverit$release(key);
    }
}
