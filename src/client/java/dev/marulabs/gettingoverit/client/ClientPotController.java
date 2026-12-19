package dev.marulabs.gettingoverit.client;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import dev.marulabs.gettingoverit.*;
import dev.marulabs.gettingoverit.physics.*;
import dev.marulabs.gettingoverit.physics.PacketValidation.State;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

public final class ClientPotController implements ClientModInitializer {
    private static final double SMOOTH_TURN_DEG_PER_SEC = 120.0;
    private static final double SMOOTH_ZOOM_RATE = 1.3;
    private static final double MIN_DISTANCE = 2.0, MAX_DISTANCE = 20.0;
    // How far, per block of zoom, the camera may trail the shoulder: about two thirds of the way from the
    // middle of the screen to its top edge at Minecraft's default field of view.
    private static final double MAX_LAG_PER_DISTANCE = .45;
    private static final CameraLag cameraLag = new CameraLag();
    private static final DismountHoldTracker hold = new DismountHoldTracker();

    private static PotEntity driven;
    private static PotPhysicsState state;
    private static KeyMapping left, right, tune;
    private static CameraType previousCamera;
    private static double distance = 6.5;
    private static float viewYaw;
    private static int indicator;
    private static int turn;
    private static int generation;
    private static boolean leftHeld, rightHeld, tuneHeld;

    private static double lastFrameTime;
    private static double accumulator;
    private static double pendingMouseU, pendingMouseV;
    private static int substepsSinceSync;
    private static float syncImpact, syncScrape, syncPot;
    private static int syncStrikeBlock, syncScrapeBlock;
    // Substeps since the driver's own client last played each kind of blow.
    private static int sinceStrike, sinceScrape, sinceLanding;
    private static State prevSubstepPose, currSubstepPose;
    private static List<CollisionWorld.Box> cachedSlice = List.of();
    private static boolean sliceValid;
    private static double sliceU, sliceV;

    @Override public void onInitializeClient() {
        PhysicsConfigStore.load();
        left = register("rotate_plane_left", GLFW.GLFW_KEY_Z);
        right = register("rotate_plane_right", GLFW.GLFW_KEY_C);
        tune = register("open_tuning", GLFW.GLFW_KEY_G);
        PotEntity.clientDriverTick = ClientPotController::tickPot;
        // The camera zooms out past the distance a sound fades to nothing, so the driver's own blows do not fade.
        PotEntity.driverSound = (x, y, z, sound, volume, pitch) -> Minecraft.getInstance().getSoundManager().play(
                new SimpleSoundInstance(sound.getLocation(), SoundSource.PLAYERS, volume, pitch,
                        SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, x, y, z, false));
        EntityRendererRegistry.register(GettingOverIt.POT, PotEntityRenderer::new);
        ClientTickEvents.END_CLIENT_TICK.register(ClientPotController::syncMountedState);
        HudRenderCallback.EVENT.register((g, time) -> draw(g, time.getGameTimeDeltaPartialTick(false)));
        ClientPlayNetworking.registerGlobalReceiver(PotCorrection.TYPE, (packet, context) -> {
            var update = packet.snapshot();
            if (driven != null && driven == mounted() && update.entityId() == driven.getId()) {
                generation = update.generation();
                reset(update.state());
                driven.applyClientFramePose(currSubstepPose, Minecraft.getInstance().player);
                cameraLag.retarget(driven.getX(), driven.getY() + PotPhysicsState.SHOULDER, driven.getZ());
            }
        });
    }

