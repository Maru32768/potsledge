package dev.marulabs.potsledge.client;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import dev.marulabs.potsledge.*;
import dev.marulabs.potsledge.physics.*;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PacketValidation.Strike;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public final class ClientPotController implements ClientModInitializer {
    private static final double SMOOTH_TURN_DEG_PER_SEC = 120.0;
    private static final double SMOOTH_ZOOM_RATE = 1.3;
    private static final double MIN_DISTANCE = 2.0, MAX_DISTANCE = 20.0;
    // How far, per block of zoom, the camera may trail the shoulder: about two thirds of the way from the
    // middle of the screen to its top edge at Minecraft's default field of view.
    private static final double MAX_LAG_PER_DISTANCE = .45;
    private static final CameraLag cameraLag = new CameraLag();
    // How fast the lag is cut back once terrain would hide the shoulder from the trailing camera, and given
    // back once it would not (1/s).
    private static final double HIDE_RATE = 30, SHOW_RATE = 4;
    // The share of the lag the camera shows, and the point it looks from before stepping back by the zoom.
    private static double lagReach = 1;
    private static Vec3 cameraPoint = Vec3.ZERO;
    // The world's own projection from the last frame drawn, which takes in the field of view as it changes
    // and the view's bobbing and shaking, and the camera position it projects from.
    private static final Matrix4f worldProjection = new Matrix4f();
    private static @Nullable Vec3 worldEye;
    private static final DismountHoldTracker hold = new DismountHoldTracker();

    private static @Nullable PotEntity driven;
    private static @Nullable PotPhysicsState state;
    private static @Nullable KeyMapping left, right, tune, blockSurfaces;
    private static @Nullable CameraType previousCamera;
    private static double distance = 6.5;
    private static float viewYaw;
    private static int indicator;
    private static int turn;
    private static int generation;
    private static boolean leftHeld, rightHeld, tuneHeld, blockSurfacesHeld;

    private static double lastFrameTime;
    private static double accumulator;
    private static double pendingMouseU, pendingMouseV;
    private static int substepsSinceSync;
    private static float syncImpact, syncScrape, syncPot;
    private static @Nullable Strike syncStrike;
    private static int syncStrikeBlock, syncScrapeBlock;
    // Substeps since the driver's own client last played each kind of blow.
    private static int sinceStrike, sinceScrape, sinceLanding;
    private static @Nullable State prevSubstepPose, currSubstepPose;
    private static List<CollisionWorld.Box> cachedSlice = List.of();
    private static boolean sliceValid;
    private static double sliceU, sliceV;

    @Override
    public void onInitializeClient() {
        PhysicsConfigStore.load();
        PhysicsConfigStore.patchSender = (id, patch) -> {
            if (Minecraft.getInstance()
                         .getConnection() != null
                    && ClientPlayNetworking.canSend(PhysicsRulesPatchC2SPayload.TYPE)) {
                ClientPlayNetworking.send(new PhysicsRulesPatchC2SPayload(id, patch));
            }
        };
        ClientPlayNetworking.registerGlobalReceiver(PhysicsRulesS2CPayload.TYPE,
                                                    (packet, context) -> PhysicsConfigStore.receive(packet.answered(),
                                                                                                    packet.canEdit(),
                                                                                                    packet.rules()));
        // A proxy moves its players between servers without a disconnect, so joining clears the last one's rules too.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> PhysicsConfigStore.leave());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(PhysicsConfigStore::leave));
        left = register("rotate_plane_left", GLFW.GLFW_KEY_Z);
        right = register("rotate_plane_right", GLFW.GLFW_KEY_C);
        tune = register("open_tuning", GLFW.GLFW_KEY_G);
        blockSurfaces = register("open_block_surfaces", InputConstants.UNKNOWN.getValue());
        PotEntity.clientDriverTick = ClientPotController::tickPot;
        // The camera zooms out past the distance a sound fades to nothing, so the driver's own blows do not fade.
        PotEntity.driverSound = (x, y, z, sound, volume, pitch) -> Minecraft.getInstance()
                                                                            .getSoundManager()
                                                                            .play(new SimpleSoundInstance(sound.getLocation(),
                                                                                                          SoundSource.PLAYERS,
                                                                                                          volume * (float) PhysicsConfigStore.current()
                                                                                                                                             .soundVolume() / 100,
                                                                                                          pitch,
                                                                                                          SoundInstance.createUnseededRandom(),
                                                                                                          false,
                                                                                                          0,
                                                                                                          SoundInstance.Attenuation.NONE,
                                                                                                          x,
                                                                                                          y,
                                                                                                          z,
                                                                                                          false));
        EntityRendererRegistry.register(PotSledge.POT, PotEntityRenderer::new);
        PotEntityRenderer.registerItemRenderer();
        ClientTickEvents.END_CLIENT_TICK.register(ClientPotController::syncMountedState);
        HudRenderCallback.EVENT.register((g, time) -> draw(g, time.getGameTimeDeltaPartialTick(false)));
        ClientPlayNetworking.registerGlobalReceiver(PotCorrection.TYPE, (packet, context) -> {
            var update = packet.snapshot();
            if (driven != null && driven == mounted() && update.entityId() == driven.getId()) {
                generation = update.generation();
                var pose = reset(driven, update.state());
                driven.applyClientFramePose(pose, Minecraft.getInstance().player);
                var shoulder = driven.shoulder(driven.position(), driven.tilt());
                cameraLag.retarget(shoulder.x, shoulder.y, shoulder.z);
            }
        });
    }

    private static KeyMapping register(String name, int key) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key.potsledge." + name,
                                                                  key,
                                                                  "key.categories.potsledge"));
    }

    public static @Nullable PotEntity mounted() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof PotEntity pot ? pot : null;
    }

    public static boolean active() {
        return mounted() != null && Minecraft.getInstance().screen == null;
    }

    private static State capturePose(PotPhysicsState state,
                                     float impact,
                                     float scrape,
                                     int block,
                                     float potSpeed,
                                     @Nullable Strike strike) {
        float clampedAngle = Mth.clamp((float) state.angle, -(float) Math.PI, (float) Math.PI);
        return new State(state.x(),
                         state.v,
                         state.z(),
                         (float) state.plane.yawDeg(),
                         clampedAngle,
                         state.clampedLength(),
                         (float) state.targetU,
                         (float) state.targetV,
                         Mth.clamp(impact, 0f, 160f),
                         Mth.clamp(scrape, 0f, 160f),
                         block,
                         Mth.clamp(potSpeed, 0f, 160f),
                         (float) state.tilt,
                         strike);
    }

    private static State capturePose(PotPhysicsState state) {
        return capturePose(state, 0, 0, 0, 0, null);
    }

    private static State interpolatePose(PotPhysicsState state, State a, State b, float alpha) {
        float yaw = a.yaw() + alpha * Mth.wrapDegrees(b.yaw() - a.yaw());
        float angle = a.angle() + alpha * (float) Math.IEEEremainder(b.angle() - a.angle(), Math.PI * 2);
        return new State(Mth.lerp(alpha, a.x(), b.x()),
                         Mth.lerp(alpha, a.y(), b.y()),
                         Mth.lerp(alpha, a.z(), b.z()),
                         (float) PotPhysicsState.normalizeYaw(yaw),
                         angle,
                         Mth.lerp(alpha, a.length(), b.length()),
                         (float) state.targetU,
                         (float) state.targetV,
                         0,
                         0,
                         0,
                         0,
                         Mth.lerp(alpha, a.tilt(), b.tilt()));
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

    private static State reset(PotEntity pot, State data) {
        state = new PotPhysicsState(data.x(), data.y(), data.z(), data.yaw());
        state.length = Mth.clamp(data.length(), PotPhysicsState.MIN, PotPhysicsState.MAX);
        state.angle = data.angle();
        state.tilt = Mth.clamp(data.tilt(), -PotPhysicsState.MAX_TILT, PotPhysicsState.MAX_TILT);
        state.aim(data.targetU(), data.targetV());
        sliceValid = false;
        HammerPhysics.fitToPlane(state, collision(pot.level(), pot));
        viewYaw = (float) state.plane.yawDeg();
        accumulator = 0;
        pendingMouseU = pendingMouseV = 0;
        substepsSinceSync = 0;
        syncImpact = syncScrape = syncPot = 0;
        syncStrike = null;
        syncStrikeBlock = syncScrapeBlock = 0;
        lastFrameTime = Blaze3D.getTime();
        prevSubstepPose = currSubstepPose = capturePose(state);
        return currSubstepPose;
    }

    public static void aim(double dx, double dy) {
        if (state == null) {
            return;
        }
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
        if (tune != null && mc.screen == null && mc.player != null
                && key.equals(KeyBindingHelper.getBoundKeyOf(tune))) {
            if (!tuneHeld) {
                tuneHeld = true;
                mc.setScreen(new PhysicsTuningScreen(null));
            }
            return true;
        }
        if (blockSurfaces != null && mc.screen == null && mc.player != null && !key.equals(InputConstants.UNKNOWN)
                && key.equals(KeyBindingHelper.getBoundKeyOf(blockSurfaces))) {
            if (!blockSurfacesHeld) {
                blockSurfacesHeld = true;
                mc.setScreen(new BlockSurfaceScreen(null));
            }
            return true;
        }
        if (left == null || right == null || !active()) {
            return false;
        }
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
        long handle = mc.getWindow()
                        .getWindow();
        return switch (key.getType()) {
            case KEYSYM -> key.getValue() >= 0 && InputConstants.isKeyDown(handle, key.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(handle, key.getValue()) == GLFW.GLFW_PRESS;
            case SCANCODE -> mapping.isDown();
        };
    }

    private static void attach(Minecraft mc, PotEntity pot, KeyMapping tuningKey) {
        if (driven != null && previousCamera != null) {
            mc.options.setCameraType(previousCamera);
        }
        driven = pot;
        generation = pot.generation();
        indicator = 0;
        turn = 0;
        leftHeld = rightHeld = false;
        hold.update(false);
        previousCamera = mc.options.getCameraType();
        sinceStrike = sinceScrape = sinceLanding = PotEntity.SCRAPE_GAP * HammerPhysics.STEPS;
        var pose = reset(pot, pot.snapshot());
        pot.applyClientFramePose(pose, mc.player);
        var shoulder = pot.shoulder(pot.position(), pot.tilt());
        cameraLag.snap(shoulder.x, shoulder.y, shoulder.z);
        cameraPoint = new Vec3(cameraLag.x(), cameraLag.y(), cameraLag.z());
        lagReach = 1;
        mc.player.stopUsingItem();
        mc.gameMode.stopDestroyBlock();
        mc.gui.setOverlayMessage(Component.translatable("message.potsledge.dismount",
                                                        mc.options.keyShift.getTranslatedKeyMessage(),
                                                        tuningKey.getTranslatedKeyMessage()),
                                 false);
    }

    private static void detach(Minecraft mc) {
        if (driven != null && previousCamera != null) {
            mc.options.setCameraType(previousCamera);
        }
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
        if (tune != null && !isPhysicalDown(mc, tune)) {
            tuneHeld = false;
        }
        if (blockSurfaces != null && !isPhysicalDown(mc, blockSurfaces)) {
            blockSurfacesHeld = false;
        }
        if (driven != null && mounted() != driven) {
            detach(mc);
        }
    }

    public static void onRenderFrame() {
        Minecraft mc = Minecraft.getInstance();
        PotEntity pot = mounted();
        if (pot == null || mc.level == null) {
            if (driven != null) {
                detach(mc);
            }
            return;
        }
        if (left == null || right == null || tune == null) {
            return;
        }
        if (driven != pot) {
            attach(mc, pot, tune);
        }
        if (state == null || prevSubstepPose == null || currSubstepPose == null) {
            return;
        }
        double now = Blaze3D.getTime();
        double dt = Mth.clamp(now - lastFrameTime, 0, .1);
        lastFrameTime = now;
        if (!isPhysicalDown(mc, left)) {
            leftHeld = false;
        }
        if (!isPhysicalDown(mc, right)) {
            rightHeld = false;
        }
        if (tune != null && !isPhysicalDown(mc, tune)) {
            tuneHeld = false;
        }
        if (blockSurfaces != null && !isPhysicalDown(mc, blockSurfaces)) {
            blockSurfacesHeld = false;
        }
        if (mc.isPaused()) {
            turn = 0;
            pendingMouseU = pendingMouseV = 0;
            return;
        }
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        sliceValid = false;

        int cardinal = turn;
        turn = 0;
        double smoothTurn = 0;
        if (active()) {
            int zoomDir = (isPhysicalDown(mc, mc.options.keyDown) ? 1 : 0)
                    - (isPhysicalDown(mc, mc.options.keyUp) ? 1 : 0);
            if (zoomDir != 0) {
                distance = Mth.clamp(distance * Math.exp(zoomDir * SMOOTH_ZOOM_RATE * dt), MIN_DISTANCE, MAX_DISTANCE);
            }
            if (isPhysicalDown(mc, mc.options.keyLeft)) {
                smoothTurn -= SMOOTH_TURN_DEG_PER_SEC;
            }
            if (isPhysicalDown(mc, mc.options.keyRight)) {
                smoothTurn += SMOOTH_TURN_DEG_PER_SEC;
            }
        }
        if (active() && cardinal != 0) {
            state.snapCardinal(cardinal);
            sliceValid = false;
            HammerPhysics.fitToPlane(state, s -> frameSlice(mc, pot, s));
            prevSubstepPose = currSubstepPose = capturePose(state);
            indicator = 20;
        }

        float blend = 1f - (float) Math.exp(-22.0 * dt);
        viewYaw = (float) PotPhysicsState.normalizeYaw(viewYaw
                + Mth.wrapDegrees((float) state.plane.yawDeg() - viewYaw) * blend);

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
            if (smoothTurn != 0) {
                // A turn takes away the part of the speed and of the lean that points across the new plane,
                // so it is made a substep at a time: slices as long as the frame would take a different
                // amount at each frame rate.
                state.rotateDegrees(smoothTurn * HammerPhysics.STEP_DT);
                sliceValid = false;
                HammerPhysics.fitToPlane(state, s -> frameSlice(mc, pot, s));
                currSubstepPose = capturePose(state);
                indicator = 20;
            }
            prevSubstepPose = currSubstepPose;
            var hit = HammerPhysics.substep(state, frameSlice(mc, pot, state), stepMu, stepMv, params);
            effects(mc, pot, state, hit);
            if (hit.speed() > syncImpact) {
                syncImpact = hit.speed();
                syncStrikeBlock = hit.strikeBlock();
                if (syncImpact >= PotEntity.STRIKE) {
                    syncStrike = Strike.at(state, substepsSinceSync + 1);
                }
            }
            if (hit.scrape() > syncScrape) {
                syncScrape = hit.scrape();
                syncScrapeBlock = hit.scrapeBlock();
            }
            syncPot = Math.max(syncPot, hit.potSpeed());
            currSubstepPose = capturePose(state);
            if (++substepsSinceSync >= HammerPhysics.STEPS) {
                // The server sounds a strike in preference to a scrape, so the block goes with that choice.
                int block = syncImpact >= PotEntity.STRIKE ? syncStrikeBlock : syncScrapeBlock;
                var layout = PotStateSyncC2SPayload.Layout.PLAIN;
                for (var newer : PotStateSyncC2SPayload.Layout.values()) {
                    if (ClientPlayNetworking.canSend(newer.type)) {
                        layout = newer;
                    }
                }
                ClientPlayNetworking.send(new PotStateSyncC2SPayload(pot.getId(),
                                                                     generation,
                                                                     capturePose(state,
                                                                                 syncImpact,
                                                                                 syncScrape,
                                                                                 block,
                                                                                 syncPot,
                                                                                 syncStrike),
                                                                     layout));
                substepsSinceSync = 0;
                syncImpact = syncScrape = syncPot = 0;
                syncStrike = null;
                syncStrikeBlock = syncScrapeBlock = 0;
            }
        }

        float alpha = Mth.clamp((float) (accumulator / HammerPhysics.STEP_DT), 0f, 1f);
        pot.applyClientFramePose(interpolatePose(state, prevSubstepPose, currSubstepPose, alpha), mc.player);
        // Turning the plane keeps an upright pot's shoulder where it is, so the lag carries on through it.
        var shoulder = pot.shoulder(pot.position(), pot.tilt());
        cameraLag.follow(shoulder.x,
                         shoulder.y,
                         shoulder.z,
                         params.cameraFollow(),
                         dt,
                         MAX_LAG_PER_DISTANCE * distance);
        var lag = new Vec3(cameraLag.x(), cameraLag.y(), cameraLag.z()).subtract(shoulder);
        var view = new PlaneBasis(viewYaw);
        double want = clearReach(mc, shoulder, lag, new Vec3(view.nx() * distance, 0, view.nz() * distance));
        lagReach += (want - lagReach) * -Math.expm1(-(want < lagReach ? HIDE_RATE : SHOW_RATE) * dt);
        cameraPoint = shoulder.add(lag.scale(lagReach));
    }

    // The largest share of the lag from which the shoulder is in sight. Only the lag is held to blame: where a
    // fixed camera could not see the shoulder either, the whole lag stays.
    private static double clearReach(Minecraft mc, Vec3 shoulder, Vec3 lag, Vec3 back) {
        if (lag.lengthSqr() < 1e-4 || !hidden(mc,
                                              shoulder.add(lag)
                                                      .add(back),
                                              shoulder)
                || hidden(mc, shoulder.add(back), shoulder)) {
            return 1;
        }
        for (double share = .75; share > 0; share -= .25) {
            if (!hidden(mc,
                        shoulder.add(lag.scale(share))
                                .add(back),
                        shoulder)) {
                return share;
            }
        }
        return 0;
    }

    private static boolean hidden(Minecraft mc, Vec3 eye, Vec3 shoulder) {
        return mc.level.clip(new ClipContext(eye,
                                             shoulder,
                                             ClipContext.Block.VISUAL,
                                             ClipContext.Fluid.NONE,
                                             mc.player))
                       .getType() != HitResult.Type.MISS;
    }

    public static void worldDrawn(Vec3 eye, Matrix4f projection, Matrix4f view) {
        worldEye = eye;
        worldProjection.set(projection)
                       .mul(view);
    }

    // The server plays these for everyone else, a sync later; the driver hears them as they happen.
    private static void effects(Minecraft mc, PotEntity pot, PotPhysicsState state, HammerPhysics.Impact hit) {
        sinceStrike++;
        sinceScrape++;
        sinceLanding++;
        boolean strike = hit.speed() >= PotEntity.STRIKE && sinceStrike >= PotEntity.STRIKE_GAP * HammerPhysics.STEPS;
        if (strike || (hit.speed() < PotEntity.STRIKE && hit.scrape() >= PotEntity.SCRAPE
                && sinceScrape >= PotEntity.SCRAPE_GAP * HammerPhysics.STEPS)) {
            if (strike) {
                sinceStrike = 0;
            } else {
                sinceScrape = 0;
            }
            Strike head = Strike.at(state, substepsSinceSync + 1);
            pot.headEffect(mc.player,
                           head.x(),
                           head.y(),
                           head.z(),
                           strike ? hit.speed() : 0,
                           strike ? hit.strikeBlock() : hit.scrapeBlock());
        }
        if (hit.potSpeed() >= PotEntity.LANDING && sinceLanding >= PotEntity.LANDING_GAP * HammerPhysics.STEPS) {
            sinceLanding = 0;
            pot.landingEffect(mc.player, state.x(), state.v, state.z(), hit.potSpeed());
        }
    }

    private static void tickPot(PotEntity pot) {
        Minecraft mc = Minecraft.getInstance();
        if (mounted() != pot) {
            if (driven != null) {
                detach(mc);
            }
            return;
        }
        if (driven != pot || Blaze3D.getTime() - lastFrameTime > .06) {
            onRenderFrame();
        }
        if (mc.isPaused()) {
            return;
        }
        if (hold.update(active() && isPhysicalDown(mc, mc.options.keyShift))) {
            ClientPlayNetworking.send(new PotDismountC2SPayload(pot.getId()));
            return;
        }
        if (indicator > 0) {
            indicator--;
        }
    }

    public static float yaw(float partial) {
        return viewYaw;
    }

    public static Vec3 camera(PotEntity pot, float partial) {
        var plane = new PlaneBasis(yaw(partial));
        var start = driven == pot ? cameraPoint : pot.shoulder(pot.getPosition(partial), pot.tilt(partial));
        return start.add(plane.nx() * distance, 0, plane.nz() * distance);
    }

    private static void draw(GuiGraphics g, float partial) {
        if (state == null || driven == null || driven != mounted() || !active()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        // The camera trails the shoulder, so the cursor is projected from where it is in the world, as the
        // world itself was.
        var shoulder = driven.shoulder(driven.getPosition(partial), driven.tilt(partial));
        double along = state.targetU;
        var clip = worldEye == null ? new Vector4f()
                : new Vector4f((float) (shoulder.x + along * state.plane.ux() - worldEye.x),
                               (float) (shoulder.y + state.targetV - worldEye.y),
                               (float) (shoulder.z + along * state.plane.uz() - worldEye.z),
                               1).mul(worldProjection);
        if (clip.w > .05f) {
            int x = Math.round((clip.x / clip.w + 1) * .5f * g.guiWidth());
            int y = Math.round((1 - clip.y / clip.w) * .5f * g.guiHeight());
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
