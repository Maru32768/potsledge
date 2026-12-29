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
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

public final class ClientPotController implements ClientModInitializer {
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
    private static @Nullable CrumblingPlatformEntity unsentBreak;
    private static final Set<CrumblingPlatformEntity> sentBreaks = new HashSet<>();
    // Holds a pot's physics only while driven is set; reset() starts it again for each pot mounted.
    private static final PotDrive drive = new PotDrive(new PotPhysicsState(0, 0, 0, 0));
    private static @Nullable KeyMapping left, right, tune, blockSurfaces;
    private static @Nullable CameraType previousCamera;
    private static double distance = 6.5;
    private static float viewYaw;
    private static int indicator;
    private static int turn;
    private static final PotSyncSession syncSession = new PotSyncSession();
    private static boolean leftHeld, rightHeld, tuneHeld, blockSurfacesHeld;

    private static double lastFrameTime;
    // Substeps since the driver's own client last played each kind of blow.
    private static int sinceStrike, sinceScrape, sinceLanding;

    @Override
    public void onInitializeClient() {
        RampModel.register();
        BlockEntityRenderers.register(CourseBlocks.PLATFORM_ENTITY,
                                      context -> new PlatformRenderer<>(context, Blocks.POLISHED_ANDESITE));
        BlockEntityRenderers.register(CourseBlocks.CRUMBLING_PLATFORM_ENTITY,
                                      context -> new PlatformRenderer<>(context, Blocks.CRACKED_STONE_BRICKS));
        BlockEntityRenderers.register(CourseBlocks.COURSE_MOTION_ENTITY, CourseMotionRenderer::new);
        ClientPlayNetworking.registerGlobalReceiver(MotionEdit.TYPE, (edit, context) -> {
            if (edit.motion()
                    .valid()) {
                context.client()
                       .setScreen(new MotionScreen(edit));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(PlatformEdit.TYPE, (edit, context) -> {
            if (edit.box()
                    .valid()) {
                context.client()
                       .setScreen(new PlatformScreen(edit));
            }
        });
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
        DemoWorld.register();
        PotEntityRenderer.registerItemRenderer();
        ClientTickEvents.END_CLIENT_TICK.register(ClientPotController::syncMountedState);
        HudRenderCallback.EVENT.register((g, time) -> draw(g, time.getGameTimeDeltaPartialTick(false)));
        ClientPlayNetworking.registerGlobalReceiver(PotCorrection.TYPE, (packet, context) -> {
            var update = packet.snapshot();
            if (driven != null && driven == mounted()
                    && syncSession.acceptCorrection(update.entityId(), update.generation(), update.state())) {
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

    private static LevelCollisionAdapter collision(Level level, PotEntity pot) {
        return new LevelCollisionAdapter(level, pot, PhysicsConfigStore.current(), PhysicsConfigStore.surfaces());
    }

    private static State reset(PotEntity pot, State data) {
        cancelPredictions();
        turn = 0;
        State pose = drive.reset(data, collision(pot.level(), pot));
        viewYaw = (float) drive.state().plane.yawDeg();
        lastFrameTime = Blaze3D.getTime();
        return pose;
    }

    public static void aim(double dx, double dy) {
        if (driven == null) {
            return;
        }
        drive.addMouse(dx, -dy);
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
        syncSession.attach(pot.getId(), pot.generation());
        indicator = 0;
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

    static void cancelPredictions() {
        sentBreaks.forEach(CrumblingPlatformEntity::cancelPrediction);
        sentBreaks.clear();
        if (unsentBreak != null) {
            unsentBreak.cancelPrediction();
            unsentBreak = null;
        }
    }

    private static void detach(Minecraft mc) {
        cancelPredictions();
        if (driven != null && previousCamera != null) {
            mc.options.setCameraType(previousCamera);
        }
        driven = null;
        syncSession.detach();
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
            drive.clearInput();
            return;
        }
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);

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
                smoothTurn -= PotPhysicsState.MAX_SMOOTH_TURN_DEG_PER_SEC;
            }
            if (isPhysicalDown(mc, mc.options.keyRight)) {
                smoothTurn += PotPhysicsState.MAX_SMOOTH_TURN_DEG_PER_SEC;
            }
        }
        var world = collision(mc.level, pot).forFrame(mc.getTimer()
                                                        .getGameTimeDeltaPartialTick(false));
        if (active() && cardinal != 0) {
            drive.snapCardinal(cardinal, world);
            indicator = 20;
        }

        float blend = 1f - (float) Math.exp(-22.0 * dt);
        viewYaw = (float) PotPhysicsState.normalizeYaw(viewYaw
                + Mth.wrapDegrees((float) drive.state().plane.yawDeg() - viewYaw) * blend);

        PhysicsParams params = PhysicsConfigStore.current();
        drive.advance(dt, active(), smoothTurn, world, params, frameEvents(mc, pot, world, synced -> {
            var layout = PotStateSyncC2SPayload.Layout.selectNewest(ClientPlayNetworking::canSend);
            ClientPlayNetworking.send(new PotStateSyncC2SPayload(pot.getId(),
                                                                 syncSession.generation(),
                                                                 synced,
                                                                 layout));
        }));
        pot.applyClientFramePose(drive.pose(), mc.player);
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

    static PotDrive.Events frameEvents(Minecraft mc,
                                       PotEntity pot,
                                       LevelCollisionAdapter.Frame world,
                                       Consumer<State> send) {
        return new PotDrive.Events() {
            @Override
            public void onTurn(PotPhysicsState turned) {
                indicator = 20;
            }

            @Override
            public void onSubstep(PotPhysicsState stepped, HammerPhysics.Impact hit, int stepOfTick) {
                effects(mc, pot, stepped, hit, stepOfTick);
            }

            @Override
            public void onStrikeCandidate(PotPhysicsState stepped, HammerPhysics.Impact hit, Strike strike) {
                unsentBreak = world.predictBreak(unsentBreak, stepped, hit, strike);
            }

            @Override
            public void onSyncTick(State synced) {
                sentBreaks.removeIf(platform -> platform.isRemoved() || !platform.predicted());
                if (unsentBreak != null) {
                    sentBreaks.add(unsentBreak);
                    unsentBreak = null;
                }
                send.accept(synced);
            }
        };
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
    private static void effects(Minecraft mc,
                                PotEntity pot,
                                PotPhysicsState state,
                                HammerPhysics.Impact hit,
                                int stepOfTick) {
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
            Strike head = Strike.at(state, stepOfTick);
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
        if (driven == null || driven != mounted() || !active()) {
            return;
        }
        PotPhysicsState state = drive.state();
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
