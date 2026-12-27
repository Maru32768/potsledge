package dev.marulabs.potsledge;

import dev.marulabs.potsledge.client.ClientPotController;
import dev.marulabs.potsledge.client.DemoWorld;
import dev.marulabs.potsledge.stage.RouteRecorder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

// Opens the demo course and writes the player's own climb over the route in the file named by
// potsledge.recordClimb. A red square shows while the climb can still be replayed.
public final class ClimbRecording implements ClientModInitializer {
    private boolean opened;

    @Override
    public void onInitializeClient() {
        String target = System.getProperty("potsledge.recordClimb");
        if (target == null) {
            return;
        }
        var recorder = new RouteRecorder(DemoWorld.stage());
        ClientPotController.record(recorder);
        HudRenderCallback.EVENT.register((g, time) -> {
            if (ClientPotController.mounted() != null && recorder.recording()) {
                g.fill(6, 6, 14, 14, 0xffe03030);
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            open(mc);
            try {
                var proven = Path.of("climb.txt");
                if (ClientPotController.mounted() != null && recorder.save(proven)) {
                    Files.copy(proven, Path.of(target), StandardCopyOption.REPLACE_EXISTING);
                    mc.stop();
                }
            } catch (IOException e) {
                throw new IllegalStateException("Could not save the climb", e);
            }
        });
    }

    private void open(Minecraft mc) {
        if (!opened && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            opened = true;
            mc.options.onboardAccessibility = false;
            DemoWorld.create(mc);
        }
    }
}
