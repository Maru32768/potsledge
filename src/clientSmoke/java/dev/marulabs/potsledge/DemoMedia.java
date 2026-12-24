package dev.marulabs.potsledge;

import com.mojang.authlib.GameProfile;
import dev.marulabs.potsledge.PotFinish.Material;
import dev.marulabs.potsledge.physics.CameraLag;
import dev.marulabs.potsledge.physics.PacketValidation.State;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PlaneBasis;
import dev.marulabs.potsledge.smoke.ClientSmokeMod;
import dev.marulabs.potsledge.stage.DemoReplay;
import dev.marulabs.potsledge.stage.Stage;
import dev.marulabs.potsledge.stage.StageTerrain;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static dev.marulabs.potsledge.PotFinish.Material.*;

public final class DemoMedia implements ClientModInitializer {
    private static final Material[][] ROWS = {{RED, ORANGE, YELLOW, LIME, GREEN, CYAN, LIGHT_BLUE, BLUE}, {PINK, MAGENTA, PURPLE, BROWN, WHITE, LIGHT_GRAY, GRAY, BLACK}, {NONE, IRON, COPPER, GOLD, DIAMOND, EMERALD, AMETHYST}};
    private static final int WIDTH = 1280, HEIGHT = 720;
    private final CameraLag lag = new CameraLag();
    private final Set<ChunkPos> chunks = new HashSet<>();
    private List<State> frames;
    private StageTerrain terrain;
    private CompletableFuture<Void> setup;
    private boolean creatingWorld;
    private Marker camera;
    private PotEntity pot;
    private RemotePlayer rider;
    private int readyTicks;
    private int frame;
    private float yaw;
    private Process encoder;
    private WritableByteChannel video;
    private ByteBuffer pixels;

    @Override
    public void onInitializeClient() {
        String source = System.getProperty("potsledge.demoReplay");
        if (source == null) {
            return;
        }
        var missing = EnumSet.allOf(Material.class);
        for (var row : ROWS) {
            for (var material : row) {
                if (!missing.remove(material)) {
                    throw new IllegalStateException("Duplicate pot finish: " + material);
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing pot finishes: " + missing);
        }
        var dir = Path.of(source);
        try {
            var stage = Stage.parse(Files.readAllLines(dir.resolve("stage.txt")));
            terrain = StageTerrain.of(stage);
            frames = DemoReplay.frames(stage, terrain, dir.resolve("climb.txt"));
            if (frames.isEmpty()) {
                throw new IllegalStateException("The replay no longer reaches the summit");
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            try {
                capture(Minecraft.getInstance());
            } catch (IOException e) {
                throw new IllegalStateException("Could not capture demo", e);
            }
        });
    }

    private void tick(Minecraft mc) {
        if (!creatingWorld && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            creatingWorld = true;
            mc.options.hideGui = true;
            mc.options.enableVsync()
                      .set(false);
            mc.options.framerateLimit()
                      .set(260);
            mc.options.fov()
                      .set(35);
            mc.options.fovEffectScale()
                      .set(0.0);
            mc.options.bobView()
                      .set(false);
            ClientSmokeMod.createWorld(mc, "demo", 8);
            return;
        }
        var server = mc.getSingleplayerServer();
        if (server == null || mc.level == null || mc.player == null || mc.getOverlay() != null || mc.screen != null) {
            return;
        }
        if (setup == null) {
            setup = CompletableFuture.runAsync(() -> build(server), server);
        } else if (setup.isDone() && camera == null) {
            setup.join();
            // ClientLevel.hasChunk always returns true, even before the chunk arrives.
            var source = mc.level.getChunkSource();
            for (var chunk : chunks) {
                if (!source.hasChunk(chunk.x, chunk.z)) {
                    return;
                }
            }
            camera = new Marker(EntityType.MARKER, mc.level);
            camera.moveTo(0, 64, 39, 180, 18);
            mc.setCameraEntity(camera);
            for (int row = 0; row < ROWS.length; row++) {
                var materials = ROWS[row];
                for (int i = 0; i < materials.length; i++) {
                    var display = new PotEntity(PotSledge.POT, mc.level);
                    display.setFinish(finish(materials[i]));
                    display.moveTo((i - (materials.length - 1) * .5) * 1.1, 62 - row, 29.5 + row);
                    mc.level.addEntity(display);
                }
            }
        } else if (camera != null && video == null && mc.levelRenderer.hasRenderedAllSections()) {
            readyTicks++;
        }
    }

    private static PotFinish finish(Material material) {
        return material == NONE ? PotFinish.BARE : new PotFinish(material, PotFinish.MAX_COATS);
    }

    private void build(MinecraftServer server) {
        var level = server.overworld();
        var rules = level.getGameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT)
             .set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE)
             .set(false, server);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING)
             .set(false, server);
        rules.getRule(GameRules.RULE_RANDOMTICKING)
             .set(0, server);
        level.setDayTime(4000);
        var view = server.getPlayerList()
                         .getPlayers()
                         .getFirst()
                         .getChunkTrackingView();
        terrain.forEachBlock((pos, block) -> {
            var chunk = new ChunkPos(pos);
            if (chunks.add(chunk) && !view.contains(chunk)) {
                throw new IllegalStateException("Course chunk " + chunk + " is outside the capture player's view");
            }
            level.setBlock(pos, block, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        });
        for (int x = -10; x < 10; x++) {
            for (int z = 26; z <= 40; z++) {
                int top = Math.clamp(90 - z, 58, 61);
                chunks.add(new ChunkPos(x >> 4, z >> 4));
                for (int y = 58; y <= top; y++) {
                    var block = y == top ? Blocks.SMOOTH_QUARTZ : Blocks.STRIPPED_SPRUCE_WOOD;
                    level.setBlockAndUpdate(new BlockPos(x, y, z), block.defaultBlockState());
                }
            }
        }
    }

