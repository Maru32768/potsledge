package dev.marulabs.potsledge.smoke;

import dev.marulabs.potsledge.PotDecoration;
import dev.marulabs.potsledge.PotDecorationRecipe;
import dev.marulabs.potsledge.PotDismountC2SPayload;
import dev.marulabs.potsledge.PotEntity;
import dev.marulabs.potsledge.PotSledge;
import dev.marulabs.potsledge.client.BlockSurfaceScreen;
import dev.marulabs.potsledge.client.ClientPotController;
import dev.marulabs.potsledge.client.CrumbleSmoke;
import dev.marulabs.potsledge.client.PhysicsTuningScreen;
import dev.marulabs.potsledge.client.PlatformScreen;
import dev.marulabs.potsledge.physics.DismountHoldTracker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ClientSmokeMod implements ClientModInitializer {
    private static final boolean ENABLED = Boolean.getBoolean("potsledge.clientSmokeTest");
    private static final Path OUT_DIR = Path.of(System.getProperty("potsledge.smokeOut", "build/client-smoke"));

    private final DemoWorldSmoke demo = new DemoWorldSmoke();
    private final CrumbleSmoke crumble = new CrumbleSmoke();
    private final AtomicBoolean finished = new AtomicBoolean();
    private volatile boolean setupDone;
    private volatile boolean serverVerified;
    private volatile int potId = -1;
    private volatile int initialGen;
    private volatile float initialServerAngle;
    private volatile float initialServerTargetU;
    private volatile double initialServerX;
    private float initialClientAngle;
    private float initialClientTargetU;
    private volatile Throwable serverError;
    private int tick;
    private int conveyorTick;
    private int rampBeltTick;
    private int waitTicks;
    private boolean creatingWorld;

    @Override
    public void onInitializeClient() {
        if (!ENABLED) {
            return;
        }
        var watchdog = new Thread(() -> {
            try {
                Thread.sleep(180_000L);
            } catch (InterruptedException ignored) {
                return;
            }
            if (!finished.get()) {
                System.err.println("CLIENT SMOKE TIMEOUT after 180s");
                Runtime.getRuntime()
                       .halt(1);
            }
        }, "potsledge-smoke-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {
        if (finished.get()) {
            return;
        }
        try {
            if (serverError != null) {
                throw new AssertionError("Integrated server failure", serverError);
            }
            if (!demo.done()) {
                mc.options.pauseOnLostFocus = false;
                demo.tick(mc);
                return;
            }
            if (!creatingWorld
                    && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)
                    && mc.getOverlay() == null) {
                creatingWorld = true;
                System.out.println("CLIENT SMOKE: creating flat world from " + mc.screen.getClass()
                                                                                        .getSimpleName());
                createWorld(mc, "smoke", 4);
                return;
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null
                    || mc.getOverlay() != null) {
                return;
            }
            // Catch-up ticks while joining can run back to back before the server has even placed the pot.
            boolean waiting = switch (tick) {
                case 14 -> !setupDone || mc.player.getVehicle() == null;
                case 71 -> mc.player.getVehicle() != null;
                case 81 -> !(mc.screen instanceof PlatformScreen);
                case 95 -> !CourseBlockSmoke.editReceived(mc) || !serverVerified;
                default -> false;
            };
            if (waiting && ++waitTicks <= 100) {
                return;
            }
            waitTicks = 0;
            tick++;
            if (tick == 5) {
                var recipes = mc.level.getRecipeManager();
                require(recipes.byKey(PotSledge.id("pot_decoration"))
                               .orElseThrow()
                               .value() instanceof PotDecorationRecipe,
                        "client pot_decoration must be PotDecorationRecipe");
                require(!(recipes.byKey(ResourceLocation.withDefaultNamespace("armor_dye"))
                                 .orElseThrow()
                                 .value() instanceof PotDecorationRecipe),
                        "client armor_dye must stay vanilla");
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    try {
                        setupPot(server.getPlayerList()
                                       .getPlayers()
                                       .getFirst());
                    } catch (Throwable t) {
                        serverError = t;
                    }
                });
            } else if (tick == 15) {
                require(setupDone, "integrated server setup did not finish");
                require(mc.player.getVehicle() instanceof PotEntity pot && pot.getId() == potId,
                        "client player must be riding placed pot");
                var pot = (PotEntity) mc.player.getVehicle();
                require(pot.decoration()
                           .material() == PotDecoration.Material.GOLD
                        && pot.decoration()
                              .level() == 5,
                        "client pot decoration mismatch: " + pot.decoration());
                initialClientAngle = pot.angle();
                initialClientTargetU = pot.snapshot()
                                          .targetU();
            } else if (tick >= 16 && tick <= 45) {
                ClientPotController.aim(tick < 30 ? 40 : -20, tick < 25 ? -18 : 10);
            } else if (tick == 46) {
                require(mc.player.getVehicle() instanceof PotEntity pot && pot.getId() == potId,
                        "client player must still be riding");
                var pot = (PotEntity) mc.player.getVehicle();
                require(Math.abs(pot.angle() - initialClientAngle) > 1e-3 || Math.abs(pot.snapshot()
                                                                                         .targetU()
                        - initialClientTargetU) > 1e-3, "client pose did not respond to aiming");
                saveScreenshot(mc, "riding.png");
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    try {
                        var player = server.getPlayerList()
                                           .getPlayers()
                                           .getFirst();
                        require(player.getVehicle() instanceof PotEntity serverPot && serverPot.getId() == potId,
                                "server player must still be riding");
                        var serverPot = (PotEntity) player.getVehicle();
                        require(serverPot.generation() == initialGen,
                                "runaway PotCorrection detected: " + initialGen + " -> " + serverPot.generation());
                        require(Math.abs(serverPot.angle() - initialServerAngle) > 1e-3 || Math.abs(serverPot.snapshot()
                                                                                                             .targetU()
                                - initialServerTargetU) > 1e-3 || Math.abs(serverPot.getX() - initialServerX) > 1e-3,
                                "server pose did not respond to client aiming");
                        serverVerified = true;
                    } catch (Throwable t) {
                        serverError = t;
                    }
                });
            } else if (tick == 50) {
                mc.setScreen(new PhysicsTuningScreen(null));
            } else if (tick == 55) {
                require(mc.screen instanceof PhysicsTuningScreen, "PhysicsTuningScreen did not open");
                String label = PhysicsTuningScreen.text("param.slimeBounce")
                                                  .getString();
                AbstractSliderButton slider = mc.screen.children()
                                                       .stream()
                                                       .filter(AbstractSliderButton.class::isInstance)
                                                       .map(AbstractSliderButton.class::cast)
                                                       .filter(button -> button.getMessage()
                                                                               .getString()
                                                                               .contains(label))
                                                       .findFirst()
                                                       .orElseThrow();
                require(slider.visible && slider.getX() >= 0 && slider.getY() >= 0
                        && slider.getRight() <= mc.screen.width && slider.getBottom() <= mc.screen.height
                        && mc.font.width(slider.getMessage()) + 8 <= slider.getWidth(),
                        "Slime bounce setting is clipped");
                saveScreenshot(mc, "tuning.png");
                mc.setScreen(new BlockSurfaceScreen(null));
            } else if (tick == 60) {
                require(mc.screen instanceof BlockSurfaceScreen, "BlockSurfaceScreen did not open");
                saveScreenshot(mc, "surfaces.png");
                mc.setScreen(null);
            } else if (tick == 65) {
                var tracker = new DismountHoldTracker();
                for (int i = 0; i < 14; i++) {
                    require(!tracker.update(true), "dismount triggered early at tick " + (i + 1));
                }
                require(tracker.update(true), "dismount should trigger at tick 15");
                ClientPlayNetworking.send(new PotDismountC2SPayload(potId));
            } else if (tick == 72) {
                require(mc.player.getVehicle() == null, "client should have dismounted cleanly");
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    try {
                        var player = server.getPlayerList()
                                           .getPlayers()
                                           .getFirst();
                        CourseBlockSmoke.place(player);
                        CrumbleSmoke.place(player.serverLevel());
                    } catch (Throwable t) {
                        serverError = t;
                    }
                });
            } else if (tick == 82) {
                CourseBlockSmoke.edit(mc);
            } else if (tick == 96) {
                require(serverVerified, "integrated server pose verification did not complete");
                CourseBlockSmoke.verify(mc);
                var strike = CrumbleSmoke.predict((PotEntity) mc.level.getEntity(potId));
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    try {
                        var rider = server.getPlayerList()
                                          .getPlayers()
                                          .getFirst();
                        CrumbleSmoke.confirm(rider, strike);
                        RampSmoke.place(rider);
                    } catch (Throwable t) {
                        serverError = t;
                    }
                });
            } else if (tick > 96 && conveyorTick == 0 && crumble.recovered(mc.level)) {
                RampSmoke.verify(mc);
                conveyorTick = tick;
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    try {
                        ConveyorSmoke.place(server.getPlayerList()
                                                  .getPlayers()
                                                  .getFirst());
                    } catch (Throwable t) {
                        serverError = t;
                    }
                });
            } else if (conveyorTick > 0 && rampBeltTick == 0 && tick > conveyorTick + 20 && ConveyorSmoke.ready(mc)) {
                ConveyorSmoke.verify(mc);
                rampBeltTick = tick;
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    try {
                        ConveyorSmoke.placeRamps(server.getPlayerList()
                                                       .getPlayers()
                                                       .getFirst());
                    } catch (Throwable t) {
                        serverError = t;
                    }
                });
            } else if (rampBeltTick > 0 && tick > rampBeltTick + 20 && ConveyorSmoke.rampsReady(mc)) {
                ConveyorSmoke.verifyRamps(mc);
                System.out.println("CLIENT SMOKE PASS");
                finished.set(true);
                mc.stop();
            } else if (conveyorTick == 0 ? tick > 240 : tick > Math.max(conveyorTick, rampBeltTick) + 100) {
                throw new AssertionError(conveyorTick == 0 ? "crumbling platform confirmation and recovery missing"
                        : "conveyor states not received");
            }
        } catch (Throwable t) {
            finished.set(true);
            t.printStackTrace();
            Runtime.getRuntime()
                   .halt(1);
        }
    }

    public static void createWorld(Minecraft mc, String name, int distance) {
        mc.options.onboardAccessibility = false;
        mc.options.pauseOnLostFocus = false;
        mc.options.renderDistance()
                  .set(distance);
        mc.options.simulationDistance()
                  .set(5);
        mc.createWorldOpenFlows()
          .createFreshLevel(name + "-" + System.currentTimeMillis(),
                            new LevelSettings(name,
                                              GameType.CREATIVE,
                                              false,
                                              Difficulty.PEACEFUL,
                                              true,
                                              new GameRules(),
                                              WorldDataConfiguration.DEFAULT),
                            new WorldOptions(1L, false, false),
                            registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                                                    .getHolderOrThrow(WorldPresets.FLAT)
                                                    .value()
                                                    .createWorldDimensions(),
                            mc.screen);
    }

    private void setupPot(ServerPlayer player) {
        var level = player.serverLevel();
        var floor = new BlockPos(0, -61, 0);
        level.setBlockAndUpdate(floor, Blocks.POLISHED_ANDESITE.defaultBlockState());
        var stack = new ItemStack(PotSledge.POT_ITEM);
        for (int i = 0; i < 5; i++) {
            var input = CraftingInput.of(2, 1, List.of(stack, new ItemStack(Items.GOLD_INGOT)));
            var recipe = level.getRecipeManager()
                              .getRecipeFor(RecipeType.CRAFTING, input, level)
                              .orElseThrow();
            stack = recipe.value()
                          .assemble(input, level.registryAccess());
        }
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(floor.above()), Direction.UP, floor, false);
        var placed = stack.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, hit));
        require(placed.consumesAction(), "failed to place pot");
        var pot = level.getEntitiesOfClass(PotEntity.class, new AABB(floor.above()).inflate(.5))
                       .getFirst();
        pot.setPlane(0f);
        require(player.startRiding(pot, true), "failed to mount pot");
        potId = pot.getId();
        initialGen = pot.generation();
        initialServerAngle = pot.angle();
        initialServerTargetU = pot.snapshot()
                                  .targetU();
        initialServerX = pot.getX();
        setupDone = true;
    }

    static void saveScreenshot(Minecraft mc, String fileName) throws IOException {
        Files.createDirectories(OUT_DIR);
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(OUT_DIR.resolve(fileName)
                                     .toFile());
        }
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
