package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.client.DemoWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.world.level.storage.LevelSummary;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldSelectionList.WorldListEntry.class)
abstract class WorldListEntryMixin {
    @Shadow
    @Final
    LevelSummary summary;

    @Inject(method = "joinWorld", at = @At("HEAD"), cancellable = true)
    private void createDemo(CallbackInfo ci) {
        if (summary instanceof DemoWorld.Summary) {
            DemoWorld.create(Minecraft.getInstance());
            ci.cancel();
        }
    }
}
