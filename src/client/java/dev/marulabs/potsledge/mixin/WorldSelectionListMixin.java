package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.client.DemoWorld;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.world.level.storage.LevelSummary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@Mixin(WorldSelectionList.class)
abstract class WorldSelectionListMixin {
    @ModifyVariable(method = "fillLevels", at = @At("HEAD"), argsOnly = true)
    private List<LevelSummary> offerDemo(List<LevelSummary> worlds) {
        return DemoWorld.offer(worlds);
    }

    // Without a world the game goes straight to creating one, and nobody would see the demo.
    @Inject(method = "loadLevels", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/worldselection/CreateWorldScreen;openFresh(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/Screen;)V"), cancellable = true)
    private void showEmptyList(CallbackInfoReturnable<CompletableFuture<List<LevelSummary>>> cir) {
        cir.setReturnValue(CompletableFuture.completedFuture(List.of()));
    }
}