    private static KeyMapping register(String name, int key) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key.getting-over-it-with-minecraft." + name,
                key, "key.categories.getting-over-it-with-minecraft"));
    }

    public static PotEntity mounted() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof PotEntity pot ? pot : null;
    }

    public static boolean active() {
        return mounted() != null && Minecraft.getInstance().screen == null;
    }

    private static State capturePose(float impact, float scrape, int block, float potSpeed) {
        float clampedAngle = Mth.clamp((float) state.angle, -(float) Math.PI, (float) Math.PI);
        return new State(state.x(), state.v, state.z(), (float) state.plane.yawDeg(),
                clampedAngle, state.clampedLength(), (float) state.targetU, (float) state.targetV,
                Mth.clamp(impact, 0f, 160f), Mth.clamp(scrape, 0f, 160f), block, Mth.clamp(potSpeed, 0f, 160f),
                (float) state.tilt);
    }

    private static State capturePose() {
        return capturePose(0, 0, 0, 0);
    }

    private static State interpolatePose(State a, State b, float alpha) {
        float yaw = a.yaw() + alpha * Mth.wrapDegrees(b.yaw() - a.yaw());
        float angle = a.angle() + alpha * (float) Math.IEEEremainder(b.angle() - a.angle(), Math.PI * 2);
        return new State(
                Mth.lerp(alpha, a.x(), b.x()),
                Mth.lerp(alpha, a.y(), b.y()),
                Mth.lerp(alpha, a.z(), b.z()),
                (float) PotPhysicsState.normalizeYaw(yaw),
                angle,
                Mth.lerp(alpha, a.length(), b.length()),
                (float) state.targetU,
                (float) state.targetV,
                0, 0, 0, 0, Mth.lerp(alpha, a.tilt(), b.tilt()));
    }

    private static List<CollisionWorld.Box> frameSlice(Minecraft mc, PotEntity pot, PotPhysicsState target) {
        // The slice spans 4.1 blocks around the shoulder; within a block of travel it still holds the full reach,
        // but a fast fall in one slow frame would leave it.
        if (!sliceValid || Math.abs(target.u - sliceU) > 1 || Math.abs(target.v - sliceV) > 1) {
            cachedSlice = collision(mc.level, pot).slice(target);
            sliceU = target.u;
            sliceV = target.v;
            sliceValid = true;
        }
        return cachedSlice;
    }

    private static LevelCollisionAdapter collision(Level level, PotEntity pot) {
        return new LevelCollisionAdapter(level, pot, PhysicsConfigStore.current(), PhysicsConfigStore.surfaces());
    }

    private static void reset(State data) {
        state = new PotPhysicsState(data.x(), data.y(), data.z(), data.yaw());
        state.length = Mth.clamp(data.length(), PotPhysicsState.MIN, PotPhysicsState.MAX);
        state.angle = data.angle();
        state.tilt = Mth.clamp(data.tilt(), -PotPhysicsState.MAX_TILT, PotPhysicsState.MAX_TILT);
        state.aim(data.targetU(), data.targetV());
        sliceValid = false;
        HammerPhysics.fitToPlane(state, collision(driven.level(), driven));
        viewYaw = (float) state.plane.yawDeg();
        accumulator = 0;
        pendingMouseU = pendingMouseV = 0;
        substepsSinceSync = 0;
        syncImpact = syncScrape = syncPot = 0;
        syncStrikeBlock = syncScrapeBlock = 0;
        lastFrameTime = Blaze3D.getTime();
        prevSubstepPose = currSubstepPose = capturePose();
    }

    public static void aim(double dx, double dy) {
        if (state == null) return;
        pendingMouseU += dx;
        pendingMouseV -= dy;
    }

    public static void zoom(double steps) {
        distance = Mth.clamp(distance - steps * .5, MIN_DISTANCE, MAX_DISTANCE);
    }

    public static boolean isTuningKey(int keyCode, int scanCode) {
        return tune != null && tune.matches(keyCode, scanCode);
    }

    public static boolean isTuningPhysicalDown() {
        return tune != null && isPhysicalDown(Minecraft.getInstance(), tune);
    }

    public static void markTuningHeld() {
        tuneHeld = true;
    }

    public static boolean queueTurn(InputConstants.Key key) {
        Minecraft mc = Minecraft.getInstance();
        if (tune != null && mc.screen == null && mc.player != null && key.equals(KeyBindingHelper.getBoundKeyOf(tune))) {
            if (!tuneHeld) {
                tuneHeld = true;
                mc.setScreen(new PhysicsTuningScreen());
            }
            return true;
        }
        if (left == null || right == null || !active()) return false;
        if (key.equals(KeyBindingHelper.getBoundKeyOf(left))) {
            if (!leftHeld) {
                leftHeld = true;
                turn = -1;
            }
            return true;
        }
        if (key.equals(KeyBindingHelper.getBoundKeyOf(right))) {
            if (!rightHeld) {
                rightHeld = true;
                turn = 1;
            }
            return true;
        }
        return false;
    }

    private static boolean isPhysicalDown(Minecraft mc, KeyMapping mapping) {
        var key = KeyBindingHelper.getBoundKeyOf(mapping);
        long handle = mc.getWindow().getWindow();
        return switch (key.getType()) {
            case KEYSYM -> key.getValue() >= 0 && InputConstants.isKeyDown(handle, key.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(handle, key.getValue()) == GLFW.GLFW_PRESS;
            default -> mapping.isDown();
        };
    }

    private static void attach(Minecraft mc, PotEntity pot) {
        if (driven != null && previousCamera != null) mc.options.setCameraType(previousCamera);
        driven = pot;
        generation = pot.generation();
        indicator = 0;
        turn = 0;
        leftHeld = rightHeld = false;
        hold.update(false);
        previousCamera = mc.options.getCameraType();
        sinceStrike = sinceScrape = sinceLanding = PotEntity.SCRAPE_GAP * HammerPhysics.STEPS;
        reset(pot.snapshot());
        pot.applyClientFramePose(currSubstepPose, mc.player);
        cameraLag.snap(pot.getX(), pot.getY() + PotPhysicsState.SHOULDER, pot.getZ());
        mc.player.stopUsingItem();
        mc.gameMode.stopDestroyBlock();
        mc.gui.setOverlayMessage(Component.translatable("message.getting-over-it-with-minecraft.dismount",
                mc.options.keyShift.getTranslatedKeyMessage(),
                tune.getTranslatedKeyMessage()), false);
    }

    private static void detach(Minecraft mc) {
        if (driven != null && previousCamera != null) mc.options.setCameraType(previousCamera);
        driven = null;
        state = null;
        prevSubstepPose = currSubstepPose = null;
        pendingMouseU = pendingMouseV = 0;
        cachedSlice = List.of();
        sliceValid = false;
        indicator = 0;
        turn = 0;
        leftHeld = rightHeld = false;
        hold.update(false);
    }

    private static void syncMountedState(Minecraft mc) {
        if (tune != null && !isPhysicalDown(mc, tune)) tuneHeld = false;
        if (driven != null && mounted() != driven) detach(mc);
    }

    public static void onRenderFrame() {
        Minecraft mc = Minecraft.getInstance();
        PotEntity pot = mounted();
        if (pot == null || mc.level == null) {
            if (driven != null) detach(mc);
            return;
        }
        if (driven != pot) attach(mc, pot);
        double now = Blaze3D.getTime();
        double dt = Mth.clamp(now - lastFrameTime, 0, .1);
        lastFrameTime = now;
        if (!isPhysicalDown(mc, left)) leftHeld = false;
        if (!isPhysicalDown(mc, right)) rightHeld = false;
        if (tune != null && !isPhysicalDown(mc, tune)) tuneHeld = false;
        if (mc.isPaused()) {
            turn = 0;
            pendingMouseU = pendingMouseV = 0;
            return;
        }
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        sliceValid = false;

        int cardinal = turn;
        turn = 0;
        double smoothDelta = 0;
        if (active()) {
            int zoomDir = (isPhysicalDown(mc, mc.options.keyDown) ? 1 : 0)
                    - (isPhysicalDown(mc, mc.options.keyUp) ? 1 : 0);
            if (zoomDir != 0) {
                distance = Mth.clamp(distance * Math.exp(zoomDir * SMOOTH_ZOOM_RATE * dt), MIN_DISTANCE, MAX_DISTANCE);
            }
            if (isPhysicalDown(mc, mc.options.keyLeft)) smoothDelta -= SMOOTH_TURN_DEG_PER_SEC * dt;
            if (isPhysicalDown(mc, mc.options.keyRight)) smoothDelta += SMOOTH_TURN_DEG_PER_SEC * dt;
        }
        if (active() && (cardinal != 0 || Math.abs(smoothDelta) > 1e-6)) {
            if (cardinal != 0) state.snapCardinal(cardinal);
            else state.rotateDegrees(smoothDelta);
            sliceValid = false;
            HammerPhysics.fitToPlane(state, s -> frameSlice(mc, pot, s));
            prevSubstepPose = currSubstepPose = capturePose();
            indicator = 20;
        }

        float blend = 1f - (float) Math.exp(-22.0 * dt);
        viewYaw = (float) PotPhysicsState.normalizeYaw(
                viewYaw + Mth.wrapDegrees((float) state.plane.yawDeg() - viewYaw) * blend);

        accumulator += dt;
        int steps = (int) (accumulator / HammerPhysics.STEP_DT);
        double stepMu = 0, stepMv = 0;
        if (steps > 0) {
            if (active()) {
                stepMu = pendingMouseU / steps;
                stepMv = pendingMouseV / steps;
            }
            pendingMouseU = pendingMouseV = 0;
        }
        PhysicsParams params = PhysicsConfigStore.current();
        for (int i = 0; i < steps; i++) {
            accumulator -= HammerPhysics.STEP_DT;
            prevSubstepPose = currSubstepPose;
            var hit = HammerPhysics.substep(state, frameSlice(mc, pot, state), stepMu, stepMv, params);
            effects(mc, pot, hit);
            if (hit.speed() > syncImpact) {
                syncImpact = hit.speed();
                syncStrikeBlock = hit.strikeBlock();
            }
            if (hit.scrape() > syncScrape) {
                syncScrape = hit.scrape();
                syncScrapeBlock = hit.scrapeBlock();
            }
            syncPot = Math.max(syncPot, hit.potSpeed());
            currSubstepPose = capturePose();
            if (++substepsSinceSync >= HammerPhysics.STEPS) {
                // The server sounds a strike in preference to a scrape, so the block goes with that choice.
                int block = syncImpact >= PotEntity.STRIKE ? syncStrikeBlock : syncScrapeBlock;
                var layout = PotStateSyncC2SPayload.Layout.PLAIN;
                for (var newer : PotStateSyncC2SPayload.Layout.values()) {
                    if (ClientPlayNetworking.canSend(newer.type)) layout = newer;
                }
                ClientPlayNetworking.send(new PotStateSyncC2SPayload(pot.getId(), generation,
                        capturePose(syncImpact, syncScrape, block, syncPot), layout));
                substepsSinceSync = 0;
                syncImpact = syncScrape = syncPot = 0;
                syncStrikeBlock = syncScrapeBlock = 0;
            }
        }

        float alpha = Mth.clamp((float) (accumulator / HammerPhysics.STEP_DT), 0f, 1f);
        pot.applyClientFramePose(interpolatePose(prevSubstepPose, currSubstepPose, alpha), mc.player);
        // Turning the plane keeps the shoulder where it is, so the lag carries on through it.
        cameraLag.follow(pot.getX(), pot.getY() + PotPhysicsState.SHOULDER, pot.getZ(), params.cameraFollow(), dt,
                MAX_LAG_PER_DISTANCE * distance);
    }

    // The server plays these for everyone else, a sync later; the driver hears them as they happen.
    private static void effects(Minecraft mc, PotEntity pot, HammerPhysics.Impact hit) {
        sinceStrike++;
        sinceScrape++;
        sinceLanding++;
        boolean strike = hit.speed() >= PotEntity.STRIKE && sinceStrike >= PotEntity.STRIKE_GAP * HammerPhysics.STEPS;
        if (strike || hit.speed() < PotEntity.STRIKE && hit.scrape() >= PotEntity.SCRAPE
                && sinceScrape >= PotEntity.SCRAPE_GAP * HammerPhysics.STEPS) {
            if (strike) sinceStrike = 0;
            else sinceScrape = 0;
            double reach = state.shoulderU() + state.headRelU();
            pot.headEffect(mc.player, state.x() + reach * state.plane.ux(), state.headV(),
                    state.z() + reach * state.plane.uz(), strike ? hit.speed() : 0, strike ? hit.strikeBlock() : hit.scrapeBlock());
        }
        if (hit.potSpeed() >= PotEntity.LANDING && sinceLanding >= PotEntity.LANDING_GAP * HammerPhysics.STEPS) {
            sinceLanding = 0;
            pot.landingEffect(mc.player, state.x(), state.v, state.z(), hit.potSpeed());
        }
    }

    private static void tickPot(PotEntity pot) {
        Minecraft mc = Minecraft.getInstance();
        if (mounted() != pot) {
            if (driven != null) detach(mc);
            return;
        }
        if (driven != pot || Blaze3D.getTime() - lastFrameTime > .06) onRenderFrame();
        if (mc.isPaused()) return;
        if (hold.update(active() && isPhysicalDown(mc, mc.options.keyShift))) {
            ClientPlayNetworking.send(new PotDismountC2SPayload(pot.getId()));
            return;
        }
        if (indicator > 0) indicator--;
    }

    public static float yaw(float partial) { return viewYaw; }

    public static Vec3 camera(PotEntity pot, float partial) {
        var plane = new PlaneBasis(yaw(partial));
        var start = driven == pot ? new Vec3(cameraLag.x(), cameraLag.y(), cameraLag.z())
                : pot.getPosition(partial).add(0, PotPhysicsState.SHOULDER, 0);
        return start.add(plane.nx() * distance, 0, plane.nz() * distance);
    }

    private static void draw(GuiGraphics g, float partial) {
        if (state == null || driven != mounted() || !active()) return;
        Minecraft mc = Minecraft.getInstance();
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        // The camera trails the shoulder, so the cursor is projected from where it is in the world.
        var view = new PlaneBasis(yaw(partial));
        var eye = camera(driven, partial);
        var shoulder = driven.getPosition(partial).add(0, PotPhysicsState.SHOULDER, 0);
        double along = PotPhysicsState.SHOULDER * Math.sin(driven.tilt(partial)) + state.targetU;
        double rx = shoulder.x + along * state.plane.ux() - eye.x, ry = shoulder.y + state.targetV - eye.y;
        double rz = shoulder.z + along * state.plane.uz() - eye.z;
        double depth = -(rx * view.nx() + rz * view.nz());
        if (depth > .05) {
            double scale = cy / (depth * Math.tan(Math.toRadians(mc.options.fov().get()) * .5));
            int x = cx + (int) Math.round(scale * (rx * view.ux() + rz * view.uz()));
            int y = cy - (int) Math.round(scale * ry);
            for (int i : new int[]{-4, 2}) {
                g.fill(x + i, y, x + i + 3, y + 1, 0xdfffdc86);
                g.fill(x, y + i, x + 1, y + i + 3, 0xdfffdc86);
            }
        }
        if (hold.progress() > 0) {
            g.fill(cx - 31, cy + 23, cx + 31, cy + 28, 0xbb14171a);
            g.fill(cx - 30, cy + 24, cx - 30 + (int) (60 * hold.progress()), cy + 27, 0xffffc36b);
        }
        if (indicator > 0) {
            int displayDeg = Math.floorMod((int) Math.round(state.plane.yawDeg()), 360);
            g.drawCenteredString(mc.font, displayDeg + "°", cx, cy - 34, 0xffffdc86);
        }
    }
}
