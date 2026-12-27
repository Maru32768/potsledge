package dev.marulabs.potsledge;

import com.mojang.blaze3d.platform.InputConstants;
import dev.marulabs.potsledge.client.ClientPotController;
import dev.marulabs.potsledge.client.DemoWorld;
import dev.marulabs.potsledge.physics.PotPhysicsState;
import dev.marulabs.potsledge.stage.RouteRecorder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.server.MinecraftServer;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

// Opens the demo course and writes the player's own climb over the route in the file named by
// potsledge.recordClimb. A red square shows while the climb can still be replayed, and R takes the pot back to
// where it last stood still, as if nothing had happened since.
public final class ClimbRecording implements ClientModInitializer {
    private boolean opened, backHeld;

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
            boolean back = InputConstants.isKeyDown(mc.getWindow()
                                                      .getWindow(),
                                                    GLFW.GLFW_KEY_R);
            if (back && !backHeld && ClientPotController.active()) {
                var foothold = recorder.goBack();
                if (foothold != null) {
                    goBack(mc.getSingleplayerServer(), foothold);
                }
            }
            backHeld = back;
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

    private static void goBack(MinecraftServer server, PotPhysicsState foothold) {
        server.execute(() -> {
            var player = server.getPlayerList()
                               .getPlayers()
                               .getFirst();
            if (!(player.getVehicle() instanceof PotEntity pot)) {
                return;
            }
            // Mounting again starts a new generation, which drops the states still on their way from where the
            // pot was. The client sees no change of rider, so the correction tells it.
            player.stopRiding();
            pot.setPos(foothold.x(), foothold.v, foothold.z());
            pot.setPlane((float) foothold.plane.yawDeg());
            player.startRiding(pot, true);
            ServerPlayNetworking.send(player,
                                      new PotCorrection(new PotStateSyncC2SPayload(pot.getId(),
                                                                                   pot.generation(),
                                                                                   pot.snapshot(),
                                                                                   PotStateSyncC2SPayload.Layout.PLAIN)));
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