    private void capture(Minecraft mc) throws IOException {
        if (camera == null || readyTicks < 20 || mc.getOverlay() != null || mc.screen != null) {
            return;
        }
        var target = mc.getMainRenderTarget();
        if (target.width != WIDTH || target.height != HEIGHT) {
            throw new IllegalStateException("Expected 1280x720, got " + target.width + "x" + target.height);
        }
        if (pot == null) {
            try (var image = Screenshot.takeScreenshot(target)) {
                image.writeToFile(Path.of("finishes.png"));
            }
            pot = new PotEntity(PotSledge.POT, mc.level);
            pot.setFinish(finish(GOLD));
            rider = new RemotePlayer(mc.level, new GameProfile(new UUID(0, 0), "Climber"));
            mc.level.addEntity(pot);
            mc.level.addEntity(rider);
            if (!rider.startRiding(pot, true)) {
                throw new IllegalStateException("Could not seat the rider");
            }
            mc.options.fov()
                      .set(65);
            var start = frames.getFirst();
            lag.snap(start.x(), start.y() + 1, start.z());
            pose(start);
            readyTicks = 0;
            return;
        }
        if (video == null) {
            encoder = new ProcessBuilder("ffmpeg",
                                         "-v",
                                         "error",
                                         "-y",
                                         "-f",
                                         "rawvideo",
                                         "-pix_fmt",
                                         "rgba",
                                         "-s",
                                         WIDTH + "x" + HEIGHT,
                                         "-r",
                                         Integer.toString(DemoReplay.FPS),
                                         "-i",
                                         "pipe:0",
                                         "-vf",
                                         "vflip",
                                         "-c:v",
                                         "libx264",
                                         "-preset",
                                         "veryfast",
                                         "-crf",
                                         "19",
                                         "-pix_fmt",
                                         "yuv420p",
                                         "-movflags",
                                         "+faststart",
                                         "climb.mp4").redirectError(ProcessBuilder.Redirect.INHERIT)
                                                     .start();
            video = Channels.newChannel(encoder.getOutputStream());
            pixels = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4);
        }
        target.bindWrite(false);
        pixels.clear();
        GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        while (pixels.hasRemaining()) {
            video.write(pixels);
        }
        frame++;
        if (frame % 400 == 0) {
            System.out.println("Captured " + frame + "/" + frames.size());
        }
        if (frame < frames.size()) {
            pose(frames.get(frame));
        } else {
            video.close();
            try {
                if (!encoder.waitFor(30, TimeUnit.SECONDS) || encoder.exitValue() != 0) {
                    throw new IOException("FFmpeg failed to finish");
                }
            } catch (InterruptedException e) {
                Thread.currentThread()
                      .interrupt();
                throw new IOException(e);
            }
            int turn = 0;
            while (turn < frames.size() && frames.get(turn)
                                                 .yaw() == frames.getFirst()
                                                                 .yaw()) {
                turn++;
            }
            double preview = Math.clamp((double) turn / DemoReplay.FPS - 3,
                                        0,
                                        Math.max(0, (double) frame / DemoReplay.FPS - 8));
            Files.writeString(Path.of("preview-start.txt"), Double.toString(preview));
            System.out.println("Captured the summit in " + frame + " frames");
            camera = null;
            mc.stop();
        }
    }

    private void pose(State state) {
        pot.applyClientFramePose(state, rider);
        var shoulder = pot.shoulder(pot.position(), pot.tilt());
        lag.follow(shoulder.x, shoulder.y, shoulder.z, PhysicsParams.DEFAULT.cameraFollow(), 1.0 / DemoReplay.FPS, 2.4);
        yaw += (float) (Math.IEEEremainder(state.yaw() - yaw, 360) * .25);
        var plane = new PlaneBasis(yaw);
        camera.moveTo(lag.x() + plane.nx() * 5.6, lag.y(), lag.z() + plane.nz() * 5.6, yaw + 180, 0);
    }
}
