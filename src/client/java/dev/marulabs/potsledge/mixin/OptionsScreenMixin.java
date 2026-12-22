package dev.marulabs.potsledge.mixin;

import dev.marulabs.potsledge.client.PhysicsTuningScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LayoutSettings;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(OptionsScreen.class)
abstract class OptionsScreenMixin {
    @ModifyArg(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/layouts/HeaderAndFooterLayout;addToContents(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
    private LayoutElement addSettingsButton(LayoutElement vanilla) {
        var column = LinearLayout.vertical();
        column.addChild(vanilla);
        column.addChild(Button.builder(PhysicsTuningScreen.text("options_button"),
                                       button -> Minecraft.getInstance()
                                                          .setScreen(new PhysicsTuningScreen((Screen) (Object) this)))
                              .width(308)
                              .build(),
                        LayoutSettings::alignHorizontallyCenter);
        return column;
    }
}
